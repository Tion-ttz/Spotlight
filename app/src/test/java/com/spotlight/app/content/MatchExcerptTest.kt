package com.spotlight.app.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchExcerptTest {
    @Test fun highlightSurvivesWhitespaceAndPrefixTrimming() {
        val text = "晴朗的一天，我们要坐火车出发前往 上 海\n虹桥站。"
        val hit = excerpt(text, listOf("火星", "上海虹桥"), before = 5)
        assertTrue(hit.text.startsWith("…"))
        assertEquals("上 海 虹桥", hit.text.substring(hit.highlight!!))
        assertEquals("Spotlight", excerpt("Spotlight 2026", listOf("spotLIGHT")).run { this.text.substring(highlight!!) })
        assertNull(excerpt("上海", listOf("风景")).highlight)
        assertNull(excerpt("上海", listOf("")).highlight)
    }

    @Test fun variantsAndFullWidthCharactersKeepTheDisplayedTextIntact() {
        val text = "黃山日出 ０５：３０ 集合"
        assertEquals("黄山日出05:30集合", searchable(text))
        assertEquals("猫", searchable("貓"))
        val excerpt = excerpt(text, listOf("黄山"))
        assertEquals("黃山", excerpt.text.substring(excerpt.highlight!!))
        assertEquals("０５：３０", excerpt(text, listOf("05:30")).run { this.text.substring(highlight!!) })
        assertEquals(searchable("薴"), searchable(searchable("薴")))
        assertEquals(listOf("时间", "abc"), searchWords("時間　ＡＢＣ"))
    }

    @Test fun suggestionsOnlyUseAvailableLabelsAndAvoidRepeatingSynonyms() {
        val tags = listOf(localizedLabels("Cat"), localizedLabels("Dog"), listOf("截图", "文字", "白色", "竖屏"))
        val suggestions = photoSuggestions(tags)
        assertEquals(listOf("猫", "狗", "截图"), suggestions.take(3))
        assertTrue("白色" in suggestions)
        assertFalse("猫咪" in suggestions || "竖屏" in suggestions)
        assertTrue(suggestions.all { it in tags.flatten() })
        assertTrue(photoSuggestions(emptyList()).isEmpty())
    }
}
