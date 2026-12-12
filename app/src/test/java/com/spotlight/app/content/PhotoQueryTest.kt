package com.spotlight.app.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class PhotoQueryTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = LocalDate.of(2024, 3, 1)
    private fun day(date: String) = LocalDate.parse(date).atStartOfDay(zone).toInstant().toEpochMilli()

    @Test fun calendarAndWordsCanBeCombined() {
        val yesterday = PhotoQuery.parse("昨天的 蓝色  截图", now, zone)
        assertEquals(listOf("蓝色", "截图"), yesterday.terms)
        assertEquals(day("2024-02-29"), yesterday.from)
        assertEquals(day("2024-03-01"), yesterday.until)
        assertEquals(yesterday, PhotoQuery.parse("2024年2月29日 蓝色 截图", now, zone))
        assertEquals(yesterday, PhotoQuery.parse("2024-02-29 蓝色 截图", now, zone))
        assertEquals(day("2024-02-19"), PhotoQuery.parse("上周", now, zone).from)
        assertEquals(day("2024-02-01"), PhotoQuery.parse("上个月", now, zone).from)
        assertNull(PhotoQuery.parse("2024-02-31", now, zone).from)
    }

    @Test fun keywordsIncludeOcrFileAndSynonyms() {
        val index = photoKeywords("Screenshot.png", day("2024-03-01"), localizedLabels("Cat"), "上 海\n车票")
        for (term in listOf("screenshot", "上海", "车票", "猫咪", "宠物", "cat")) {
            assertTrue(term, term in index)
        }
    }

    @Test fun nearbyColorsAndSharedContentRankFirst() {
        fun photo(color: Int, tag: String) =
            Photo("", "", 0, listOf(tag), "", ByteArray(48) { color.toByte() }, "", READY)
        val a = photo(20, "猫")
        assertEquals(1.0, similarity(a, a), 0.00001)
        assertTrue(similarity(a, photo(22, "猫")) > similarity(a, photo(220, "狗")))
        assertEquals(0.0, similarity(a, a.copy(signature = byteArrayOf())), 0.0)
    }
}
