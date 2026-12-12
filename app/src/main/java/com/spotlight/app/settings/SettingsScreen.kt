package com.spotlight.app.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spotlight.app.BuildConfig
import com.spotlight.app.core.DictionaryMode
import com.spotlight.app.core.SearchEngine
import com.spotlight.app.core.TranslationMode
import com.spotlight.app.ui.theme.LocalSpotlightPalette
import java.io.File

private enum class Dialog {
    ENGINE, DICTIONARY, TRANSLATION, PACKS, AUTO_ONLINE, CLEAR, RESET, GESTURES, DIAGNOSIS,
}

@Composable
internal fun SettingsScreen(model: SettingsViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalSpotlightPalette.current
    val state = model.state
    val search = state.search
    var dialog by rememberSaveable { mutableStateOf<Dialog?>(null) }
    val dismiss = { dialog = null }
    val pickPack = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            dismiss()
            model.importPack(uri)
        }
    }
    val grantOverlay = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        model.setHandle(true)
    }
    val message = model.message
    LaunchedEffect(message) {
        if (message != null) {
            toast(context, message)
            model.consumeMessage()
        }
    }
    val count = model.wordCount?.let { "$it 条" } ?: "读取中…"
    val packLabel = if (search.pack.isBlank()) "内置词库" else File(search.pack).nameWithoutExtension

    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .displayCutoutPadding().statusBarsPadding().navigationBarsPadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 680.dp).fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = palette.textPrimary)
                }
                Text("设置", color = palette.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                Text(
                    "Spotlight  ${BuildConfig.VERSION_NAME}", fontSize = 13.sp, color = palette.textTertiary,
                    modifier = Modifier.padding(end = 14.dp),
                )
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            ) {
                item("appearance") {
                    SettingsGroup("外观与搜索") {
                        ThemeSelector(state.theme) { model.change { themeMode = it } }
                        Line()
                        ValueRow("默认搜索引擎", search.engine.label) { dialog = Dialog.ENGINE }
                    }
                }
                item("sources") {
                    SettingsGroup("搜索内容") {
                        SwitchRow("应用", search.apps, "名称、拼音、首字母或包名") { model.change { searchAppsEnabled = it } }
                        Line()
                        SwitchRow("在「全部」中显示个人内容", state.includePersonal, "显示照片、收藏和应用共享的内容，关闭后可进入各自的分类搜索") {
                            model.change { includePersonal = it }
                        }
                        Line()
                        SwitchRow("词典", search.dictionary, "$packLabel · $count") { model.change { dictionaryEnabled = it } }
                        Line()
                        SwitchRow("翻译", search.translation, "中英互译，点按英文单词查看释义") {
                            model.change { translationEnabled = it }
                        }
                        Line()
                        SwitchRow("计算器", search.calculator) { model.change { calculatorEnabled = it } }
                        Line()
                        SwitchRow("网页搜索", search.web, "点按后在浏览器打开") { model.change { webSearchEnabled = it } }
                    }
                }
                item("privacy") {
                    SettingsGroup("词库与联网") {
                        SwitchRow(
                            "自动联网查询", search.automaticOnline,
                            if (search.automaticOnline) "输入文字后，已允许联网的服务可自动接收查询内容"
                            else "默认在本机搜索，点按在线服务才发送查询",
                        ) { enabled ->
                            if (enabled) dialog = Dialog.AUTO_ONLINE else model.change { automaticOnline = false }
                        }
                        Line()
                        ValueRow(
                            "离线词库", if (model.importing) "处理中…" else packLabel,
                            "导入、切换或删除 JSON 词库",
                        ) { dialog = Dialog.PACKS }
                        Line()
                        ValueRow("词典来源", search.dictionaryMode.label) { dialog = Dialog.DICTIONARY }
                        Line()
                        ValueRow("翻译来源", search.translationMode.label) { dialog = Dialog.TRANSLATION }
                    }
                }
                item("home") {
                    SettingsGroup("首页与记录") {
                        SwitchRow("建议应用", state.suggestions, "长按应用可固定到首页") {
                            model.change { showSuggestions = it }
                        }
                        Line()
                        SwitchRow("最近使用", state.recent, "关闭后隐藏列表并停止记录") {
                            model.change { showRecents = it }
                        }
                        Line()
                        ValueRow(
                            "清除最近使用记录", "${state.recentCount} 条",
                            onClick = if (state.recentCount > 0) ({ dialog = Dialog.CLEAR }) else null,
                        )
                    }
                }
                item("shortcuts") {
                    SettingsGroup("呼出方式") {
                        ValueRow("桌面下滑", "LSPosed", "仅在桌面主屏幕生效") { dialog = Dialog.GESTURES }
                        Line()
                        ValueRow("手势自检", subtitle = "查看当前桌面，临时记录手势事件") { dialog = Dialog.DIAGNOSIS }
                        Line()
                        SwitchRow("悬浮把手", state.floating, "点按或下滑屏幕顶部的小把手") { enabled ->
                            if (enabled && !Settings.canDrawOverlays(context)) {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"),
                                )
                                if (runCatching { grantOverlay.launch(intent) }.isFailure) {
                                    toast(context, "请在系统设置中允许显示悬浮窗")
                                }
                            } else model.setHandle(enabled)
                        }
                        if (state.floating) {
                            Line()
                            SwitchRow("把手触感反馈", state.haptic) { model.change { hapticFeedback = it } }
                        }
                        Line()
                        ValueRow("快捷磁贴", subtitle = "添加到系统快捷设置") { addTile(context) }
                        Line()
                        ValueRow("助理键", subtitle = "在系统设置中选择 Spotlight") {
                            openSettings(context, Settings.ACTION_VOICE_INPUT_SETTINGS, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
                        }
                        Line()
                        SwitchRow("接收系统搜索", state.alias, "实验性入口，部分桌面不支持") { model.setAlias(it) }
                        if (state.alias) {
                            Line()
                            ValueRow("打开桌面设置") {
                                openSettings(context, "com.miui.home.settings", "miui.intent.action.LAUNCHER_SETTINGS", Settings.ACTION_HOME_SETTINGS)
                            }
                        }
                    }
                }
                item("about") {
                    SettingsGroup("关于") {
                        ValueRow("应用版本", BuildConfig.VERSION_NAME)
                        Line()
                        ValueRow("当前词条", count)
                        Line()
                        ValueRow("恢复默认设置", onClick = if (model.importing) null else ({ dialog = Dialog.RESET }))
                    }
                    Text(
                        "在线查词由有道、Dictionary API 提供，翻译由 MyMemory 提供。译文仅在内存中缓存。" +
                            "选中的文本和系统传入的搜索词默认只在本机处理。",
                        color = palette.textTertiary, fontSize = 12.sp, lineHeight = 19.sp,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }

    when (dialog) {
        Dialog.ENGINE -> OptionsDialog(
            "默认搜索引擎", SearchEngine.entries.map { it.label to "" }, search.engine.ordinal, dismiss,
        ) { model.change { searchEngine = SearchEngine.entries[it] } }
        Dialog.DICTIONARY -> OptionsDialog(
            "词典来源", DictionaryMode.entries.map { it.label to it.description }, search.dictionaryMode.ordinal, dismiss,
        ) { model.change { dictionaryMode = DictionaryMode.entries[it] } }
        Dialog.TRANSLATION -> OptionsDialog(
            "翻译来源", TranslationMode.entries.map { it.label to it.description }, search.translationMode.ordinal, dismiss,
        ) { model.change { translationMode = TranslationMode.entries[it] } }
        Dialog.AUTO_ONLINE -> ConfirmDialog(
            "开启自动联网查询？",
            "输入停顿后，部分文字会自动发送给有道、Dictionary API 或 MyMemory。" +
                "请避免输入敏感信息。已设为「仅离线」的服务仍不会联网。",
            "开启", dismiss,
        ) { model.change { automaticOnline = true } }
        Dialog.CLEAR -> ConfirmDialog(
            "清除最近使用记录？", "固定应用会保留。", "清除", dismiss,
        ) { model.change { recentPackages = emptyList() } }
        Dialog.RESET -> ConfirmDialog(
            "恢复默认设置？", "会清空固定应用、最近使用和手势自检记录，关闭悬浮把手并切回内置词库。词库文件、照片索引和收藏会保留，个人内容会重新显示在「全部」中。",
            "恢复默认", dismiss,
        ) { model.reset() }
        Dialog.PACKS -> PackDialog(model, dismiss) {
            if (runCatching { pickPack.launch(arrayOf("application/json", "application/octet-stream", "text/plain", "*/*")) }.isFailure) {
                toast(context, "此设备没有可用的文件选择器")
            }
        }
        Dialog.GESTURES -> GestureHelp(dismiss)
        Dialog.DIAGNOSIS -> DiagnosticsDialog(model.diagnostics, dismiss)
        null -> Unit
    }
}

internal fun toast(context: Context, message: String) {
    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
}

private fun openSettings(context: Context, vararg actions: String) {
    for (action in actions) {
        if (runCatching { context.startActivity(Intent(action)) }.isSuccess) return
    }
    toast(context, "当前系统不支持直接打开，请前往系统设置")
}
