package com.spotlight.app.content

import android.app.SearchManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.spotlight.app.search.AppEntry
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 系统声明的应用内搜索入口。只有点按目标应用时才附带关键词启动。 */
internal data class SearchDestination(val app: AppEntry, val component: ComponentName) {
    fun open(context: Context, query: String): Boolean = runCatching {
        if (query.isBlank()) return false
        context.startActivity(Intent(Intent.ACTION_SEARCH).setComponent(component)
            .putExtra(SearchManager.QUERY, query.trim()))
    }.isSuccess
}

internal suspend fun searchDestinations(context: Context): List<SearchDestination> = withContext(Dispatchers.IO) {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_SEARCH)
    @Suppress("DEPRECATION")
    // 通过显式组件启动，支持仅声明 ACTION_SEARCH 的公开搜索页。
    pm.queryIntentActivities(intent, 0)
        .asSequence().mapNotNull { resolved ->
            val activity = resolved.activityInfo ?: return@mapNotNull null
            if (!activity.exported || !activity.enabled || !activity.permission.isNullOrBlank() ||
                activity.packageName == context.packageName
            ) return@mapNotNull null
            // 过滤系统内部的无界面处理器。非默认搜索入口应属于用户能启动的应用。
            if (!resolved.isDefault && pm.getLaunchIntentForPackage(activity.packageName) == null) {
                return@mapNotNull null
            }
            val label = runCatching { resolved.loadLabel(pm).toString().trim() }.getOrNull()
                ?.takeIf { it.isNotBlank() }?.take(90) ?: activity.packageName
            SearchDestination(
                AppEntry(activity.packageName, label),
                ComponentName(activity.packageName, activity.name),
            )
        }.distinctBy { it.app.packageName }.sortedBy { it.app.normalized }.toList()
}

/** 站点公开的搜索地址，由系统交给支持该链接的应用或默认浏览器。 */
internal enum class SearchSite(val label: String, val shortName: String, val baseUrl: String) {
    BILIBILI("哔哩哔哩", "哔", "https://search.bilibili.com/all?keyword="),
    ZHIHU("知乎", "知", "https://www.zhihu.com/search?type=content&q="),
    REDNOTE("小红书", "红", "https://www.xiaohongshu.com/search_result?keyword="),
    DOUBAN("豆瓣", "豆", "https://www.douban.com/search?q="),
    GITHUB("GitHub", "GH", "https://github.com/search?q="),
    YOUTUBE("YouTube", "▶", "https://www.youtube.com/results?search_query=");

    fun address(query: String) = baseUrl + URLEncoder.encode(query.trim(), "UTF-8").replace("+", "%20")
}

internal fun openWebAddress(context: Context, raw: String): Boolean {
    val url = webAddress(raw) ?: return false
    return runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
    }.isSuccess
}
