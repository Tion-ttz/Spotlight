package com.spotlight.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spotlight.app.R
import com.spotlight.app.core.DictionaryMode
import com.spotlight.app.core.SearchEngine
import com.spotlight.app.search.DictionaryLookup
import com.spotlight.app.search.OfflineWord
import com.spotlight.app.search.OnlineSense
import com.spotlight.app.search.OnlineWord
import com.spotlight.app.search.RemoteState
import com.spotlight.app.search.Translation
import com.spotlight.app.search.WordExplanation
import com.spotlight.app.search.languageLabel
import com.spotlight.app.ui.theme.LocalSpotlightPalette

internal fun LazyListScope.searchResults(
    state: SpotlightUiState,
    viewModel: SpotlightViewModel,
    actions: AppActions,
    hasContent: Boolean,
    personalSections: LazyListScope.() -> Unit,
) {
    val results = state.results
    val query = results.query
    val options = state.options

    results.explanation?.let { explanation ->
        item("explanation") {
            SectionHeader(stringResource(R.string.section_explain))
            ExplanationCard(explanation, viewModel::explainOnline, viewModel::dismissExplanation)
        }
    }
    results.calculation?.let { calculation ->
        item("calculation") {
            SectionHeader(stringResource(R.string.calculator_result))
            CalculationCard(query, calculation) { viewModel.onQueryChanged(calculation) }
        }
    }
    if (results.apps.isNotEmpty()) {
        item("apps") {
            SectionHeader(stringResource(R.string.section_apps), "回车打开首项")
            SpotlightCard {
                results.apps.forEachIndexed { index, match ->
                    if (index > 0) DividerLine(67)
                    AppRow(match.entry, query, actions, match.entry in state.home.pinned)
                }
            }
        }
    } else if (!state.appsReady) {
        item("app_loading") { SpotlightCard { LoadingRow("正在整理应用…") } }
    }

    personalSections()
    if (results.dictionaryFallback) {
        item("fallback") {
            Text(stringResource(R.string.offline_notice), color = LocalSpotlightPalette.current.textSecondary, fontSize = 13.sp)
        }
    }
    if (results.localLoading) {
        item("local_loading") { SpotlightCard { LoadingRow("正在本地查找…") } }
    }
    val lookup = results.dictionary
    if (lookup != null && !lookup.isEmpty || results.dictionaryLoading) {
        item("dictionary") {
            val onlySuggestions = lookup?.primary == null && lookup?.online == null && !results.dictionaryLoading
            SectionHeader(if (onlySuggestions) "相关词" else stringResource(R.string.section_dictionary))
            SpotlightCard {
                if (results.dictionaryLoading) LoadingRow(stringResource(R.string.dictionary_loading))
                if (lookup != null) {
                    DictionaryContent(
                        lookup, options.dictionaryMode == DictionaryMode.ONLINE_FIRST,
                        viewModel::onQueryChanged, viewModel::explainWord,
                    )
                }
            }
        }
    }
    val translation = results.translation
    if (translation != null || results.translationLoading) {
        item("translation") {
            SectionHeader(stringResource(R.string.section_translation))
            SpotlightCard {
                if (translation != null) TranslationContent(translation, viewModel::explainWord)
                if (results.translationLoading) LoadingRow(stringResource(R.string.translation_loading))
            }
        }
    }

    val dictionaryAction = results.dictionaryState.actionable()
    val translationAction = results.translationState.actionable()
    if (dictionaryAction || translationAction || options.web) {
        item("online") {
            SectionHeader(if (dictionaryAction || translationAction) "联网搜索" else stringResource(R.string.section_web))
            SpotlightCard {
                if (dictionaryAction) {
                    OnlineAction(
                        R.drawable.ic_book, "在线查词", "有道 · Dictionary API",
                        results.dictionaryState, viewModel::defineOnline,
                    )
                }
                if (translationAction) {
                    if (dictionaryAction) DividerLine(63)
                    OnlineAction(
                        R.drawable.ic_translate, "在线翻译", "MyMemory",
                        results.translationState, viewModel::translateOnline,
                    )
                }
                if (options.web) {
                    if (dictionaryAction || translationAction) DividerLine(63)
                    WebSearchRow(options.engine, query)
                }
            }
        }
    }
    if (!hasContent && !results.hasAnything && state.appsReady && !state.appLoadFailed && !results.localLoading &&
        !results.dictionaryLoading && !results.translationLoading && !dictionaryAction && !translationAction && !options.web
    ) {
        item("empty") { EmptyState(stringResource(R.string.no_results), stringResource(R.string.no_results_hint)) }
    }
}

private fun RemoteState.actionable() = this == RemoteState.AVAILABLE || this == RemoteState.FAILED

@Composable
private fun OnlineAction(icon: Int, title: String, provider: String, status: RemoteState, action: () -> Unit) {
    val palette = LocalSpotlightPalette.current
    SpotlightRow(onClick = action) {
        Symbol(icon)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(
                if (status == RemoteState.FAILED) "$provider 暂无结果，点按重试" else provider,
                color = palette.textTertiary, fontSize = 12.sp,
            )
        }
        Icon(painterResource(R.drawable.ic_diagonal), null, Modifier.size(18.dp), tint = palette.accent)
    }
}

@Composable
private fun CalculationCard(expression: String, result: String, onUse: () -> Unit) {
    val palette = LocalSpotlightPalette.current
    SpotlightCard {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Symbol(R.drawable.ic_calculator, size = 32.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    expression, color = palette.textSecondary, fontSize = 15.sp,
                    modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                CopyButton(result)
            }
            Text(
                "= $result", color = palette.accent, fontSize = if (result.length < 14) 32.sp else 23.sp,
                lineHeight = if (result.length < 14) 39.sp else 30.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        DividerLine(16)
        TextButton(onClick = onUse, modifier = Modifier.fillMaxWidth()) { Text("使用结果继续计算") }
    }
}

@Composable
private fun DictionaryContent(
    lookup: DictionaryLookup,
    onlineFirst: Boolean,
    onWordClick: (String) -> Unit,
    onExplain: (String) -> Unit,
) {
    val palette = LocalSpotlightPalette.current
    val primary = lookup.primary
    val online = lookup.online
    if (onlineFirst && online != null) OnlineEntry(online, onExplain)
    if (primary != null) {
        if (onlineFirst && online != null) DividerLine(16)
        EntryHeader(primary.word, primary.phonetic, stringResource(R.string.dictionary_source_offline), offlineCopy(primary), onExplain)
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            Text(
                buildAnnotatedString {
                    if (primary.partOfSpeech.isNotBlank()) {
                        append(primary.partOfSpeech)
                        addStyle(SpanStyle(color = palette.textSecondary, fontStyle = FontStyle.Italic), 0, length)
                        append("  ")
                    }
                    append(primary.meaning)
                },
                color = palette.textPrimary, fontSize = 16.sp, lineHeight = 24.sp,
            )
            if (primary.example.isNotBlank()) ExampleText(primary.example)
        }
    }
    if (!onlineFirst && online != null) {
        if (primary != null) DividerLine(16)
        OnlineEntry(online, onExplain)
    }
    val suggestions = lookup.offline.filter { it != primary }
    if (suggestions.isNotEmpty()) {
        val hasEntry = primary != null || online != null
        var expanded by remember(lookup.query, hasEntry) { mutableStateOf(!hasEntry) }
        if (hasEntry) {
            DividerLine(16)
            SpotlightRow(onClick = { expanded = !expanded }) {
                Text("相关词 · ${suggestions.size}", color = palette.accent, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Icon(
                    if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    if (expanded) "收起" else "展开", tint = palette.accent,
                )
            }
        }
        if (expanded) {
            suggestions.forEachIndexed { i, word ->
                if (i > 0 || hasEntry) DividerLine(16)
                SpotlightRow(onClick = { onWordClick(word.word) }) {
                    Text(
                        word.word, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(0.4f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        word.meaning, color = palette.textSecondary, fontSize = 14.sp,
                        modifier = Modifier.weight(0.6f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun EntryHeader(
    word: String,
    phonetic: String?,
    provider: String,
    copyText: String,
    onExplain: (String) -> Unit,
) {
    val palette = LocalSpotlightPalette.current
    Column(Modifier.padding(start = 16.dp, top = 8.dp, end = 8.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Badge(provider)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { onExplain(word) }) { Text(stringResource(R.string.explain_meaning)) }
            CopyButton(copyText)
        }
        Text(word, color = palette.textPrimary, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold)
        if (!phonetic.isNullOrBlank()) {
            Text("/${phonetic.trim('/')}/", color = palette.accent, fontSize = 14.sp, modifier = Modifier.padding(top = 3.dp))
        }
    }
}

@Composable
private fun OnlineEntry(entry: OnlineWord, onExplain: (String) -> Unit) {
    EntryHeader(
        entry.word, entry.phonetic, entry.provider,
        explanationCopyText(WordExplanation(entry.word, entry.phonetic, entry.provider, entry.senses)), onExplain,
    )
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) {
        SenseList(entry.senses, maxSenses = 3, maxDefinitions = 2)
    }
}

@Composable
private fun TranslationContent(translation: Translation, onWordClick: (String) -> Unit) {
    val palette = LocalSpotlightPalette.current
    Column(Modifier.padding(start = 16.dp, end = 10.dp, top = 6.dp, bottom = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${languageLabel(translation.sourceLang)} → ${languageLabel(translation.targetLang)}",
                color = palette.textSecondary, fontSize = 13.sp, modifier = Modifier.weight(1f),
            )
            Badge(translation.provider)
            CopyButton(translation.text)
        }
        Text(
            linkWords(translation.text, palette.accent, onWordClick),
            color = palette.textPrimary, fontSize = 19.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun ExplanationCard(explanation: WordExplanation, onOnline: () -> Unit, onDismiss: () -> Unit) {
    val palette = LocalSpotlightPalette.current
    SpotlightCard {
        Column(Modifier.padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    explanation.word, color = palette.textPrimary, fontSize = 22.sp, lineHeight = 28.sp,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                )
                if (!explanation.isEmpty) CopyButton(explanationCopyText(explanation))
                IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, stringResource(R.string.collapse), tint = palette.textSecondary) }
            }
            if (explanation.provider.isNotBlank()) Badge(explanation.provider)
            if (!explanation.phonetic.isNullOrBlank()) {
                Text("/${explanation.phonetic.trim('/')}/", color = palette.accent, fontSize = 14.sp)
            }
            if (explanation.isEmpty && !explanation.loading) {
                Text(stringResource(R.string.explain_empty), color = palette.textSecondary, fontSize = 14.sp)
            } else {
                SenseList(explanation.senses, maxSenses = 8, maxDefinitions = 6)
            }
            if (!explanation.example.isNullOrBlank()) ExampleText(explanation.example)
            if (explanation.loading) LoadingRow(stringResource(R.string.explain_loading))
        }
        if (explanation.onlineState.actionable()) {
            DividerLine(16)
            OnlineAction(R.drawable.ic_book, "补充在线释义", "有道 · Dictionary API", explanation.onlineState, onOnline)
        }
    }
}

@Composable
private fun ExampleText(text: String) {
    Text(
        text, color = LocalSpotlightPalette.current.textSecondary, fontSize = 14.sp, lineHeight = 21.sp,
        modifier = Modifier.padding(top = 8.dp), fontStyle = FontStyle.Italic,
    )
}

@Composable
private fun WebSearchRow(engine: SearchEngine, query: String) {
    val palette = LocalSpotlightPalette.current
    val context = LocalContext.current
    SpotlightRow(onClick = {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(engine.buildUrl(query))))
        } catch (_: Exception) {
            Toast.makeText(context, "没有可用的浏览器", Toast.LENGTH_SHORT).show()
        }
    }) {
        Symbol(R.drawable.ic_globe)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.web_search_for, query), color = palette.textPrimary,
                fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(engine.label, color = palette.textTertiary, fontSize = 12.sp)
        }
        Icon(painterResource(R.drawable.ic_diagonal), null, Modifier.size(18.dp), tint = palette.accent)
    }
}

private fun offlineCopy(word: OfflineWord): String = buildString {
    append(word.word)
    if (word.phonetic.isNotBlank()) append(" /").append(word.phonetic.trim('/')).append('/')
    append('\n')
    if (word.partOfSpeech.isNotBlank()) append(word.partOfSpeech).append(' ')
    append(word.meaning)
    if (word.example.isNotBlank()) append('\n').append(word.example)
}

@Composable
private fun CopyButton(text: String) {
    val context = LocalContext.current
    IconButton(onClick = { copyToClipboard(context, text) }) {
        Icon(
            painterResource(R.drawable.ic_copy), stringResource(R.string.copy), modifier = Modifier.size(20.dp),
            tint = LocalSpotlightPalette.current.accent,
        )
    }
}

internal fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    val success = clipboard != null && runCatching {
        clipboard.setPrimaryClip(ClipData.newPlainText("Spotlight", text))
    }.isSuccess
    // Android 13 起由系统展示剪贴板确认。
    if (!success || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(context, if (success) R.string.copied else R.string.copy_failed, Toast.LENGTH_SHORT).show()
    }
}

/** 词性 + 释义 + 例句的统一排版，词典卡片和解释卡片共用。 */
@Composable
private fun SenseList(
    senses: List<OnlineSense>,
    maxSenses: Int,
    maxDefinitions: Int,
) {
    val palette = LocalSpotlightPalette.current
    senses.take(maxSenses).forEach { sense ->
        Spacer(Modifier.height(8.dp))
        if (sense.partOfSpeech.isNotBlank()) {
            Text(
                text = sense.partOfSpeech,
                color = palette.textTertiary,
                fontSize = 12.sp,
                fontStyle = FontStyle.Italic,
            )
        }
        sense.definitions.take(maxDefinitions).forEach { definition ->
            Text(
                text = "· ${definition.definition}",
                color = palette.textPrimary,
                fontSize = 14.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (!definition.example.isNullOrBlank()) {
                Text(
                    text = definition.example,
                    color = palette.textTertiary,
                    fontSize = 12.sp,
                    fontStyle = FontStyle.Italic,
                    modifier = Modifier.padding(start = 10.dp, top = 1.dp),
                )
            }
        }
    }
}

/** 把「词语解释」拼成可复制的纯文本。 */
private fun explanationCopyText(explanation: WordExplanation): String {
    val builder = StringBuilder(explanation.word)
    if (!explanation.phonetic.isNullOrBlank()) builder.append(" /").append(explanation.phonetic).append('/')
    explanation.senses.forEach { sense ->
        builder.append('\n')
        if (sense.partOfSpeech.isNotBlank()) builder.append(sense.partOfSpeech).append(' ')
        sense.definitions.forEachIndexed { index, definition ->
            if (index > 0) builder.append('；')
            builder.append(definition.definition)
        }
    }
    if (!explanation.example.isNullOrBlank()) builder.append('\n').append(explanation.example)
    return builder.toString().trim()
}

/** 把英文文本里的单词做成可点击的链接，点一下调用 [onWordClick]。 */
private fun linkWords(
    text: String,
    color: androidx.compose.ui.graphics.Color,
    onWordClick: (String) -> Unit,
) = buildAnnotatedString {
    val word = Regex("[A-Za-z][A-Za-z'’-]*")
    var cursor = 0
    for (match in word.findAll(text)) {
        append(text.substring(cursor, match.range.first))
        val token = match.value
        withLink(
            LinkAnnotation.Clickable(
                tag = token,
                styles = TextLinkStyles(
                    style = SpanStyle(color = color, textDecoration = TextDecoration.Underline),
                ),
                linkInteractionListener = { onWordClick(token) },
            ),
        ) {
            append(token)
        }
        cursor = match.range.last + 1
    }
    if (cursor < text.length) append(text.substring(cursor))
}
