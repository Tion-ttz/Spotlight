package com.spotlight.app.search

import android.util.LruCache
import org.json.JSONObject

data class Translation(
    val query: String,
    val text: String,
    val sourceLang: String,
    val targetLang: String,
    val provider: String,
)

/** 在线结果仅保存在进程内。失败不写入缓存，恢复网络后可以立即重试。 */
object Translator {
    private val cache = LruCache<String, Translation>(64)

    fun containsChinese(text: String): Boolean =
        text.any { it.code in 0x4E00..0x9FFF || it.code in 0x3400..0x4DBF }

    fun hasLetters(text: String): Boolean = text.any(Char::isLetter)

    suspend fun translate(query: String): Translation? {
        val text = query.trim()
        if (text.length !in 1..120 || !hasLetters(text)) return null
        cache.get(text)?.let { return it }
        val pair = if (containsChinese(text)) "zh-CN|en" else "en|zh-CN"
        val url = "https://api.mymemory.translated.net/get?q=${Http.encode(text)}&langpair=${Http.encode(pair)}"
        val body = Http.getText(url) ?: return null
        return parse(text, body)?.also { cache.put(text, it) }
    }

    internal fun parse(text: String, body: String): Translation? {
        val root = try {
            JSONObject(body)
        } catch (_: Exception) {
            return null
        }
        if (root.optInt("responseStatus") != 200) return null
        val value = root.optJSONObject("responseData")?.opt("translatedText") as? String ?: return null
        val translated = value.trim()
        if (translated.isBlank() || translated.length > 1500 || translated.equals(text, ignoreCase = true)) return null
        if (translated.startsWith("PLEASE SELECT", ignoreCase = true) ||
            translated.startsWith("MYMEMORY WARNING", ignoreCase = true)
        ) return null
        val fromChinese = containsChinese(text)
        if (fromChinese && translated.none { it in 'a'..'z' || it in 'A'..'Z' }) return null
        if (!fromChinese && !containsChinese(translated)) return null
        return Translation(
            query = text,
            text = translated,
            sourceLang = if (fromChinese) "zh-CN" else "en",
            targetLang = if (fromChinese) "en" else "zh-CN",
            provider = "MyMemory",
        )
    }
}

fun languageLabel(tag: String): String = when (tag) {
    "en" -> "英文"
    "zh-CN" -> "中文"
    "zh-TW" -> "繁体中文"
    "ja" -> "日文"
    "ko" -> "韩文"
    else -> tag
}
