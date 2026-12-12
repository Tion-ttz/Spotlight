package com.spotlight.app.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSearchTest {
    private val wechat = AppEntry("com.tencent.mm", "微信", "wei xin")
    private val chrome = AppEntry("com.android.chrome", "Google Chrome")
    private val music = AppEntry("com.tencent.qqmusic", "QQ 音乐", "qq yin yue")
    private val maps = AppEntry("com.google.android.apps.maps", "Google Maps")
    private val apps = listOf(chrome, maps, wechat, music)

    @Test fun pinyinIsCaseAndSpaceInsensitive() {
        listOf("WX", "wei XIN", "WeIX", "w x", "xin").forEach { query ->
            assertEquals(query, wechat, AppSearch.search(query, apps).first().entry)
        }
        assertEquals("w x", Pinyin.initials("微信"))
        assertEquals("z f b", Pinyin.initials("支付宝"))
    }

    @Test fun matchesPackagesAndMultiWordLabels() {
        assertEquals(wechat, AppSearch.search("com.tencent.mm", apps).first().entry)
        assertEquals(listOf(wechat, music), AppSearch.search("Tencent", apps).map { it.entry })
        assertEquals(chrome, AppSearch.search("chrome google", apps).single().entry)
        assertEquals(maps, AppSearch.search("google", apps, 1).single().entry)
        assertTrue(AppSearch.search("co", listOf(wechat)).isEmpty())
        assertTrue(AppSearch.search("hello", apps, -1).isEmpty())
    }

    @Test fun onlyCompleteMatchesAreHighlighted() {
        assertTrue(Fuzzy.highlightRanges("WXYZ", "WiFi").isEmpty())
        assertEquals(listOf(0..1, 3..3), Fuzzy.highlightRanges("wei", "Webix"))
        assertEquals(listOf(0..1, 7..8), Fuzzy.highlightRanges("Ch Go", "Google Chrome"))
    }

    @Test fun homeSectionsPreserveOrderAndDoNotRepeatApps() {
        val home = HomeApps.from(
            apps, listOf("uninstalled", wechat.packageName, chrome.packageName),
            listOf(wechat.packageName, maps.packageName, maps.packageName), true,
        )
        assertEquals(listOf(wechat, chrome), home.pinned)
        assertEquals(listOf(maps), home.recent)
        assertEquals(listOf(music), home.suggestions)
        assertEquals(HomeApps(), HomeApps.from(apps, emptyList(), emptyList(), false))
    }
}
