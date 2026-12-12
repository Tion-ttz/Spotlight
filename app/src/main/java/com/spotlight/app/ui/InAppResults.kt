package com.spotlight.app.ui

import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spotlight.app.R
import com.spotlight.app.content.*
import com.spotlight.app.search.AppEntry
import com.spotlight.app.ui.theme.LocalSpotlightPalette
import kotlinx.coroutines.launch

internal fun LazyListScope.appSection(
    state: SpotlightUiState,
    results: ContentResults,
    model: SpotlightViewModel,
    dialogs: ContentDialogs,
    actions: AppActions,
) {
    val all = state.section == SearchSection.ALL
    val query = state.query.trim()
    if (results.shared.isNotEmpty()) {
        item("shared_hits") {
            if (all) SectionHeader("应用内", "查看全部") { model.select(SearchSection.APPS) }
            else SectionHeader("共享的内容")
            SpotlightCard {
                (if (all) results.shared.take(3) else results.shared).forEachIndexed { index, doc ->
                    if (index > 0) DividerLine(62)
                    SpotlightRow(onClick = { dialogs.shared = doc }) {
                        AppIcon(AppEntry(doc.source, doc.source), actions, size = 34.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            val terms = remember(query) { searchTerms(query).split(' ') }
                            val title = remember(doc.title, terms) { excerpt(doc.title, terms) }
                            Text(title.annotated(), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (doc.description.isNotBlank()) {
                                Text(
                                    remember(doc.description, terms) { excerpt(doc.description, terms) }.annotated(),
                                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    fontSize = 13.sp, color = LocalSpotlightPalette.current.textSecondary,
                                )
                            }
                            val source = model.sourceLabel(doc.source)
                            Text(
                                source, color = LocalSpotlightPalette.current.textTertiary, fontSize = 12.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
    if (all) return
    if (results.destinations.isNotEmpty() && state.options.apps) {
        val groups = results.destinations.chunked(4)
        items(groups.size, key = { "app_search_$it" }) { group ->
            val context = LocalContext.current
            val keyboard = LocalSoftwareKeyboardController.current
            if (group == 0) SectionHeader("在已安装的应用中搜索")
            SpotlightCard {
                groups[group].forEachIndexed { index, target ->
                    if (index > 0) DividerLine(62)
                    SpotlightRow(onClick = {
                        when {
                            query.isEmpty() -> requestInput(context) { keyboard?.show() }
                            !target.open(context, query) -> Toast.makeText(context, "此应用暂时无法接收搜索", Toast.LENGTH_SHORT).show()
                        }
                    }) {
                        AppIcon(target.app, actions, size = 36.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(target.app.label, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Text(target.app.packageName, fontSize = 12.sp, color = LocalSpotlightPalette.current.textTertiary)
                        }
                        Icon(
                            androidx.compose.ui.res.painterResource(R.drawable.ic_diagonal),
                            "在${target.app.label}中搜索", Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
    if (state.options.web) {
        item("search_sites") {
            SectionHeader("搜索站点", "应用或浏览器打开")
            SiteGrid(query)
        }
    }
    item("shared_help") {
        val palette = LocalSpotlightPalette.current
        SpotlightCard {
            if (results.sharedLoading) LoadingRow("正在读取应用共享的内容…")
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                val text = when {
                    results.sharedLoading -> "关于应用内搜索"
                    !state.options.apps -> "已关闭应用搜索"
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.S -> "当前系统不支持共享索引"
                    results.sharedUnavailable -> "暂时无法读取共享内容"
                    query.isEmpty() -> "搜应用里的内容"
                    results.shared.isEmpty() -> "没有匹配的共享内容"
                    else -> "关于应用内搜索"
                }
                Text(text, color = palette.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(
                    "Android 12 及以上可以直接显示应用通过 AppSearch 共享的结果。你也可以将文字、链接或截图分享到 Spotlight 收藏。",
                    fontSize = 14.sp, lineHeight = 21.sp, color = palette.textSecondary,
                )
                if (results.sharedUnavailable) {
                    TextButton(onClick = model.content::retryShared) { Text("重新查询") }
                }
                Text(
                    "点按应用或站点才会把关键词交给对方。",
                    fontSize = 12.sp, lineHeight = 19.sp, color = palette.textTertiary,
                )
            }
        }
    }
}

private fun requestInput(context: android.content.Context, focus: () -> Unit) {
    focus()
    Toast.makeText(context, "请先输入关键词", Toast.LENGTH_SHORT).show()
}

@Composable
private fun SiteGrid(query: String) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val palette = LocalSpotlightPalette.current
    SpotlightCard {
        Column(Modifier.fillMaxWidth().padding(7.dp)) {
            SearchSite.entries.chunked(3).forEach { sites ->
                Row(Modifier.fillMaxWidth()) {
                    sites.forEach { site ->
                        Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) {
                                when {
                                    query.isEmpty() -> requestInput(context) { keyboard?.show() }
                                    !openWebAddress(context, site.address(query)) ->
                                        Toast.makeText(context, "没有可用的浏览器或应用", Toast.LENGTH_SHORT).show()
                                }
                            }.padding(vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            val accent = when (site) {
                                SearchSite.BILIBILI -> if (palette.isDark) 0xFFFFACCF else 0xFFAE2763
                                SearchSite.ZHIHU -> if (palette.isDark) 0xFF93C5FF else 0xFF165DB2
                                SearchSite.REDNOTE, SearchSite.YOUTUBE -> if (palette.isDark) 0xFFFF9A9F else 0xFFB71730
                                SearchSite.DOUBAN -> if (palette.isDark) 0xFF68E1AF else 0xFF0B704C
                                SearchSite.GITHUB -> if (palette.isDark) 0xFFDBD1FF else 0xFF644D93
                            }.let { androidx.compose.ui.graphics.Color(it) }
                            Box(
                                Modifier.size(42.dp).background(accent.copy(alpha = 0.13f), RoundedCornerShape(14.dp)),
                                contentAlignment = Alignment.Center,
                            ) { Text(site.shortName, fontSize = 17.sp, color = accent, fontWeight = FontWeight.Bold) }
                            Text(site.label, color = palette.textPrimary, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SharedDetail(item: SharedDocument, model: SpotlightViewModel, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = close,
        title = { Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Badge("来自 ${item.source}")
                if (item.description.isNotBlank()) SelectionContainer { Text(item.description) }
                item.url?.let { WebLinkButton(it) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val content = listOfNotNull(item.description.ifBlank { null }, item.url).joinToString("\n").ifBlank { item.title }
                scope.launch {
                    if (model.library.save(item.title, content)) {
                        Toast.makeText(context, "已保存到收藏", Toast.LENGTH_SHORT).show()
                        close()
                    }
                }
            }) { Text("收藏摘要") }
        },
        dismissButton = { TextButton(onClick = close) { Text("关闭") } },
    )
}
