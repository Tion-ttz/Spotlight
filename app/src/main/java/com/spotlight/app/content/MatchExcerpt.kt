package com.spotlight.app.content

/** 对应去空白检索的原文片段，保留 OCR 或笔记中单词间的空格。 */
internal data class MatchExcerpt(val text: String, val highlight: IntRange? = null)

internal fun excerpt(raw: String, terms: List<String>, before: Int = 12): MatchExcerpt {
    val line = raw.replace(whitespace, " ").trim()
    val compact = foldVariants(line).replace(" ", "")
    val match = terms.asSequence().filter { it.isNotBlank() }.mapNotNull { term ->
        val i = compact.indexOf(foldVariants(term), ignoreCase = true)
        if (i >= 0) i until i + term.length else null
    }.minByOrNull { it.first } ?: return MatchExcerpt(line.take(180))
    var first = 0
    var last = 0
    var index = 0
    for (i in line.indices) {
        if (line[i] == ' ') continue
        if (index == match.first) first = i
        if (index == match.last) {
            last = i
            break
        }
        index++
    }
    val start = (first - before).coerceAtLeast(0)
    val prefix = if (start == 0) "" else "…"
    val text = prefix + line.substring(start, (last + 100).coerceAtMost(line.length))
    val offset = prefix.length - start
    return MatchExcerpt(text, first + offset..last + offset)
}
