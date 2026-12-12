package com.spotlight.app.content

import android.app.appsearch.AppSearchManager
import android.app.appsearch.GenericDocument
import android.app.appsearch.GlobalSearchSession
import android.app.appsearch.SearchResult
import android.app.appsearch.SearchResults
import android.app.appsearch.SearchSpec
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import java.net.URI
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal data class SharedDocument(
    val source: String,
    val title: String,
    val description: String,
    val url: String?,
)

internal fun searchTerms(query: String): String = Regex("""[\p{L}\p{N}]+""")
    .findAll(query.take(120)).map { it.value }.filter { it != "OR" }.take(10).joinToString(" ")

/** 只将明确的网页地址作为跳转目标，其他内容保持为文本。 */
internal fun webAddress(raw: String): String? = runCatching {
    val uri = URI(raw.trim())
    if (uri.scheme?.lowercase() !in setOf("https", "http") || uri.host.isNullOrBlank() ||
        uri.rawUserInfo != null || uri.port > 65535
    ) null else uri.toASCIIString()
}.getOrNull()

internal fun firstWebAddress(text: String): String? = Regex("""https?://[^\s<>"，。！？、；）】]+""", RegexOption.IGNORE_CASE)
    .findAll(text).mapNotNull { webAddress(it.value.trimEnd('.', ',', '!', '?', ';', ')', ']')) }.firstOrNull()

/** null 表示系统索引没有完成查询，不能将超时视为没有个人内容。 */
internal suspend fun sharedDocuments(context: Context, query: String): List<SharedDocument>? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || query.isBlank()) return emptyList()
    val terms = searchTerms(query)
    if (terms.isBlank()) return emptyList()
    return try {
        withTimeoutOrNull(2500L) { SharedIndex.search(context, terms) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

/**
 * 系统只返回当前调用方有权访问的文档。AppSearch 的搜索在设备上进行，
 * 不向其它应用广播查询词，也不读取未公开的应用数据库。
 */
@RequiresApi(Build.VERSION_CODES.S)
private object SharedIndex {
    private val direct = Executor { runnable -> runnable.run() }

    suspend fun search(context: Context, query: String) = withContext(Dispatchers.IO) {
        val manager = context.getSystemService(AppSearchManager::class.java) ?: return@withContext null
        val spec = SearchSpec.Builder()
            .setTermMatch(SearchSpec.TERM_MATCH_PREFIX)
            .setRankingStrategy(SearchSpec.RANKING_STRATEGY_RELEVANCE_SCORE)
            .setResultCountPerPage(12)
            .build()
        session(manager)?.use { session ->
            session.search(query, spec).use { results ->
                val terms = query.split(' ')
                page(results)?.mapNotNull { project(it.packageName, it.genericDocument, terms) }?.distinct()
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun session(manager: AppSearchManager): GlobalSearchSession? =
        suspendCancellableCoroutine { cont ->
            manager.createGlobalSearchSession(direct) { result ->
                val value = if (result.isSuccess) result.resultValue else null
                cont.resume(value) { value?.close() }
            }
        }

    private suspend fun page(results: SearchResults): List<SearchResult>? = suspendCancellableCoroutine { cont ->
        results.getNextPage(direct) { response ->
            cont.resume(if (response.isSuccess) response.resultValue.orEmpty() else null)
        }
    }

    private fun project(source: String, document: GenericDocument, terms: List<String>): SharedDocument? {
        fun field(vararg names: String): String? = names.asSequence()
            .filter { it in document.propertyNames }
            .mapNotNull { document.getPropertyString(it)?.trim()?.takeIf(String::isNotEmpty) }.firstOrNull()
        val url = field("url", "webUrl")?.let(::webAddress)
        val content = field("description", "text", "body", "snippet", "summary").orEmpty()
        val title = (field("name", "title", "subject") ?: content.lineSequence().first().ifBlank { url ?: return null }).take(120)
        val description = if (content.length > 320) excerpt(content.take(32_768), terms, before = 20).text else content
        return SharedDocument(source, title, description.takeUnless { it == title }.orEmpty(), url)
    }
}
