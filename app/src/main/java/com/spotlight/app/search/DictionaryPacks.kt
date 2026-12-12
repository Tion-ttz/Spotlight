package com.spotlight.app.search

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.JsonReader
import android.util.JsonToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream

internal const val MAX_PACK_BYTES = 8 * 1024 * 1024
internal const val MAX_ENTRIES = 50_000

class PackException(message: String) : IOException(message)

data class DictionaryPack(val path: String, val label: String, val bytes: Long)
data class LoadedDictionary(val path: String, val index: DictionaryIndex)

/** 只在私有目录管理词库。用户选择的文档以流的形式读取，文件名仅用作显示名称。 */
class DictionaryPacks(private val context: Context) {
    private val directory get() = File(context.filesDir, "dicts")
    private val mutex = Mutex()
    private var cached: LoadedDictionary? = null

    suspend fun load(path: String): LoadedDictionary = withContext(Dispatchers.IO) {
        mutex.withLock {
            cached?.takeIf { it.path == path } ?: run {
                val imported = packFile(path)?.let { file ->
                    try {
                        requireValidSize(file)
                        LoadedDictionary(path, file.inputStream().use { readIndex(it) })
                    } catch (_: IOException) {
                        null
                    }
                }
                val result = imported ?: cached?.takeIf { it.path.isEmpty() } ?: LoadedDictionary(
                    "", context.assets.open("offline_dictionary.json").use { readIndex(it) },
                )
                cached = result
                result
            }
        }
    }

    suspend fun list(): List<DictionaryPack> = withContext(Dispatchers.IO) {
        directory.listFiles().orEmpty()
            .filter { packFile(it.absolutePath) != null }
            .sortedBy { it.name.lowercase() }
            .map { DictionaryPack(it.absolutePath, it.nameWithoutExtension, it.length()) }
    }

    suspend fun remove(path: String): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val file = packFile(path) ?: return@withLock false
            if (!file.delete()) return@withLock false
            if (cached?.path == path) cached = null
            true
        }
    }

    suspend fun import(uri: Uri): LoadedDictionary = withContext(Dispatchers.IO) {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) throw PackException("请选择文件管理器中的 JSON 文档")
        val resolver = context.contentResolver
        val displayName = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException()
        val temp = File.createTempFile("import-", ".part", directory)
        try {
            val source = resolver.openInputStream(uri) ?: throw IOException()
            source.use { input -> temp.outputStream().use { output -> copyBounded(input, output) } }
            requireValidSize(temp)
            val index = temp.inputStream().use { readIndex(it) }
            mutex.withLock {
                currentCoroutineContext().ensureActive()
                val name = packName(displayName)
                var destination = File(directory, "$name.json")
                var suffix = 2
                while (destination.exists()) destination = File(directory, "$name (${suffix++}).json")
                if (!temp.renameTo(destination)) throw IOException()
                LoadedDictionary(destination.absolutePath, index).also { cached = it }
            }
        } finally {
            temp.delete()
        }
    }

    private fun packFile(path: String): File? {
        if (path.isEmpty()) return null
        val file = File(path)
        return file.takeIf {
            it.parentFile == directory && it.extension.equals("json", ignoreCase = true) && it.isFile &&
                runCatching { it.canonicalFile.parentFile == directory.canonicalFile }.getOrDefault(false)
        }
    }

    private fun requireValidSize(file: File) {
        if (file.length() == 0L) throw PackException("词库文件是空的")
        if (file.length() > MAX_PACK_BYTES) throw PackException("词库不能超过 8 MB")
    }
}

internal fun packName(raw: String?): String = raw.orEmpty().substringBeforeLast('.')
    .filter { it.isLetterOrDigit() || it in " _-()（）" }
    .trim().take(48).ifEmpty { "导入词库" }

internal suspend fun copyBounded(input: InputStream, output: OutputStream) {
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var total = 0
    while (true) {
        currentCoroutineContext().ensureActive()
        val count = input.read(buffer)
        if (count < 0) break
        total += count
        if (total > MAX_PACK_BYTES) throw PackException("词库不能超过 8 MB")
        output.write(buffer, 0, count)
    }
}

/** 使用 Android 流式解析器逐条校验，避免同时在内存里保留整份 JSON 和词条对象。 */
internal suspend fun readIndex(input: InputStream): DictionaryIndex {
    val words = mutableListOf<OfflineWord>()
    val seen = HashSet<String>()
    var foundEntries = false
    try {
        JsonReader(InputStreamReader(input, Charsets.UTF_8.newDecoder()).buffered()).use { reader ->
            reader.beginObject()
            while (reader.hasNext()) {
                if (reader.nextName() != "entries") {
                    reader.skipValue()
                    continue
                }
                require(!foundEntries)
                foundEntries = true
                reader.beginArray()
                while (reader.hasNext()) {
                    if (words.size >= MAX_ENTRIES) throw PackException("词库最多支持 50,000 条")
                    if (words.size % 256 == 0) currentCoroutineContext().ensureActive()
                    reader.beginArray()
                    val word = reader.field(120)
                    val phonetic = reader.field(200)
                    val part = reader.field(64)
                    val meaning = reader.field(2048)
                    val example = if (reader.hasNext()) reader.field(2048) else ""
                    reader.endArray()
                    if (word.isBlank() || meaning.isBlank()) {
                        throw PackException("第 ${words.size + 1} 条缺少单词或释义")
                    }
                    if (!seen.add(word.lowercase())) throw PackException("第 ${words.size + 1} 条单词重复")
                    words.add(OfflineWord(word, phonetic, part, meaning, example))
                }
                reader.endArray()
            }
            reader.endObject()
            require(reader.peek() == JsonToken.END_DOCUMENT)
        }
        if (words.isEmpty()) throw PackException("词库中没有可用的 entries 词条")
        return DictionaryIndex(words)
    } catch (e: PackException) {
        throw e
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        throw PackException("无法解析词库，请检查 UTF-8 编码和第 ${words.size + 1} 条附近的 JSON 格式")
    }
}

private fun JsonReader.field(maxLength: Int): String {
    require(peek() == JsonToken.STRING)
    return nextString().trim().also { require(it.length <= maxLength) }
}
