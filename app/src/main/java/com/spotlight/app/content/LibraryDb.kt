package com.spotlight.app.content

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.database.sqlite.transaction
import java.util.PriorityQueue

internal data class PhotoFile(val uri: String, val name: String, val modified: Long, val album: String = "")
internal data class Album(val uri: String, val name: String)
internal data class LibraryInfo(
    val photos: Int = 0,
    val queued: Int = 0,
    val incomplete: Int = 0,
    val saved: Int = 0,
    val albums: List<Album> = emptyList(),
    val suggestions: List<String> = emptyList(),
)

/** 私有索引不保存原图。所有方法由资料库在后台调用，用户输入只作为 SQL 参数。 */
internal class LibraryDb(context: Context, name: String = "spotlight_library.db") :
    SQLiteOpenHelper(context, name, null, 2) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE albums(uri TEXT PRIMARY KEY, name TEXT NOT NULL, keywords TEXT NOT NULL)")
        db.execSQL(
            """CREATE TABLE photos(
                uri TEXT PRIMARY KEY, name TEXT NOT NULL, album TEXT NOT NULL,
                modified INTEGER NOT NULL, captured INTEGER NOT NULL, state INTEGER NOT NULL,
                tags TEXT NOT NULL DEFAULT '', ocr TEXT NOT NULL DEFAULT '',
                signature BLOB, keywords TEXT NOT NULL)""",
        )
        db.execSQL("CREATE INDEX photos_by_date ON photos(captured DESC)")
        db.execSQL("CREATE INDEX photos_by_album ON photos(album)")
        db.execSQL("CREATE INDEX photos_by_state ON photos(state)")
        db.execSQL(
            """CREATE TABLE saved(
                id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL,
                body TEXT UNIQUE NOT NULL, keywords TEXT NOT NULL, created INTEGER NOT NULL)""",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE albums ADD COLUMN keywords TEXT NOT NULL DEFAULT ''")
            // 只更新搜索用的副本，不重读照片或覆盖收藏、时间戳、队列进度。
            for (table in listOf("albums", "photos", "saved")) {
                val source = if (table == "albums") "name" else "keywords"
                var last = 0L
                while (true) {
                    val batch = db.rawQuery(
                        "SELECT rowid, $source FROM $table WHERE rowid > ? ORDER BY rowid LIMIT 32",
                        arrayOf(last.toString()),
                    ).rows { it.getLong(0) to it.getString(1) }
                    if (batch.isEmpty()) break
                    for ((id, original) in batch) {
                        val key = searchable(original)
                        if (table == "albums" || key != original) {
                            db.update(
                                table, ContentValues().apply { put("keywords", key) }, "rowid = ?", arrayOf(id.toString()),
                            )
                        }
                    }
                    last = batch.last().first
                }
            }
        }
    }

    fun info(): LibraryInfo {
        val db = readableDatabase
        val albums = db.rawQuery("SELECT uri, name FROM albums ORDER BY name", null)
            .rows { Album(it.getString(0), it.getString(1)) }
        val saved = db.rawQuery("SELECT count(*) FROM saved", null).use { it.moveToFirst(); it.getInt(0) }
        val tags = db.rawQuery(
            "SELECT tags FROM photos WHERE tags != '' ORDER BY captured DESC LIMIT 128", null,
        ).rows { it.tags(0) }
        return db.rawQuery(
            "SELECT count(*), sum(state = $QUEUED), sum(state IN ($PARTIAL, $UNAVAILABLE)) FROM photos", null,
        ).use {
            it.moveToFirst()
            LibraryInfo(it.getInt(0), it.getInt(1), it.getInt(2), saved, albums, photoSuggestions(tags))
        }
    }

    /** 只在目录完整读取成功后同步删除项。未变更的图片保留已算好的特征。 */
    fun add(files: List<PhotoFile>, album: Album? = null) {
        val db = writableDatabase
        db.transaction {
            if (album != null) {
                insertWithOnConflict("albums", null, ContentValues().apply {
                    put("uri", album.uri)
                    put("name", album.name)
                    put("keywords", searchable(album.name))
                }, SQLiteDatabase.CONFLICT_REPLACE)
                val present = files.mapTo(hashSetOf()) { it.uri }
                val missing = rawQuery("SELECT uri FROM photos WHERE album = ?", arrayOf(album.uri))
                    .rows { it.getString(0) }.filterNot { it in present }
                for (uri in missing) delete("photos", "uri = ?", arrayOf(uri))
            }
            for (file in files) {
                val old = rawQuery(
                    "SELECT modified, name, state FROM photos WHERE uri = ?", arrayOf(file.uri),
                ).use { row ->
                    file.modified > 0 && row.moveToFirst() && row.getLong(0) == file.modified &&
                        row.getString(1) == file.name && row.getInt(2) == READY
                }
                if (old) continue
                val values = ContentValues().apply {
                    put("uri", file.uri)
                    put("name", file.name)
                    put("album", file.album)
                    put("modified", file.modified)
                    put("captured", file.modified)
                    put("state", QUEUED)
                    put("keywords", photoKeywords(file.name, file.modified, emptyList(), ""))
                }
                check(insertWithOnConflict("photos", null, values, SQLiteDatabase.CONFLICT_REPLACE) >= 0)
            }
        }
    }

    fun queue(): List<PhotoFile> = readableDatabase.rawQuery(
        "SELECT uri, name, modified, album FROM photos WHERE state = $QUEUED ORDER BY modified DESC", null,
    ).rows { PhotoFile(it.getString(0), it.getString(1), it.getLong(2), it.getString(3)) }

    fun complete(file: PhotoFile, takenAt: Long, features: PictureFeatures?) {
        val date = if (takenAt > 0) takenAt else file.modified
        val tags = features?.tags.orEmpty()
        val text = features?.recognizedText.orEmpty()
        val values = ContentValues().apply {
            put("captured", date)
            put("tags", tags.joinToString("\n"))
            put("ocr", text)
            put("signature", features?.signature)
            put("keywords", photoKeywords(file.name, date, tags, text))
            put("state", when {
                features == null -> UNAVAILABLE
                features.partial -> PARTIAL
                else -> READY
            })
        }
        // 被移除或替换的任务不能重新写回旧内容。
        writableDatabase.update(
            "photos", values, "uri = ? AND modified = ? AND state = $QUEUED",
            arrayOf(file.uri, file.modified.toString()),
        )
    }

    fun retry() {
        writableDatabase.execSQL("UPDATE photos SET state = $QUEUED WHERE state IN ($PARTIAL, $UNAVAILABLE)")
    }

    fun photos(query: PhotoQuery, limit: Int): List<Photo> {
        val conditions = mutableListOf("1")
        val args = mutableListOf<String>()
        query.from?.let { conditions += "captured >= ?"; args += it.toString() }
        query.until?.let { conditions += "captured < ?"; args += it.toString() }
        for (word in query.terms) {
            // 文件夹名用当前值匹配。改名后无需重新识别整个目录。
            conditions += "(instr(keywords, ?) > 0 OR album IN " +
                "(SELECT uri FROM albums WHERE instr(keywords, ?) > 0))"
            args += word
            args += word
        }
        val where = conditions.joinToString(" AND ")
        return readableDatabase.rawQuery(
            "SELECT $COLUMNS FROM photos WHERE $where ORDER BY captured DESC, uri LIMIT ?",
            (args + limit.toString()).toTypedArray(),
        ).rows { it.photo() }
    }

    fun similar(origin: Photo): List<Photo> {
        if (origin.signature.isEmpty()) return emptyList()
        val db = readableDatabase
        // 只在内存中保留最相似的 24 张。照片少时也不要用无关图片填满列表。
        val candidates = PriorityQueue(compareBy<Pair<String, Double>> { it.second })
        db.rawQuery(
            "SELECT uri, tags, signature FROM photos WHERE uri != ? AND signature IS NOT NULL", arrayOf(origin.uri),
        ).use { row ->
            while (row.moveToNext()) {
                val photo = Photo(row.getString(0), "", 0, row.tags(1), "", row.getBlob(2), "", READY)
                val score = similarity(origin, photo)
                if (score < MIN_SIMILARITY) continue
                candidates.add(photo.uri to score)
                if (candidates.size > 24) candidates.poll()
            }
        }
        return candidates.sortedByDescending { it.second }.mapNotNull { (uri, _) ->
            db.rawQuery("SELECT $COLUMNS FROM photos WHERE uri = ?", arrayOf(uri))
                .use { if (it.moveToFirst()) it.photo() else null }
        }
    }

    fun removePhoto(uri: String) {
        writableDatabase.delete("photos", "uri = ?", arrayOf(uri))
    }

    fun removeAlbum(uri: String) {
        writableDatabase.transaction {
            delete("photos", "album = ?", arrayOf(uri))
            delete("albums", "uri = ?", arrayOf(uri))
        }
    }

    fun grants(): List<String> = readableDatabase.rawQuery(
        "SELECT uri FROM albums UNION SELECT uri FROM photos WHERE album = ''", null,
    ).rows { it.getString(0) }

    fun clearPictures() {
        writableDatabase.transaction {
            delete("photos", null, null)
            delete("albums", null, null)
        }
    }

    fun save(title: String, body: String) {
        val text = body.trim().take(MAX_SAVED_LENGTH)
        require(text.isNotBlank())
        val header = title.trim().ifEmpty { text.lineSequence().first() }.take(100)
        val values = ContentValues().apply {
            put("title", header)
            put("body", text)
            put("keywords", searchable(header) + "|" + searchable(text))
            put("created", System.currentTimeMillis())
        }
        check(writableDatabase.insertWithOnConflict("saved", null, values, SQLiteDatabase.CONFLICT_REPLACE) >= 0)
    }

    fun saved(query: String, limit: Int): List<SavedItem> {
        val terms = searchWords(query)
        val where = if (terms.isEmpty()) "1" else terms.joinToString(" AND ") { "instr(keywords, ?) > 0" }
        return readableDatabase.rawQuery(
            "SELECT id, title, body, created FROM saved WHERE $where ORDER BY created DESC, id DESC LIMIT ?",
            (terms + limit.toString()).toTypedArray(),
        ).rows { SavedItem(it.getLong(0), it.getString(1), it.getString(2), it.getLong(3)) }
    }

    fun removeSaved(id: Long) {
        writableDatabase.delete("saved", "id = ?", arrayOf(id.toString()))
    }

    fun clearSaved() {
        writableDatabase.delete("saved", null, null)
    }

    private fun Cursor.photo() = Photo(
        getString(0), getString(1), getLong(2), tags(3), getString(4),
        getBlob(5) ?: byteArrayOf(), getString(6), getInt(7),
    )

    private fun Cursor.tags(index: Int) = getString(index).split('\n').filter(String::isNotBlank)

    private inline fun <T> Cursor.rows(map: (Cursor) -> T): List<T> = use { cursor ->
        buildList { while (cursor.moveToNext()) add(map(cursor)) }
    }

    companion object {
        private const val COLUMNS = "uri, name, captured, tags, ocr, signature, album, state"
        const val MAX_SAVED_LENGTH = 8_192
    }
}
