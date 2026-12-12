package com.spotlight.app.search

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class DictionaryIndexTest {
    private val apple = OfflineWord("Apple", "", "n.", "苹果；苹果公司", "An apple a day.")
    private val juice = OfflineWord("juice", "", "n.", "苹果汁", "")
    private val index = DictionaryIndex(listOf(juice, apple))

    @Test fun exactAndReverseLookupOutrankPartialMatches() {
        assertEquals(apple, index.exact(" aPPle "))
        assertEquals(apple, index.lookup("苹果").primary)
        assertEquals(apple, index.lookup("APPLE").primary)
        assertEquals(listOf(apple, juice), index.lookup("苹果").offline)
        assertEquals(juice, index.lookup("苹果汁").primary)
    }

    @Test fun suggestionsAreNeverPassedOffAsDefinitions() {
        assertNull(index.lookup("app").primary)
        assertNull(index.lookup("day").primary)
        assertNull(index.lookup("果").primary)
        assertEquals(listOf(apple), index.lookup("app").offline)
        assertTrue(index.lookup(" ").isEmpty)
    }

    @Test fun lookupLimitsAreIndependent() {
        assertEquals(1, index.lookup("苹果", 1).offline.size)
        assertEquals(2, index.lookup("苹果", 6).offline.size)
        assertTrue(index.lookup("苹果", 0).isEmpty)
    }

    @Test fun packNamesCannotSupplyPathComponents() {
        assertEquals("英语 词库", packName("../英语 词库.json"))
        assertEquals("导入词库", packName(".."))
        assertEquals(48, packName("a".repeat(300)).length)
    }

    @Test fun oversizedSourceIsStoppedDuringCopy() = runTest {
        val data = ByteArray(MAX_PACK_BYTES + 1)
        val output = ByteArrayOutputStream()
        val failure = runCatching { copyBounded(data.inputStream(), output) }.exceptionOrNull()
        assertTrue(failure is PackException)
        assertTrue(output.size() <= MAX_PACK_BYTES)
    }
}
