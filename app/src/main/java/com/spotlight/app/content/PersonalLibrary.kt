package com.spotlight.app.content

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.provider.DocumentsContract
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class LibraryStatus(
    val info: LibraryInfo = LibraryInfo(),
    val ready: Boolean = false,
    val running: Boolean = false,
    val stopping: Boolean = false,
    val processed: Int = 0,
    val total: Int = 0,
    val revision: Long = 0,
    val error: String? = null,
)

/**
 * 索引任务与进程同寿，不持有 Activity、不启动常驻服务。每识别完一张就提交，
 * 进程被回收后可以从队列继续。原文件始终由文件提供程序管理。
 */
internal class PersonalLibrary(context: Context) {
    private val db = LibraryDb(context)
    private val resolver = context.contentResolver
    private val documents = PhotoDocuments(resolver)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val changes = Mutex()
    private val _state = MutableStateFlow(LibraryStatus())
    val state = _state.asStateFlow()

    init {
        refreshPermissions()
    }

    fun refreshPermissions() {
        if (_state.value.running) return
        scope.launch {
            try {
                changes.withLock {
                    withContext(Dispatchers.IO) {
                        val stored = db.grants()
                        val revoked = if (stored.isNotEmpty()) stored - documents.grants() else emptyList()
                        for (uri in revoked) {
                            if (DocumentsContract.isTreeUri(Uri.parse(uri))) db.removeAlbum(uri) else db.removePhoto(uri)
                        }
                        if (!_state.value.ready || revoked.isNotEmpty()) refresh()
                    }
                }
            } catch (_: Exception) {
                _state.update { it.copy(ready = true, error = "无法检查图片读取权限，请重新选择图片") }
            }
        }
    }

    fun importPictures(uris: List<Uri>) {
        if (uris.isEmpty()) return
        start {
            val existing = documents.grants()
            val files = mutableListOf<PhotoFile>()
            var skipped = 0
            try {
                for (uri in uris.distinct()) {
                    try {
                        documents.grant(uri)
                        files.add(documents.file(uri))
                    } catch (_: Exception) {
                        if (uri.toString() !in existing) documents.release(uri.toString())
                        skipped++
                    }
                }
                db.add(files)
            } catch (e: Exception) {
                files.filterNot { it.uri in existing }.forEach { documents.release(it.uri) }
                throw e
            }
            if (skipped > 0) report("有 $skipped 张图片无法获得长期读取权限，请尝试选择本机文件夹")
        }
    }

    fun importAlbum(uri: Uri) = start {
        val exists = uri.toString() in documents.grants()
        try {
            documents.grant(uri)
            val (album, files) = documents.album(uri)
            db.add(files, album)
            if (files.isEmpty()) report("这个文件夹没有图片。子文件夹需单独选择")
        } catch (e: Exception) {
            if (!exists) documents.release(uri.toString())
            throw e
        }
    }

    fun refreshAlbums() = start {
        for (album in db.info().albums) {
            try {
                val (current, files) = documents.album(Uri.parse(album.uri))
                db.add(files, current)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                report("有文件夹暂时无法读取，已保留之前的索引")
            }
        }
    }

    fun resume() = start { }
    fun retry() = start { db.retry() }

    fun pause() {
        if (_state.value.running) _state.update { it.copy(stopping = true) }
    }

    private fun start(prepare: suspend () -> Unit) {
        if (_state.value.running) return
        _state.update { it.copy(running = true, stopping = false, processed = 0, total = 0, error = null) }
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val queue = changes.withLock {
                        prepare()
                        refresh()
                        db.queue()
                    }
                    _state.update { it.copy(total = queue.size) }
                    var lastUpdate = SystemClock.elapsedRealtime()
                    PhotoAnalyzer().use { analyzer ->
                        for ((index, file) in queue.withIndex()) {
                            ensureActive()
                            if (_state.value.stopping) break
                            process(analyzer, file)
                            _state.update { it.copy(processed = index + 1) }
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastUpdate > 800L) {
                                changes.withLock { refresh() }
                                lastUpdate = now
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: SecurityException) {
                report("未获得图片读取权限，请重新选择")
            } catch (_: IOException) {
                report("无法读取所选文件，请检查文件来源")
            } catch (_: Exception) {
                report("无法完成索引，请检查存储空间并重试")
            } finally {
                try {
                    changes.withLock { withContext(Dispatchers.IO) { refresh() } }
                } catch (_: Exception) {
                    report("无法读取本地索引")
                }
                _state.update { it.copy(running = false, stopping = false) }
            }
        }
    }

    private suspend fun process(analyzer: PhotoAnalyzer, file: PhotoFile) {
        val decoded = try {
            readImage(resolver, Uri.parse(file.uri), 1920)
        } catch (_: Exception) {
            db.complete(file, file.modified, null)
            return
        }
        val features = try {
            analyzer.analyze(decoded.bitmap, file.name)
        } finally {
            decoded.bitmap.recycle()
        }
        db.complete(file, decoded.takenAt, features)
    }

    private fun refresh() {
        val info = db.info()
        _state.update { it.copy(ready = true, info = info, revision = it.revision + 1) }
    }

    private fun report(error: String) {
        _state.update { it.copy(error = error) }
    }

    fun dismissError() = _state.update { it.copy(error = null) }

    private suspend fun write(block: () -> Unit): Boolean {
        return try {
            changes.withLock {
                withContext(Dispatchers.IO) {
                    block()
                    refresh()
                }
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            report("未能更新本机资料，请检查可用空间")
            false
        }
    }

    suspend fun removePhoto(photo: Photo) = write {
        db.removePhoto(photo.uri)
        if (photo.album.isEmpty()) documents.release(photo.uri)
    }

    suspend fun removeAlbum(album: Album) = write {
        db.removeAlbum(album.uri)
        documents.release(album.uri)
    }

    suspend fun clearPhotos() = write {
        val grants = db.grants()
        db.clearPictures()
        grants.forEach(documents::release)
    }

    suspend fun save(title: String, body: String) = write { db.save(title, body) }
    suspend fun removeSaved(id: Long) = write { db.removeSaved(id) }
    suspend fun clearSaved() = write { db.clearSaved() }

    suspend fun photos(query: String, limit: Int, similar: Photo? = null) = withContext(Dispatchers.IO) {
        if (similar != null) db.similar(similar) else db.photos(PhotoQuery.parse(query), limit)
    }

    suspend fun saved(query: String, limit: Int) = withContext(Dispatchers.IO) { db.saved(query, limit) }
}
