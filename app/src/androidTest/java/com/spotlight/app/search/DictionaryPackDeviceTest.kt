package com.spotlight.app.search

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 在平台真实的 JsonReader 上验证格式，以及导入失败后的回退。 */
class DictionaryPackDeviceTest {
    @Test fun parsesOptionalExampleAndMetadata() = runBlocking {
        val body = """{"name":"测试","meta":{"v":1},"entries":[["Apple","","n.","苹果"]]}"""
        val index = readIndex(body.byteInputStream())
        assertEquals("苹果", index.exact("apple")?.meaning)
        assertEquals("", index.exact("apple")?.example)
    }

    @Test fun rejectsBadRowsAndTrailingContent() = runBlocking {
        for (text in listOf(
            "{}", "[]", """{"entries":[]}""", """{"entries":[[1,"","","数字",""]]}""",
            """{"entries":[["a","","",""]]}""", """{"entries":[["a","","","字母"]]}{}""",
            """{"entries":[["A","","","一"],["a","","","二"]]}""",
            """{"entries":[["bad","not enough"]]}""",
        )) {
            val error = runCatching { readIndex(text.byteInputStream()) }.exceptionOrNull()
            assertTrue(text, error is PackException)
        }
    }

    @Test fun invalidImportFallsBackToTheBundledDictionary() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = File(context.filesDir, "dicts").apply { mkdirs() }
        val file = File.createTempFile("broken", ".json", directory)
        try {
            file.writeText("{")
            val packs = DictionaryPacks(context)
            val loaded = packs.load(file.absolutePath)
            assertTrue(loaded.path.isEmpty())
            assertEquals(3021, loaded.index.size)
            assertTrue(loaded.index.exact("hello") != null)
            assertTrue(packs.remove(file.absolutePath))
        } finally {
            file.delete()
        }
    }
}
