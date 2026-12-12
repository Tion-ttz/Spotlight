package com.spotlight.app.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NetworkResultTest {
    private fun response(text: String, status: Int = 200) =
        """{"responseStatus":$status,"responseData":{"translatedText":"$text"}}"""

    @Test fun rejectsErrorsEchoesAndMismatchedTranslations() {
        assertNull(Translator.parse("你好", response("您好")))
        assertNull(Translator.parse("hello", response("hello")))
        assertNull(Translator.parse("hello", response("bonjour")))
        assertNull(Translator.parse("hello", response("限流", 429)))
        assertNull(Translator.parse("你好", response("MYMEMORY WARNING: limit reached")))
        assertNull(Translator.parse("你好", ""))
        assertEquals("hello", Translator.parse("你好", response("hello"))?.text)
        assertEquals("你好", Translator.parse("hello", response("你好"))?.text)
    }

    @Test fun textLimitIsInBytesAndAppliedWithoutContentLength() {
        assertEquals("你好", Http.readBody("你好".byteInputStream()))
        assertNull(Http.readBody(ByteArray(1024 * 1024 + 1).inputStream()))
    }

    @Test fun phraseKeepsOriginalTitleAndLocalExamplesSurviveMerge() {
        val online = YoudaoDictionary.parse("""{"fanyi":{"tran":"早上好"}}""", "good morning")!!
        assertEquals("good morning", online.word)
        val entry = WordExplanation("good morning", example = "Good morning, Alex.")
        assertEquals(entry.example, mergeExplanation(entry, online).example)
    }
}
