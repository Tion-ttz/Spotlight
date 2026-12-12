package com.spotlight.app.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spotlight.app.R
import com.spotlight.app.content.*
import com.spotlight.app.settings.ConfirmDialog
import com.spotlight.app.ui.theme.LocalSpotlightPalette
import java.net.URI
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch

internal fun LazyListScope.savedSection(
    state: SpotlightUiState,
    results: ContentResults,
    model: SpotlightViewModel,
    dialogs: ContentDialogs,
    status: LibraryStatus,
) {
    val all = state.section == SearchSection.ALL
    item("saved_header") {
        if (all) {
            SectionHeader("收藏", "查看全部") { model.select(SearchSection.SAVED) }
        } else {
            SectionHeader("我的收藏 · ${status.info.saved}", "新建收藏", model::newDraft)
            if (status.ready && status.info.saved == 0) {
                SpotlightCard {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Symbol(R.drawable.ic_bookmark, size = 48.dp)
                        Text("把想找的内容留在这里", fontWeight = FontWeight.SemiBold, fontSize = 20.sp)
                        Text(
                            "在其他应用里分享文字或链接，选择「Spotlight」，确认后就能搜标题和正文。也可以直接写一条笔记。",
                            fontSize = 14.sp, lineHeight = 22.sp, color = LocalSpotlightPalette.current.textSecondary,
                        )
                        Button(onClick = model::newDraft, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("写一条笔记")
                        }
                    }
                }
            } else if (results.saved.isEmpty() && status.ready && !results.localLoading) {
                EmptyState("未找到相关收藏", "试试网址、标题或笔记中的词")
            }
        }
        if (results.saved.isNotEmpty()) {
            SavedGroup(results.saved.take(4), state.query) { dialogs.saved = it }
        }
    }
    val groups = results.saved.drop(4).chunked(4)
    items(groups.size, key = { "saved_" + groups[it].first().id }) {
        SavedGroup(groups[it], state.query) { entry -> dialogs.saved = entry }
    }
    if (!all && status.info.saved > 0 && state.query.isBlank()) {
        item("clear_saved") {
            TextButton(onClick = { dialogs.clearSaved = true }, modifier = Modifier.fillMaxWidth()) {
                Text("清空全部收藏", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun SavedGroup(items: List<SavedItem>, query: String, onOpen: (SavedItem) -> Unit) {
    val palette = LocalSpotlightPalette.current
    SpotlightCard {
        items.forEachIndexed { index, item ->
            if (index != 0) DividerLine(62)
            val address = remember(item.body) { firstWebAddress(item.body) }
            SpotlightRow(onClick = { onOpen(item) }) {
                Symbol(if (address == null) R.drawable.ic_bookmark else R.drawable.ic_globe)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (item.body != item.title) {
                        val snippet = remember(item.body, query) {
                            excerpt(item.body, query.trim().split(Regex("\\s+")).take(10))
                        }
                        Text(
                            snippet.annotated(),
                            fontSize = 13.sp, lineHeight = 18.sp, color = palette.textSecondary,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val date = DateFormat.getDateInstance(DateFormat.SHORT).format(Date(item.savedAt))
                    val label = address?.let { URI(it).host + "   ·   " + date } ?: date
                    Text(label, fontSize = 12.sp, color = palette.textTertiary, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

@Composable
internal fun SavedDialogs(
    model: SpotlightViewModel,
    dialogs: ContentDialogs,
    draft: SharedDraft?,
    dismissWindow: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val library = model.library
    val context = LocalContext.current
    if (draft?.image != null) {
        SharedImageDialog(draft, model, dismissWindow)
    } else if (draft != null) {
        val title = draft.title
        val text = draft.body
        var saving by remember { mutableStateOf(false) }
        fun close() {
            if (draft.external) dismissWindow() else model.closeDraft()
        }
        DraftPanel(
            external = draft.external,
            onDismissRequest = { if (!saving) close() },
            title = if (draft.external) "收藏到 Spotlight" else "新建收藏",
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = title, onValueChange = { model.editDraft(draft.copy(title = it.take(100))) },
                        label = { Text("标题（可选）") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = text, onValueChange = { model.editDraft(draft.copy(body = it.take(LibraryDb.MAX_SAVED_LENGTH))) },
                        label = { Text("文字或链接") }, minLines = 3, maxLines = 7, modifier = Modifier.fillMaxWidth(),
                        supportingText = if (text.length >= LibraryDb.MAX_SAVED_LENGTH - 500) {
                            { Text("${text.length} / ${LibraryDb.MAX_SAVED_LENGTH}") }
                        } else null,
                    )
                    if (draft.truncated) {
                        Text("原文较长，仅保留前 ${LibraryDb.MAX_SAVED_LENGTH} 个字符。", color = MaterialTheme.colorScheme.error)
                    }
                    Text(
                        "仅保存在本机。相同内容会更新原有收藏。",
                        fontSize = 12.sp, color = LocalSpotlightPalette.current.textSecondary,
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = !saving && text.isNotBlank(), onClick = {
                    saving = true
                    scope.launch {
                        if (library.save(title, text)) {
                            Toast.makeText(context, "已保存到收藏", Toast.LENGTH_SHORT).show()
                            if (model.state.value.section == SearchSection.SAVED) model.onQueryChanged("")
                            close()
                        } else saving = false
                    }
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { close() }, enabled = !saving) { Text("取消") } },
        )
    }
    dialogs.saved?.let { item ->
        var deleting by remember(item.id) { mutableStateOf(false) }
        val close = { dialogs.saved = null }
        AlertDialog(
            onDismissRequest = close,
            title = { Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    firstWebAddress(item.body)?.let { WebLinkButton(it) }
                    SelectionContainer { Text(item.body) }
                    TextButton(onClick = { deleting = true }) { Text("删除收藏", color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { TextButton(onClick = { copyToClipboard(context, item.body) }) { Text("复制全文") } },
            dismissButton = { TextButton(onClick = close) { Text("关闭") } },
        )
        if (deleting) {
            ConfirmDialog("删除这条收藏？", "删除后无法恢复。", "删除", { deleting = false }) {
                scope.launch { if (library.removeSaved(item.id)) close() }
            }
        }
    }
    if (dialogs.clearSaved) {
        ConfirmDialog(
            "清空全部收藏？", "所有已收藏的文字和链接都将删除，无法恢复。照片索引会保留。",
            "清空", { dialogs.clearSaved = false },
        ) { scope.launch { library.clearSaved() } }
    }
}

/** 外部分享始终用当前 Activity 的同一扇窗口，避免完成识别时销毁对话框并重新争用输入焦点。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DraftPanel(
    external: Boolean,
    onDismissRequest: () -> Unit,
    title: String,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
) {
    if (!external) {
        AlertDialog(
            onDismissRequest = onDismissRequest, title = { Text(title) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { text() } },
            confirmButton = confirmButton, dismissButton = dismissButton,
        )
        return
    }
    BackHandler(onBack = onDismissRequest)
    Box(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(20.dp),
        contentAlignment = Alignment.Center,
    ) {
        SpotlightCard(Modifier.widthIn(max = 460.dp)) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Symbol(R.drawable.ic_bookmark)
                    Spacer(Modifier.width(12.dp))
                    Text(title, fontSize = 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
                }
                text()
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    dismissButton()
                    confirmButton()
                }
            }
        }
    }
}

@Composable
private fun SharedImageDialog(draft: SharedDraft, model: SpotlightViewModel, dismiss: () -> Unit) {
    val image = draft.image ?: return
    DraftPanel(
        external = true,
        onDismissRequest = dismiss,
        title = "提取图片中的文字",
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (image.uri != null) {
                    Text("点按识别后，Spotlight 会在本机读取这张图片。下一步可以编辑文字，确认保存后才能在收藏里搜到。")
                    Text(
                        "不会保存图片或加入照片索引。云盘可能下载图片，Google ML Kit 可能收集设备及性能统计。",
                        fontSize = 12.sp, lineHeight = 18.sp, color = LocalSpotlightPalette.current.textSecondary,
                    )
                }
                image.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (image.reading) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            if (image.uri != null) {
                TextButton(onClick = model::recognizeSharedImage, enabled = !image.reading) {
                    Text(if (image.reading) "正在识别…" else if (image.error != null) "重试" else "在本机识别")
                }
            }
        },
        dismissButton = {
            if (!image.reading && draft.body.isNotBlank()) {
                TextButton(onClick = { model.editDraft(draft.copy(image = null)) }) { Text("只用附带文字") }
            }
            TextButton(onClick = dismiss) { Text("取消") }
        },
    )
}

@Composable
internal fun WebLinkButton(url: String) {
    val context = LocalContext.current
    OutlinedButton(onClick = {
        if (!openWebAddress(context, url)) Toast.makeText(context, "没有应用能打开此链接", Toast.LENGTH_SHORT).show()
    }) {
        Text("打开 ${URI(url).host}", maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
