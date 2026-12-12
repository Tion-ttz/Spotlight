package com.spotlight.app.content

import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

internal data class PictureFeatures(
    val recognizedText: String,
    val tags: List<String>,
    val signature: ByteArray,
    val partial: Boolean,
)

internal data class Photo(
    val uri: String,
    val name: String,
    val date: Long,
    val tags: List<String>,
    val text: String,
    val signature: ByteArray,
    val album: String,
    val state: Int,
) {
    val dateLabel: String get() = if (date > 0) {
        java.time.Instant.ofEpochMilli(date).atZone(ZoneId.systemDefault()).toLocalDate().toString()
    } else "日期未知"
}

internal data class SavedItem(val id: Long, val title: String, val body: String, val savedAt: Long)

internal const val QUEUED = 1
internal const val READY = 2
internal const val PARTIAL = 3
internal const val UNAVAILABLE = 4

private val whitespace = Regex("\\s+")
private val isoDate = Regex("""(\d{4})[-./年](\d{1,2})[-./月](\d{1,2})日?""")

internal fun searchable(text: String) = text.lowercase().replace(whitespace, "")

/** 使用本地日历计算相对日期，跨午夜、闰年或夏令时时也无需重建图片索引。 */
internal data class PhotoQuery(
    val terms: List<String>,
    val from: Long? = null,
    val until: Long? = null,
) {
    companion object {
        fun parse(raw: String, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): PhotoQuery {
            var query = raw.trim().lowercase()
            val monday = today.minusDays(today.dayOfWeek.value - 1L)
            val month = today.withDayOfMonth(1)
            val year = today.withDayOfYear(1)
            val dates = mapOf(
                "今天" to (today to today.plusDays(1)),
                "昨天" to (today.minusDays(1) to today),
                "前天" to (today.minusDays(2) to today.minusDays(1)),
                "本周" to (monday to monday.plusWeeks(1)),
                "上周" to (monday.minusWeeks(1) to monday),
                "本月" to (month to month.plusMonths(1)),
                "上月" to (month.minusMonths(1) to month),
                "上个月" to (month.minusMonths(1) to month),
                "今年" to (year to year.plusYears(1)),
                "去年" to (year.minusYears(1) to year),
            )
            val relative = dates.keys.firstOrNull { query.startsWith(it) }
            val explicit = isoDate.find(query)?.takeIf { it.range.first == 0 }
            val range = when {
                relative != null -> dates.getValue(relative)
                explicit != null -> runCatching {
                    val (y, m, d) = explicit.destructured
                    val start = LocalDate.of(y.toInt(), m.toInt(), d.toInt())
                    start to start.plusDays(1)
                }.getOrNull()
                else -> null
            }
            if (range != null) {
                query = query.drop(relative?.length ?: explicit!!.value.length).trimStart().removePrefix("的")
            }
            val terms = query.split(whitespace).filter(String::isNotEmpty).distinct().take(10)
            return PhotoQuery(
                terms,
                range?.first?.atStartOfDay(zone)?.toInstant()?.toEpochMilli(),
                range?.second?.atStartOfDay(zone)?.toInstant()?.toEpochMilli(),
            )
        }
    }
}

internal fun photoKeywords(name: String, date: Long, tags: List<String>, text: String): String {
    val dates = if (date > 0) {
        val day = java.time.Instant.ofEpochMilli(date).atZone(ZoneId.systemDefault()).toLocalDate()
        "${day.format(DateTimeFormatter.BASIC_ISO_DATE)} $day ${day.year}年${day.monthValue}月${day.dayOfMonth}日"
    } else ""
    // 分隔不同字段，避免文件名最后一字和正文第一字拼成假的命中。
    return listOf(name, dates, tags.joinToString("|"), text).joinToString("|") { searchable(it) }
}

internal const val MIN_SIMILARITY = 0.73

/** 4 × 4 个区域的 RGB 均值与标签相似度。只比较本地的 48 字节特征，不读取原图。 */
internal fun similarity(first: Photo, second: Photo): Double {
    val a = first.signature
    val b = second.signature
    if (a.size != 48 || b.size != 48) return 0.0
    val difference = a.indices.sumOf { index ->
        abs((a[index].toInt() and 255) - (b[index].toInt() and 255))
    }
    val color = 1.0 - difference.toDouble() / (a.size * 255)
    val tags = first.tags.toSet()
    val other = second.tags.toSet()
    val common = tags.intersect(other).size
    val union = tags.size + other.size - common
    return if (union == 0) color else color * 0.72 + 0.28 * common / union
}
