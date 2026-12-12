package com.spotlight.app.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentRoutingTest {
    @Test fun searchTermsArePlainWordsAndNeverAppSearchOperators() {
        assertEquals("猫 上海 street 2", searchTerms("猫 OR 上海:street -2"))
        assertEquals("", searchTerms(" \t——"))
    }

    @Test fun onlyOrdinaryWebLinksCanBeFollowed() {
        assertEquals("https://example.org/trip?id=7", firstWebAddress("看看 https://example.org/trip?id=7。"))
        assertNull(webAddress("content://media/images/1"))
        assertNull(webAddress("https:///missing-host"))
        assertNull(webAddress("https://abc@example.org/foo"))
        assertNull(firstWebAddress("一段普通的文字"))
    }

    @Test fun siteLinksKeepTheQueryInOneParameter() {
        for (site in SearchSite.entries) {
            val link = site.address("热词 #abc + 1&b=2")
            assertTrue(link.startsWith(site.baseUrl))
            assertTrue(link.endsWith("%20%23abc%20%2B%201%26b%3D2"))
            assertEquals(link, webAddress(link))
        }
    }
}
