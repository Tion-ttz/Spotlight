package com.spotlight.app.content

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.MediaStore
import android.provider.OpenableColumns
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException

/** 用户只授予所选文档或目录的持久读取权限。没有写入或删除原件的入口。 */
internal class PhotoDocuments(private val resolver: ContentResolver) {
    fun grants(): Set<String> = resolver.persistedUriPermissions
        .filter { it.isReadPermission }.mapTo(mutableSetOf()) { it.uri.toString() }

    fun grant(uri: Uri) {
        require(uri.scheme == ContentResolver.SCHEME_CONTENT)
        resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    fun release(path: String) {
        runCatching {
            resolver.releasePersistableUriPermission(Uri.parse(path), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun file(uri: Uri): PhotoFile {
        require(resolver.getType(uri)?.startsWith("image/") == true)
        val cursor = resolver.query(uri, null, null, null, null) ?: throw IOException()
        return cursor.use {
            if (!it.moveToFirst()) throw IOException()
            val name = it.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { index -> index != -1 }
                ?.let(it::getString).orEmpty()
            fun timestamp(column: String) = it.getColumnIndex(column).takeIf { index -> index != -1 }
                ?.let(it::getLong)?.takeIf { value -> value > 0 }
            val date = timestamp(Document.COLUMN_LAST_MODIFIED) ?: timestamp(MediaStore.Images.Media.DATE_TAKEN)
                ?: timestamp(MediaStore.Images.Media.DATE_MODIFIED)?.times(1000L) ?: 0L
            PhotoFile(uri.toString(), name.cleanName("图片"), date)
        }
    }

    suspend fun album(uri: Uri): Pair<Album, List<PhotoFile>> {
        require(DocumentsContract.isTreeUri(uri))
        val root = DocumentsContract.getTreeDocumentId(uri)
        val directory = DocumentsContract.buildDocumentUriUsingTree(uri, root)
        val label = resolver.query(directory, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }.orEmpty().cleanName("图片文件夹")
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(uri, root)
        val columns = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE, Document.COLUMN_LAST_MODIFIED,
        )
        val files = mutableListOf<PhotoFile>()
        val cursor = resolver.query(children, columns, null, null, null) ?: throw IOException()
        cursor.use {
            // 云端提供程序返回的临时列表不能用于清理已索引的照片。
            if (it.extras.getBoolean(DocumentsContract.EXTRA_LOADING) ||
                it.extras.containsKey(DocumentsContract.EXTRA_ERROR)
            ) throw IOException()
            while (it.moveToNext()) {
                currentCoroutineContext().ensureActive()
                if (!it.getString(2).orEmpty().startsWith("image/")) continue
                val child = DocumentsContract.buildDocumentUriUsingTree(uri, it.getString(0) ?: continue)
                files += PhotoFile(
                    child.toString(), it.getString(1).orEmpty().cleanName("图片"),
                    it.getLong(3).coerceAtLeast(0L), uri.toString(),
                )
            }
        }
        return Album(uri.toString(), label) to files
    }

    private fun String.cleanName(fallback: String) =
        take(180).filterNot { it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' }
            .trim().ifEmpty { fallback }
}
