package com.spotlight.app.core

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.spotlight.app.search.Pinyin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrefsDeviceTest {
    @Test fun recentsAreBoundedDeduplicatedOptionalAndSeparateFromPins() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = "spotlight_test_prefs"
        val isolated = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences =
                context.getSharedPreferences(file, mode)
        }
        val prefs = Prefs(isolated)
        try {
            prefs.reset()
            assertFalse(prefs.automaticOnline)
            prefs.pinnedPackages = listOf("a", "a", "b")
            repeat(15) { prefs.recordLaunch("test.$it") }
            prefs.recordLaunch("test.10")
            assertEquals(12, prefs.recentPackages.distinct().size)
            assertEquals("test.10", prefs.recentPackages.first())
            assertEquals(listOf("a", "b"), prefs.pinnedPackages)
            prefs.showRecents = false
            prefs.recordLaunch("new")
            assertFalse("new" in prefs.recentPackages)
            prefs.showRecents = true
            prefs.searchAppsEnabled = false
            prefs.recordLaunch("new")
            assertFalse("new" in prefs.recentPackages)
            prefs.recentPackages = emptyList()
            assertEquals(listOf("a", "b"), prefs.pinnedPackages)
            prefs.automaticOnline = true
            prefs.reset()
            assertTrue(prefs.pinnedPackages.isEmpty())
            assertFalse(prefs.automaticOnline)
        } finally {
            context.deleteSharedPreferences(file)
        }
    }

    @Test fun nativePinyinCanFindAChineseApplicationByItsInitials() {
        val pinyin = Pinyin.of("微信")
        assertEquals("wx", pinyin.split(" ").joinToString("") { it.take(1) })
    }
}
