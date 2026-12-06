package com.spotlight.app.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 「词语解释」的数据整理：离线释义拆分、在线释义替换。 */
class WordExplanationTest {

    private fun offline(
        word: String = "hello",
        phonetic: String = "hə'ləʊ",
        pos: String = "int.",
        meaning: String = "喂；哈罗",
        example: String = "",
    ) = OfflineWord(word, phonetic, pos, meaning, example)

    @Test
    fun `中文多义按分号拆成多条释义`() {
        val explanation = offline(meaning = "喂；哈罗；表示问候").toExplanation()

        assertEquals("hello", explanation.word)
        assertEquals("hə'ləʊ", explanation.phonetic)
        assertEquals("int.", explanation.senses.single().partOfSpeech)
        assertEquals(
            listOf("喂", "哈罗", "表示问候"),
            explanation.senses.single().definitions.map { it.definition },
        )
        assertFalse(explanation.isEmpty)
        assertFalse(explanation.loading)
    }

    @Test
    fun `单条释义不会被拆开`() {
        val explanation = offline(meaning = "苹果", pos = "n.").toExplanation()

        assertEquals(listOf("苹果"), explanation.senses.single().definitions.map { it.definition })
    }

    @Test
    fun `空音标与空例句不会留下空字段`() {
        val explanation = offline(phonetic = "", example = "").toExplanation()

        assertNull(explanation.phonetic)
        assertNull(explanation.example)
    }

    @Test
    fun `例句会带进解释卡`() {
        val explanation = offline(example = "Hello, it's nice to meet you.").toExplanation()

        assertEquals("Hello, it's nice to meet you.", explanation.example)
    }

    @Test
    fun `在线释义回来后替换本地释义并关闭加载态`() {
        val local = offline().toExplanation().copy(loading = true)
        val online = OnlineWord(
            word = "hello",
            phonetic = null,
            senses = listOf(
                OnlineSense("int.", listOf(OnlineDefinition("喂，哈罗", null))),
            ),
            provider = "有道词典",
        )

        val merged = mergeExplanation(local, online)

        assertEquals("有道词典", merged.provider)
        // 在线没给音标时沿用本地的
        assertEquals("hə'ləʊ", merged.phonetic)
        assertEquals("喂，哈罗", merged.senses.single().definitions.single().definition)
        assertFalse(merged.loading)
    }

    @Test
    fun `在线查不到时保留本地释义只关闭加载态`() {
        val local = offline().toExplanation().copy(loading = true)

        val merged = mergeExplanation(local, null)

        assertEquals(local.senses, merged.senses)
        assertEquals("离线词典", merged.provider)
        assertFalse(merged.loading)
    }

    @Test
    fun `在线返回空释义时也不清空本地内容`() {
        val local = offline().toExplanation().copy(loading = true)
        val empty = OnlineWord(word = "hello", phonetic = null, senses = emptyList())

        val merged = mergeExplanation(local, empty)

        assertTrue(merged.senses.isNotEmpty())
        assertFalse(merged.loading)
    }
}
