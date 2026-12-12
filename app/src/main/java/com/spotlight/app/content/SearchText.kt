package com.spotlight.app.content

/** 只用单字等长映射。高亮位置可直接对应原文，收藏与复制仍保留用户的输入。 */
private object HanVariants {
    private const val BASE = 0x3400
    private val simplified by lazy {
        val table = CharArray(0xA000 - BASE)
        javaClass.getResourceAsStream("/spotlight/han-variants.txt")?.bufferedReader()?.useLines { lines ->
            for (line in lines) {
                if (line.startsWith('#')) continue
                for (i in 0 until line.length - 1 step 2) {
                    table[line[i].code - BASE] = line[i + 1]
                }
            }
        }
        table
    }

    fun fold(c: Char): Char = simplified[c.code - BASE].takeUnless { it == '\u0000' } ?: c
}

internal fun foldVariants(value: String): String {
    if (value.none { it.code in 0x3400..0x9FFF || it in '\uFF01'..'\uFF5E' || it == '\u3000' }) return value
    return buildString(value.length) {
        for (c in value) {
            append(when {
                c.code in 0x3400..0x9FFF -> HanVariants.fold(c)
                c in '\uFF01'..'\uFF5E' -> c - 0xFEE0
                c == '\u3000' -> ' '
                else -> c
            })
        }
    }
}

internal val whitespace = Regex("\\s+")
internal fun searchable(text: String) = foldVariants(text).lowercase().replace(whitespace, "")
internal fun searchWords(query: String) = foldVariants(query).trim().lowercase().split(whitespace)
    .filter(String::isNotBlank).distinct().take(10)
