package com.spotlight.app.search

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection

/** 只访问 HTTPS 接口。限制解压后的实际读取量，不接受跳转到其它站点。 */
internal object Http {
    private const val MAX_BYTES = 1024 * 1024

    suspend fun getText(url: String, timeoutMs: Int = 4000): String? = withTimeoutOrNull(timeoutMs.toLong()) {
        runInterruptible(Dispatchers.IO) {
            var connection: HttpsURLConnection? = null
            try {
                connection = URL(url).openConnection() as? HttpsURLConnection ?: return@runInterruptible null
                connection.apply {
                    connectTimeout = timeoutMs
                    readTimeout = timeoutMs
                    instanceFollowRedirects = false
                    useCaches = false
                    setRequestProperty("User-Agent", "Spotlight/Android")
                    setRequestProperty("Accept", "application/json")
                }
                if (connection.responseCode !in 200..299 || connection.contentLength > MAX_BYTES) {
                    return@runInterruptible null
                }
                connection.inputStream.use { readBody(it) }
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            } finally {
                connection?.disconnect()
            }
        }
    }

    internal fun readBody(input: InputStream): String? {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        val output = ByteArrayOutputStream()
        while (true) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val size = input.read(buffer)
            if (size < 0) break
            if (output.size() + size > MAX_BYTES) return null
            output.write(buffer, 0, size)
        }
        return output.toString("UTF-8")
    }

    fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
