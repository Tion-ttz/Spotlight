package com.spotlight.app.search

/** 在构建索引时预处理，避免每次键入都重新拆分每个应用的拼音。 */
data class AppEntry(
    val packageName: String,
    val label: String,
    val pinyin: String = "",
) {
    internal val normalized = label.lowercase()
    internal val compact = pinyin.replace(" ", "").lowercase()
    internal val initials = pinyin.split(' ').mapNotNull { it.firstOrNull() }.joinToString("").lowercase()
}

data class AppResult(val entry: AppEntry, val score: Int)

object AppSearch {
    fun search(query: String, apps: List<AppEntry>, limit: Int = 8): List<AppResult> {
        val q = query.trim().lowercase()
        if (q.isEmpty() || limit <= 0) return emptyList()
        val compact = q.filterNot(Char::isWhitespace)
        val parts = Fuzzy.parts(q)
        return apps.mapNotNull { app ->
            val labelScore = Fuzzy.scoreNormalized(q, parts, app.normalized)
            val pinyinScore = when {
                app.pinyin.isEmpty() -> 0
                compact == app.compact -> 895
                compact == app.initials -> 875
                app.compact.startsWith(compact) -> 830 - (app.compact.length - compact.length).coerceAtMost(60)
                app.initials.startsWith(compact) -> 800
                app.compact.contains(compact) -> 700
                else -> 0
            }
            // 避免输入一两个字母时，com / android 之类的包名前缀挤占结果。
            val packageScore = when {
                q.equals(app.packageName, ignoreCase = true) -> 980
                q.length >= 3 && app.packageName.contains(q, ignoreCase = true) -> 450
                else -> 0
            }
            val score = maxOf(labelScore, pinyinScore, packageScore)
            if (score > 0) AppResult(app, score) else null
        }.sortedWith(
            compareByDescending<AppResult> { it.score }
                .thenBy { it.entry.label.length }
                .thenBy { it.entry.normalized }
                .thenBy { it.entry.packageName },
        ).take(limit)
    }
}

object Fuzzy {
    private val whitespace = Regex("\\s+")

    internal fun parts(q: String) = if (q.any(Char::isWhitespace)) q.split(whitespace) else listOf(q)

    fun score(query: String, target: String): Int {
        val q = query.trim().lowercase()
        return scoreNormalized(q, parts(q), target.lowercase())
    }

    internal fun scoreNormalized(q: String, parts: List<String>, target: String): Int {
        if (q.isEmpty() || target.isEmpty()) return 0
        val direct = scoreSingle(q, target)
        if (parts.size == 1 || direct >= 780) return direct
        return maxOf(direct, parts.minOf { scoreSingle(it, target) })
    }

    private fun scoreSingle(q: String, t: String): Int {
        if (q.isEmpty() || q.length > t.length) return 0
        if (t == q) return 1000
        if (t.startsWith(q)) return 900 - (t.length - q.length).coerceAtMost(80)
        val wordStart = t.indexOf(" $q")
        if (wordStart >= 0) return 860 - wordStart.coerceAtMost(60)
        val contained = t.indexOf(q)
        if (contained >= 0) return 780 - contained.coerceAtMost(160)
        var position = 0
        var gaps = 0
        for (c in q) {
            val next = t.indexOf(c, position)
            if (next < 0) return 0
            if (position > 0) gaps += next - position
            position = next + 1
        }
        return (640 - gaps * 8 - (t.length - q.length)).coerceAtLeast(120)
    }

    /** 只有完整命中才高亮，使用原文下标，避免 Unicode 小写转换导致错位。 */
    fun highlightRanges(query: String, target: String): List<IntRange> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val direct = target.indexOf(q, ignoreCase = true)
        if (direct >= 0) return listOf(direct until direct + q.length)
        val hits = sortedSetOf<Int>()
        for (part in parts(q)) {
            var pos = 0
            for (c in part) {
                val next = target.indexOf(c, pos, ignoreCase = true)
                if (next < 0) return emptyList()
                hits.add(next)
                pos = next + 1
            }
        }
        val ranges = mutableListOf<IntRange>()
        for (index in hits) {
            val previous = ranges.lastOrNull()
            if (previous != null && previous.last + 1 == index) {
                ranges[ranges.lastIndex] = previous.first..index
            } else {
                ranges += index..index
            }
        }
        return ranges
    }
}

data class HomeApps(
    val pinned: List<AppEntry> = emptyList(),
    val recent: List<AppEntry> = emptyList(),
    val suggestions: List<AppEntry> = emptyList(),
) {
    companion object {
        const val MAX_PINNED = 8

        /** 保留用户的固定顺序。首页的同一个应用最多出现一次。 */
        fun from(
            apps: List<AppEntry>,
            pinnedPackages: List<String>,
            recentPackages: List<String>,
            showSuggestions: Boolean,
        ): HomeApps {
            val available = apps.associateByTo(linkedMapOf()) { it.packageName }
            val pinned = pinnedPackages.mapNotNull(available::remove).take(MAX_PINNED)
            val recent = recentPackages.asSequence().mapNotNull(available::remove).take(8).toList()
            val suggestions = if (showSuggestions) available.values.take(4) else emptyList()
            return HomeApps(pinned, recent, suggestions)
        }
    }
}
