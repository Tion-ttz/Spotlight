package com.spotlight.app.search

import com.spotlight.app.core.DictionaryMode
import com.spotlight.app.core.TranslationMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class SearchSessionTest {
    private val hello = OfflineWord("hello", "", "int.", "你好", "Hello!")
    private val apple = OfflineWord("apple", "", "n.", "苹果", "")
    private val local = DictionaryIndex(listOf(hello, apple))
    private val automatic = SearchOptions(automaticOnline = true)
    private val fake = object : SearchSources {
        val requests = mutableListOf<String>()
        var fail = false
        var slow = false
        var reads = 0

        override suspend fun local(pack: String, query: String): LocalResult {
            reads++
            if (slow) withContext(NonCancellable) { delay(1000) }
            return LocalResult(local.lookup(query), pack == "broken")
        }

        override suspend fun define(query: String): OnlineWord? {
            requests += "define $query"
            if (slow) withContext(NonCancellable) { delay(1000) }
            if (fail) throw IOException()
            return OnlineWord(query, null, listOf(OnlineSense("", listOf(OnlineDefinition("释义", null)))))
        }

        override suspend fun translate(query: String): Translation? {
            requests += "translate $query"
            if (fail) return null
            return Translation(query, "译文", "en", "zh-CN", "MyMemory")
        }
    }

    @Test fun offlineByDefaultUntilAnExplicitAction() = runTest {
        val search = SearchSession(this, fake) {}
        search.search("hello", SearchOptions(), false)
        advanceUntilIdle()
        assertEquals(hello, search.results.dictionary?.primary)
        assertEquals(RemoteState.AVAILABLE, search.results.dictionaryState)
        assertEquals(RemoteState.DISABLED, search.results.translationState)
        assertTrue(fake.requests.isEmpty())
        search.defineOnline()
        search.defineOnline()
        advanceUntilIdle()
        assertEquals(listOf("define hello"), fake.requests)
        assertEquals("hello", search.results.dictionary?.online?.word)
    }

    @Test fun offlineOnlyForbidsEvenExplicitNetworkActions() = runTest {
        val search = SearchSession(this, fake) {}
        search.search("hello", automatic.copy(
            dictionaryMode = DictionaryMode.OFFLINE_ONLY,
            translationMode = TranslationMode.OFFLINE_ONLY,
        ), false)
        advanceUntilIdle()
        search.defineOnline()
        search.translateOnline()
        search.explain("apple,")
        advanceUntilIdle()
        search.explainOnline()
        advanceUntilIdle()
        assertEquals("apple", search.results.explanation?.word)
        assertTrue(fake.requests.isEmpty())
    }

    @Test fun translationAndTapToExplainWorkWithoutDictionarySection() = runTest {
        val search = SearchSession(this, fake) {}
        search.search("苹果", SearchOptions(dictionary = false), false)
        advanceUntilIdle()
        assertNull(search.results.dictionary)
        assertEquals("apple", search.results.translation?.text)
        search.explain("apple!")
        advanceUntilIdle()
        assertEquals("苹果", search.results.explanation?.senses?.single()?.definitions?.single()?.definition)
        assertTrue(fake.requests.isEmpty())
    }

    @Test fun externalQueriesAppsNumbersAndMathDoNotAutoSend() = runTest {
        val search = SearchSession(this, fake) {}
        search.search("sent from outside", automatic, true)
        advanceUntilIdle()
        search.setApps(listOf(AppEntry("org.calendar", "Calendar")))
        for (q in listOf("Calendar", "12345", "1+2", "sqrt(16)", "pi", "user@example.com", "https://example.com", "abc123")) {
            search.search(q, automatic, false)
            advanceUntilIdle()
        }
        assertTrue(fake.requests.toString(), fake.requests.isEmpty())
    }

    @Test fun earlyAppNamesAreSearchableWithoutSendingPinyinToATranslator() = runTest {
        val search = SearchSession(this, fake) {}
        search.awaitAppIndex()
        val item = AppEntry("org.chat", "微信")
        search.setApps(listOf(item), ready = false)
        search.search("微信", automatic, false)
        assertEquals(item, search.results.apps.single().entry)
        search.search("weixin", automatic, false)
        advanceUntilIdle()
        assertTrue(fake.requests.isEmpty())
        search.setApps(listOf(item.copy(pinyin = "wei xin")))
        assertEquals(item.packageName, search.results.apps.single().entry.packageName)
        advanceUntilIdle()
        assertTrue(fake.requests.isEmpty())
    }

    @Test fun matchingPersonalDataNeverStartsAnAutomaticRequest() = runTest {
        var safe = false
        val search = SearchSession(this, fake, canAutoSend = { safe }) {}
        search.search("hello", automatic, false)
        advanceUntilIdle()
        search.explain("hello")
        advanceUntilIdle()
        assertTrue(fake.requests.isEmpty())
        search.defineOnline()
        advanceUntilIdle()
        assertEquals(listOf("define hello"), fake.requests)
        safe = true
        search.search("apple", automatic, false)
        advanceUntilIdle()
        assertEquals(listOf("define hello", "define apple"), fake.requests)
    }

    @Test fun disablingAllLanguageModulesSkipsWork() = runTest {
        val search = SearchSession(this, fake) {}
        search.search("hello", automatic.copy(dictionary = false, translation = false), false)
        advanceUntilIdle()
        assertEquals(0, fake.reads)
        assertTrue(fake.requests.isEmpty())
        assertFalse(search.results.hasAnything)
    }

    @Test fun appIndexArrivingLateReplaysOnlyAppSearch() = runTest {
        val search = SearchSession(this, fake) {}
        search.search("WX", SearchOptions(), false)
        advanceUntilIdle()
        assertTrue(search.results.apps.isEmpty())
        search.setApps(listOf(AppEntry("com.tencent.mm", "微信", "wei xin")))
        assertEquals("微信", search.results.apps.single().entry.label)
        search.setApps(emptyList())
        assertTrue(search.results.apps.isEmpty())
        assertEquals(1, fake.reads)
    }

    @Test fun noSpeculativeNetworkRequestsWhileAppIndexIsCold() = runTest {
        val search = SearchSession(this, fake) {}
        search.awaitAppIndex()
        search.search("Calendar", automatic, false)
        advanceUntilIdle()
        search.setApps(listOf(AppEntry("com.android.calendar", "Calendar")))
        advanceUntilIdle()
        assertEquals("Calendar", search.results.apps.single().entry.label)
        assertTrue(fake.requests.isEmpty())
        search.search("hello", automatic, false)
        advanceUntilIdle()
        assertEquals(listOf("define hello"), fake.requests)
    }

    @Test fun enablingAutomaticSearchDoesNotResubmitExistingText() = runTest {
        val search = SearchSession(this, fake) {}
        search.search("hello", SearchOptions(), false)
        advanceUntilIdle()
        search.pause()
        search.search("hello", automatic, external = true)
        advanceUntilIdle()
        assertEquals(hello, search.results.dictionary?.primary)
        assertTrue(fake.requests.isEmpty())
        search.defineOnline()
        advanceUntilIdle()
        assertEquals(listOf("define hello"), fake.requests)
    }

    @Test fun staleResultsCannotReplaceNewResultsEvenForTheSameQuery() = runTest {
        val search = SearchSession(this, fake) {}
        fake.slow = true
        search.search("hello", SearchOptions(pack = "broken"), false)
        runCurrent()
        fake.slow = false
        search.search("apple", SearchOptions(), false)
        search.search("hello", SearchOptions(), false)
        advanceUntilIdle()
        assertFalse(search.results.dictionaryFallback)
        assertEquals(hello, search.results.dictionary?.primary)
        fake.slow = true
        search.defineOnline()
        runCurrent()
        search.search("hello", SearchOptions(dictionary = false), false)
        advanceUntilIdle()
        assertNull(search.results.dictionary)
        assertFalse(search.results.dictionaryLoading)
    }

    @Test fun debounceIsCancelledOnPauseOrNewInput() = runTest {
        val search = SearchSession(this, fake) {}
        search.search("hel", automatic, false)
        advanceTimeBy(300)
        search.search("hell", automatic, false)
        advanceTimeBy(300)
        search.pause()
        advanceUntilIdle()
        assertTrue(fake.requests.isEmpty())
        search.search("hello", automatic, false)
        advanceUntilIdle()
        assertEquals(listOf("define hello"), fake.requests)
    }

    @Test fun failurePreservesLocalResultsAndAllowsImmediateRetry() = runTest {
        val search = SearchSession(this, fake) {}
        fake.fail = true
        search.search("苹果", automatic.copy(translationMode = TranslationMode.ONLINE_FIRST), false)
        advanceUntilIdle()
        assertEquals(RemoteState.FAILED, search.results.translationState)
        assertEquals(RemoteState.FAILED, search.results.dictionaryState)
        assertEquals("apple", search.results.translation?.text)
        assertEquals(apple, search.results.dictionary?.primary)
        fake.fail = false
        search.translateOnline()
        advanceUntilIdle()
        assertEquals("译文", search.results.translation?.text)
        assertEquals(RemoteState.SUCCESS, search.results.translationState)
    }

    @Test fun cancelledExplanationsStayClosed() = runTest {
        val search = SearchSession(this, fake) {}
        search.search("app", SearchOptions(), false)
        advanceUntilIdle()
        search.explain("app")
        advanceUntilIdle()
        assertTrue(search.results.explanation!!.isEmpty)
        fake.slow = true
        search.explainOnline()
        runCurrent()
        search.dismissExplanation()
        advanceUntilIdle()
        assertNull(search.results.explanation)
    }

    @Test fun truncationPreservesUnicode() {
        val raw = "a".repeat(119)
        assertEquals(raw, singleLineQuery(raw + "🍎"))
        assertEquals("a b", singleLineQuery("a\nb"))
    }
}
