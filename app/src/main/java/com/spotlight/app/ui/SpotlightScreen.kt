package com.spotlight.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spotlight.app.R
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spotlight.app.content.SearchSection
import com.spotlight.app.search.AppEntry
import com.spotlight.app.search.HomeApps
import com.spotlight.app.search.SearchOptions
import com.spotlight.app.ui.theme.Dimen
import com.spotlight.app.ui.theme.LocalSpotlightPalette

@Composable
internal fun SpotlightScreen(
    viewModel: SpotlightViewModel,
    state: SpotlightUiState,
    focusRequest: Int,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val palette = LocalSpotlightPalette.current
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    val list = rememberLazyListState()
    val density = LocalDensity.current
    val height = LocalWindowInfo.current.containerSize.height
    val compact = height < with(density) { 520.dp.roundToPx() }
    val shortWindow = height - WindowInsets.ime.getBottom(density) < with(density) { 315.dp.roundToPx() }
    var selected by remember(focusRequest) { mutableStateOf<AppEntry?>(null) }
    var clearHistory by remember(focusRequest) { mutableStateOf(false) }
    val content by viewModel.content.state.collectAsStateWithLifecycle()
    val library by viewModel.library.state.collectAsStateWithLifecycle()
    val dialogs = remember(focusRequest) { ContentDialogs() }
    val actions = AppActions(
        revision = state.iconRevision,
        iconFor = viewModel::icon,
        open = { entry ->
            if (viewModel.launch(entry)) onDismiss()
            else Toast.makeText(context, "无法打开${entry.label}，已刷新应用列表", Toast.LENGTH_SHORT).show()
        },
        menu = { selected = it },
    )

    LaunchedEffect(focusRequest, state.draft?.external) {
        if (state.draft == null) {
            focus.requestFocus()
            keyboard?.show()
        }
    }
    LaunchedEffect(state.query, state.section, state.results.explanation?.word, content.similarTo?.uri) {
        list.scrollToItem(0)
    }
    BackHandler(enabled = state.section != SearchSection.ALL) {
        if (content.similarTo != null) viewModel.content.findSimilar(null) else viewModel.select(SearchSection.ALL)
    }
    BackHandler(enabled = state.results.explanation != null) { viewModel.dismissExplanation() }

    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(palette.scrimTop, palette.scrimBottom)))
            .onPreviewKeyEvent {
                if (it.key == Key.Escape && it.type == KeyEventType.KeyUp) {
                    if (state.results.explanation != null) viewModel.dismissExplanation() else onDismiss()
                    true
                } else false
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        if (state.draft?.external != true) {
            Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { onDismiss() } })
        }
        if (state.draft?.external != true) Column(
            Modifier.displayCutoutPadding().statusBarsPadding().navigationBarsPadding().imePadding()
                .widthIn(max = 620.dp).fillMaxWidth().padding(horizontal = Dimen.ScreenHorizontalPadding),
        ) {
            Spacer(Modifier.height(if (compact) 6.dp else 22.dp))
            SearchField(
                state.query, state.section, focus, onChange = viewModel::onQueryChanged,
                onClear = {
                    viewModel.onQueryChanged("")
                    focus.requestFocus()
                    keyboard?.show()
                },
                onSettings = onOpenSettings,
                onSearch = {
                    val match = state.results.apps.firstOrNull()
                    if (state.section == SearchSection.ALL && match != null && state.results.calculation == null) actions.open(match.entry)
                    else keyboard?.hide()
                },
            )
            Spacer(Modifier.height(if (compact) 5.dp else 9.dp))
            val selectSection: (SearchSection) -> Unit = { tab ->
                if (state.query.isBlank() && tab != SearchSection.ALL) keyboard?.hide()
                viewModel.select(tab)
            }
            if (!shortWindow) {
                SectionStrip(state.section, selectSection)
                Spacer(Modifier.height(if (compact) 6.dp else 12.dp))
            }
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(Dimen.SectionSpacing),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                if (shortWindow) item("tabs") { SectionStrip(state.section, selectSection) }
                if (state.section != SearchSection.ALL) {
                    contentSections(state, viewModel, dialogs, content, library, actions)
                } else if (state.query.isBlank()) {
                    if (state.home.pinned.isNotEmpty()) {
                        item("pinned") {
                            SectionHeader(stringResource(R.string.pinned_apps), stringResource(R.string.pinned_help))
                            AppGrid(state.home.pinned, actions)
                        }
                    }
                    if (state.home.recent.isNotEmpty()) {
                        item("recent") {
                            SectionHeader(stringResource(R.string.recent_apps), stringResource(R.string.clear)) { clearHistory = true }
                            AppGrid(state.home.recent, actions)
                        }
                    }
                    if (state.home.suggestions.isNotEmpty()) {
                        item("suggested") {
                            SectionHeader(stringResource(R.string.suggested_apps), stringResource(R.string.pin_help))
                            AppGrid(state.home.suggestions, actions)
                        }
                    }
                    if (!state.appsReady) {
                        item("app_loading") { SpotlightCard { LoadingRow("正在整理应用…") } }
                    }
                    item("examples") { Examples(state.options, viewModel::onQueryChanged, onOpenSettings) }
                } else {
                    searchResults(state, viewModel, actions, content.hasContent || content.localLoading || content.sharedLoading) {
                        contentSections(state, viewModel, dialogs, content, library, actions)
                    }
                }
                if (state.appLoadFailed && state.section == SearchSection.ALL) {
                    item("app_error") {
                        SpotlightCard {
                            SpotlightRow(onClick = viewModel::retryApps) {
                                Text("无法读取应用列表，点按重试", color = palette.accent)
                            }
                        }
                    }
                }
            }
        }
    }

    key(focusRequest) { LibraryDialogs(dialogs, viewModel, library, state.draft, onDismiss) }

    selected?.let { app ->
        AppMenu(
            app, actions, state.home, onDismiss = { selected = null },
            onPin = {
                if (!viewModel.togglePin(app)) {
                    Toast.makeText(context, "最多固定 ${HomeApps.MAX_PINNED} 个应用", Toast.LENGTH_SHORT).show()
                }
            },
            onForget = { viewModel.forget(app) },
        )
    }

    if (clearHistory) {
        AlertDialog(
            onDismissRequest = { clearHistory = false },
            title = { Text("清除最近使用记录？") },
            text = { Text("固定应用会保留。") },
            confirmButton = {
                TextButton(onClick = { viewModel.clearRecents(); clearHistory = false }) { Text("清除") }
            },
            dismissButton = { TextButton(onClick = { clearHistory = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun SearchField(
    query: String,
    section: SearchSection,
    focus: FocusRequester,
    onChange: (String) -> Unit,
    onClear: () -> Unit,
    onSettings: () -> Unit,
    onSearch: () -> Unit,
) {
    val palette = LocalSpotlightPalette.current
    val hint = when (section) {
        SearchSection.ALL -> stringResource(R.string.search_hint)
        SearchSection.PHOTOS -> "照片里的文字、颜色、日期"
        SearchSection.APPS -> "在应用里搜索"
        SearchSection.SAVED -> "搜笔记、链接和标题"
    }
    val fieldLabel = stringResource(R.string.search)
    val keyboard = LocalSoftwareKeyboardController.current
    var editing by remember { mutableStateOf(TextFieldValue(query, TextRange(query.length))) }
    // 保留输入法组合区，使用示例词或继续计算时把光标放到末尾。
    val value = if (editing.text == query) editing else TextFieldValue(query, TextRange(query.length))
    SideEffect { if (value != editing) editing = value }
    Row(
        Modifier.fillMaxWidth().heightIn(min = Dimen.SearchFieldHeight)
            .clip(Dimen.fieldShape).background(palette.fieldBackground)
            .border(1.dp, palette.fieldBorder, Dimen.fieldShape)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.ic_search), null, Modifier.size(23.dp),
            tint = palette.accent,
        )
        Spacer(Modifier.width(11.dp))
        BasicTextField(
            value = value,
            onValueChange = {
                editing = it
                if (it.text != query) onChange(it.text)
            },
            singleLine = true,
            textStyle = TextStyle(color = palette.textPrimary, fontSize = 17.sp),
            cursorBrush = SolidColor(palette.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            modifier = Modifier.weight(1f).focusRequester(focus)
                .heightIn(min = 48.dp).semantics { contentDescription = fieldLabel },
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.fillMaxWidth()) {
                    if (query.isEmpty()) {
                        Text(
                            hint, color = palette.textTertiary, fontSize = 16.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
            },
        )
        if (query.isNotEmpty()) {
            IconButton(onClick = onClear) {
                Icon(Icons.Default.Close, stringResource(R.string.clear_search), tint = palette.textTertiary, modifier = Modifier.size(20.dp))
            }
        }
        Box(Modifier.size(1.dp, 22.dp).background(palette.divider))
        IconButton(onClick = { keyboard?.hide(); onSettings() }) {
            Icon(Icons.Default.Settings, stringResource(R.string.open_settings), tint = palette.textSecondary, modifier = Modifier.size(21.dp))
        }
    }
}

@Composable
private fun AppMenu(
    app: AppEntry,
    actions: AppActions,
    home: HomeApps,
    onDismiss: () -> Unit,
    onPin: () -> Unit,
    onForget: () -> Unit,
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app, actions)
                Spacer(Modifier.width(12.dp))
                Text(app.label, fontSize = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        },
        text = {
            Column {
                SpotlightRow(onClick = { onDismiss(); onPin() }) {
                    Text(if (app in home.pinned) "取消固定" else "固定到首页")
                }
                if (app in home.recent) {
                    SpotlightRow(onClick = { onDismiss(); onForget() }) { Text("从最近使用中移除") }
                }
                SpotlightRow(onClick = {
                    onDismiss()
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", app.packageName, null))
                    if (runCatching { context.startActivity(intent) }.isFailure) {
                        Toast.makeText(context, "无法打开应用信息", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("应用信息") }
                SpotlightRow(onClick = { onDismiss(); copyToClipboard(context, app.packageName) }) {
                    Text("复制包名")
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

@Composable
private fun Examples(options: SearchOptions, onSelect: (String) -> Unit, onSettings: () -> Unit) {
    val palette = LocalSpotlightPalette.current
    val items = buildList {
        if (options.dictionary) add(Example(R.drawable.ic_book, "查词", stringResource(R.string.example_word_1), palette.accent))
        if (options.translation) add(Example(R.drawable.ic_translate, "翻译", stringResource(R.string.example_word_3), if (palette.isDark) Color(0xFF6BE4CA) else Color(0xFF087361)))
        if (options.calculator) add(Example(R.drawable.ic_calculator, "计算", stringResource(R.string.example_calculation), if (palette.isDark) Color(0xFFFFC68E) else Color(0xFFAE500A)))
    }
    if (items.isNotEmpty()) {
        SectionHeader(stringResource(R.string.try_dictionary))
        SpotlightCard {
            items.forEachIndexed { index, item ->
                if (index > 0) DividerLine(62)
                SpotlightRow(onClick = { onSelect(item.query) }) {
                    Symbol(item.icon, item.color)
                    Spacer(Modifier.width(12.dp))
                    Text(item.name, color = palette.textPrimary, fontWeight = FontWeight.Medium, fontSize = 15.sp)
                    Spacer(Modifier.width(14.dp))
                    Text(
                        item.query, color = palette.textSecondary, fontSize = 14.sp, modifier = Modifier.weight(1f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Icon(painterResource(R.drawable.ic_diagonal), null, Modifier.size(16.dp), tint = palette.textTertiary)
                }
            }
        }
    } else if (!options.apps && !options.web) {
        EmptyState("搜索项目已全部关闭", "在设置中选择要搜索的内容")
    }
    if (options.dictionary || options.translation) {
        val auto = options.automaticOnline && (
            options.dictionary && options.dictionaryMode != com.spotlight.app.core.DictionaryMode.OFFLINE_ONLY ||
                options.translation && options.translationMode != com.spotlight.app.core.TranslationMode.OFFLINE_ONLY
            )
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp).clip(Dimen.rowShape)
                .clickable(onClick = onSettings).heightIn(min = 44.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (auto) Icons.Default.Settings else Icons.Default.Lock, null,
                Modifier.size(14.dp), tint = palette.textSecondary,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                if (auto) "已开启自动联网查询" else "输入时仅在本机搜索",
                color = palette.textSecondary, fontSize = 12.sp,
            )
        }
    }
}

private data class Example(val icon: Int, val name: String, val query: String, val color: Color)
