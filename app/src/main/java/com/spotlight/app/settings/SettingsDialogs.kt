package com.spotlight.app.settings

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon as AndroidIcon
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spotlight.app.R
import com.spotlight.app.search.DictionaryPack
import com.spotlight.app.trigger.HookDiagnostics
import com.spotlight.app.trigger.SpotlightTileService
import java.text.DateFormat
import java.util.Date

@Composable
internal fun PackDialog(model: SettingsViewModel, dismiss: () -> Unit, pick: () -> Unit) {
    var deleting by remember { mutableStateOf<DictionaryPack?>(null) }
    val selected = model.state.search.pack
    val items = listOf(DictionaryPack("", "内置词库", 0)) + model.packList
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("离线词库") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "UTF-8 JSON，最多 8 MB、50,000 条。entries 数组中每项依次为单词、音标、词性、释义和可选的例句。",
                    lineHeight = 20.sp,
                )
                Spacer(Modifier.height(14.dp))
                if (model.importing) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    Column(Modifier.selectableGroup()) {
                        items.forEach { pack ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Row(
                                    Modifier.weight(1f).heightIn(min = 58.dp)
                                        .selectable(pack.path == selected, role = Role.RadioButton) {
                                            model.choosePack(pack.path)
                                            dismiss()
                                        },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(pack.path == selected, onClick = null)
                                    Spacer(Modifier.width(10.dp))
                                    SettingText(
                                        pack.label,
                                        if (pack.path.isBlank()) "离线可用" else "${(pack.bytes + 1023) / 1024} KB",
                                        Modifier.padding(vertical = 6.dp),
                                    )
                                }
                                if (pack.path.isNotBlank()) {
                                    IconButton(onClick = { deleting = pack }) {
                                        Icon(Icons.Default.Delete, "删除${pack.label}")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = pick, enabled = !model.importing) { Text("导入 JSON 文件") }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("关闭") } },
    )
    deleting?.let { pack ->
        val extra = if (pack.path == selected) "当前会切回内置词库。" else ""
        ConfirmDialog(
            "删除「${pack.label}」？", "只删除 Spotlight 中的副本，原文件会保留。$extra", "删除",
            dismiss = { deleting = null },
        ) { model.removePack(pack.path) }
    }
}

@Composable
internal fun GestureHelp(dismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("桌面下滑") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                SettingText("1   启用模块", "需要 Root 和 LSPosed。在 LSPosed 中启用 Spotlight。")
                SettingText("2   仅勾选桌面", "在作用域勾选当前启动器，重启桌面或手机。可在「手势自检」中查看包名。")
                SettingText("3   下滑搜索", "在桌面主屏幕，从状态栏下方向下快速滑动。顶边、文件夹、长按拖动和锁屏不会接管。")
                Text("部分系统的桌面下拉搜索不支持第三方应用。没有 LSPosed 时可用快捷磁贴、助理键或悬浮把手。")
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text("知道了") } },
    )
}

@Composable
internal fun DiagnosticsDialog(diagnostics: HookDiagnostics, dismiss: () -> Unit) {
    val context = LocalContext.current
    val snapshot by diagnostics.snapshot.collectAsStateWithLifecycle()
    val home = remember {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        runCatching {
            context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        }.getOrNull()
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("手势自检") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                SettingText("当前桌面", home ?: "未识别")
                Text(
                    if (snapshot.running) "自检中。回到桌面下滑，再打开这里查看结果。两分钟后自动停止。"
                    else "开始后会在两分钟内接收桌面手势事件。记录只保留在内存中，重新开始会清空上次结果。",
                )
                Diagnostic("桌面手势", snapshot.launcher)
                Diagnostic("最近一次呼出", snapshot.lastTrigger)
                Diagnostic("长按保护", snapshot.lastLongPress)
                Diagnostic("被过滤的窗口", snapshot.lastIgnored)
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    Text("当前系统无法核验事件来源，仅显示时间，结果仅供参考。")
                }
                Text("长按保护会忽略停顿超过 400 毫秒的手势。收不到记录时请检查模块作用域并重启桌面。")
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (snapshot.running) diagnostics.stop()
                else if (!diagnostics.start()) toast(context, "系统未允许开始自检")
            }) { Text(if (snapshot.running) "停止自检" else "开始自检") }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("关闭") } },
    )
}

@Composable
private fun Diagnostic(title: String, event: HookDiagnostics.Event?) {
    val detail = if (event == null) "暂无记录" else {
        val time = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(Date(event.time))
        if (event.detail.isBlank()) time else time + "\n" + event.detail
    }
    SettingText(title, detail)
}

internal fun addTile(context: Context) {
    val help = "下拉通知栏，编辑快捷设置，将 Spotlight 拖到常用区域"
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        toast(context, help)
        return
    }
    val manager = context.getSystemService(StatusBarManager::class.java)
    if (manager == null) {
        toast(context, help)
        return
    }
    runCatching {
        manager.requestAddTileService(
            ComponentName(context, SpotlightTileService::class.java),
            context.getString(R.string.app_name),
            AndroidIcon.createWithResource(context, R.drawable.ic_tile),
            context.mainExecutor,
        ) { result ->
            when (result) {
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> toast(context, "已添加快捷磁贴")
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> toast(context, "已添加 Spotlight")
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> Unit
                else -> toast(context, help)
            }
        }
    }.onFailure { toast(context, help) }
}
