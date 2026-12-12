package com.spotlight.app.search

import java.util.PriorityQueue

data class OfflineWord(
    val word: String,
    val phonetic: String,
    val partOfSpeech: String,
    val meaning: String,
    val example: String,
)

/** 每个词库构建一次。精确查词走映射表，模糊查词只保留得分最高的若干个结果。 */
class DictionaryIndex(entries: List<OfflineWord>) {
    private val words = entries.associateBy { it.word.lowercase() }
    val size: Int get() = words.size

    fun exact(query: String): OfflineWord? = words[query.trim().lowercase()]

    fun lookup(query: String, limit: Int = 6): DictionaryLookup {
        val q = query.trim().lowercase()
        if (q.isEmpty() || limit <= 0) return DictionaryLookup(query, emptyList(), null, null)
        val best = PriorityQueue<Match>(compareBy<Match> { it.score }
            .thenByDescending { it.entry.word.length }.thenByDescending { it.entry.word })
        for ((word, entry) in words) {
            val score = when {
                word == q -> 1000
                word.startsWith(q) -> 860
                word.contains(q) -> 720
                entry.meaning.equals(q, ignoreCase = true) -> 980
                entry.meaning.contains(q, ignoreCase = true) ->
                    if (hasMeaning(entry, q)) 950 else 640
                q.length >= 2 && entry.example.contains(q, ignoreCase = true) -> 400
                else -> continue
            }
            if (best.size == limit && score < best.peek()!!.score) continue
            best.offer(Match(entry, score))
            if (best.size > limit) best.poll()
        }

        val ranked = best.toList().sortedWith(best.comparator().reversed())
        // 相关词可以用来补全输入，不能拿它的释义当作别的单词的解释或译文。
        val primary = ranked.firstOrNull()?.takeIf { it.score >= 950 }?.entry
        return DictionaryLookup(query, ranked.map { it.entry }, null, primary)
    }

    private fun hasMeaning(entry: OfflineWord, query: String) = entry.meaning
        .split('，', ',', '；', ';', '、')
        .any { it.trim().equals(query, ignoreCase = true) }

    private data class Match(val entry: OfflineWord, val score: Int)
}
