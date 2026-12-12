package com.spotlight.app.search

import android.util.LruCache
import com.spotlight.app.core.TranslationMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal interface SearchSources {
    suspend fun local(pack: String, query: String): LocalResult
    suspend fun define(query: String): OnlineWord?
    suspend fun translate(query: String): Translation?
}

internal data class LocalResult(val lookup: DictionaryLookup, val fallback: Boolean = false)

internal class AndroidSearchSources(private val packs: DictionaryPacks) : SearchSources {
    private val cache = LruCache<String, OnlineWord>(32)

    override suspend fun local(pack: String, query: String): LocalResult {
        val loaded = packs.load(pack)
        return withContext(Dispatchers.Default) {
            LocalResult(loaded.index.lookup(query), loaded.path != pack)
        }
    }

    override suspend fun define(query: String): OnlineWord? = withContext(Dispatchers.IO) {
        cache.get(query)?.let { return@withContext it }
        val result = YoudaoDictionary.lookup(query) ?: if (query.all { it.isLetter() || it == '-' } &&
            !Translator.containsChinese(query)
        ) DictionaryApi.lookup(query) else null
        result?.also { cache.put(query, it) }
    }

    override suspend fun translate(query: String) = withContext(Dispatchers.IO) { Translator.translate(query) }
}

/** 单个搜索窗口的请求状态。所有状态变更在 UI 线程，耗时任务由 SearchSources 切换线程。 */
internal class SearchSession(
    private val scope: CoroutineScope,
    private val sources: SearchSources,
    private val canAutoSend: () -> Boolean = { true },
    private val onResults: (SpotlightResults) -> Unit,
) {
    private var policy = SearchPolicy("", SearchOptions(), external = false)
    private var apps = emptyList<AppEntry>()
    private var localJob: Job? = null
    private var dictionaryJob: Job? = null
    private var translationJob: Job? = null
    private var explanationJob: Job? = null
    private var allowAutomatic = false
    private var indexPending = false
    var results = SpotlightResults()
        private set

    fun search(raw: String, options: SearchOptions, external: Boolean) {
        localJob?.cancel()
        dictionaryJob?.cancel()
        translationJob?.cancel()
        explanationJob?.cancel()
        val query = raw.trim()
        policy = SearchPolicy(query, options, external)
        val plan = policy
        allowAutomatic = plan.auto
        publish(
            SpotlightResults(
                query = query,
                apps = if (options.apps) AppSearch.search(query, apps) else emptyList(),
                calculation = if (options.calculator && plan.math) Calculator.evaluate(query) else null,
                localLoading = plan.localLookup,
            ),
        )
        if (!plan.language) return
        localJob = scope.launch {
            val local = if (plan.localLookup) attempt { sources.local(options.pack, query) } else null
            currentCoroutineContext().ensureActive()
            val lookup = local?.lookup
            val dictionary = lookup.takeIf { options.dictionary }
            val localTranslation = if (options.translation) lookup?.preview() else null
            val duplicate = dictionary?.primary != null && localTranslation != null && !Translator.containsChinese(query)
            val preview = localTranslation.takeUnless { duplicate }

            publish(
                results.copy(
                    dictionary = dictionary,
                    translation = preview,
                    localLoading = false,
                    dictionaryFallback = local?.fallback == true,
                    dictionaryState = availability(options.dictionary && plan.canDefine),
                    translationState = availability(!duplicate && plan.canTranslate),
                ),
            )
            if (allowAutomatic) {
                delay(450)
                if (!allowAutomatic || !canAutoSend() || (options.apps && indexPending) ||
                    results.apps.firstOrNull()?.score?.let { it >= 780 } == true
                ) return@launch
                if (results.dictionaryState == RemoteState.AVAILABLE) defineOnline()
                if (results.translationState == RemoteState.AVAILABLE) translateOnline()
            }
        }
    }

    /** 索引未就绪时还不能排除用户在搜索应用，只允许点按发起的联网请求。 */
    fun awaitAppIndex() {
        indexPending = true
    }

    /** 冷启动期间已经输入的查询也会匹配新索引，不重新提交词典或翻译请求。 */
    fun setApps(entries: List<AppEntry>, ready: Boolean = true) {
        indexPending = !ready
        apps = entries
        val matches = if (policy.options.apps) AppSearch.search(policy.query, apps) else emptyList()
        publish(results.copy(apps = matches))
    }

    fun defineOnline() {
        if (!results.dictionaryState.canStart()) return
        val query = policy.query
        publish(results.copy(dictionaryState = RemoteState.LOADING))
        dictionaryJob = scope.launch {
            val online = attempt { sources.define(query) }
            currentCoroutineContext().ensureActive()
            val dictionary = results.dictionary ?: DictionaryLookup(query, emptyList(), null, null)
            publish(
                results.copy(
                    dictionary = dictionary.copy(online = online),
                    dictionaryState = completion(online),
                ),
            )
        }
    }

    fun translateOnline() {
        if (!results.translationState.canStart()) return
        val query = policy.query
        val preview = results.translation
        publish(
            results.copy(
                translationState = RemoteState.LOADING,
                translation = preview.takeUnless { policy.options.translationMode == TranslationMode.ONLINE_FIRST },
            ),
        )
        translationJob = scope.launch {
            val translated = attempt { sources.translate(query) }
            currentCoroutineContext().ensureActive()
            publish(results.copy(translation = translated ?: preview, translationState = completion(translated)))
        }
    }

    fun explain(raw: String) {
        val word = raw.trim { !it.isLetterOrDigit() }.take(120)
        if (word.isBlank()) return
        explanationJob?.cancel()
        val existing = results.dictionary?.online?.takeIf { it.word.equals(word, ignoreCase = true) }
        publish(results.copy(explanation = WordExplanation(word, loading = true)))
        explanationJob = scope.launch {
            val local = attempt { sources.local(policy.options.pack, word) }?.lookup?.primary
                ?.takeIf { it.word.equals(word, ignoreCase = true) }?.toExplanation()
            currentCoroutineContext().ensureActive()
            val combined = mergeExplanation(local ?: WordExplanation(word), existing)
            val remote = if (existing != null) RemoteState.SUCCESS else availability(policy.canExplainOnline(word))
            publish(results.copy(explanation = combined.copy(onlineState = remote)))
            if (remote == RemoteState.AVAILABLE && allowAutomatic && canAutoSend() && policy.options.dictionary) explainOnline()
        }
    }

    fun explainOnline() {
        val current = results.explanation ?: return
        if (!current.onlineState.canStart()) return
        publish(results.copy(explanation = current.copy(loading = true, onlineState = RemoteState.LOADING)))
        explanationJob = scope.launch {
            val online = attempt { sources.define(current.word) }
            currentCoroutineContext().ensureActive()
            val explanation = mergeExplanation(current, online).copy(onlineState = completion(online))
            publish(results.copy(explanation = explanation))
        }
    }

    fun dismissExplanation() {
        explanationJob?.cancel()
        publish(results.copy(explanation = null))
    }

    /** 防抖期间切到后台时，不再自动发送输入内容。 */
    fun pause() {
        allowAutomatic = false
    }

    private fun publish(value: SpotlightResults) {
        results = value
        onResults(value)
    }

    private fun availability(enabled: Boolean) = if (enabled) RemoteState.AVAILABLE else RemoteState.DISABLED
    private fun completion(value: Any?) = if (value != null) RemoteState.SUCCESS else RemoteState.FAILED
    private fun RemoteState.canStart() = this == RemoteState.AVAILABLE || this == RemoteState.FAILED

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}
