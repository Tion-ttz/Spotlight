package com.spotlight.app.settings

import android.app.Application
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.spotlight.app.SpotlightApp
import com.spotlight.app.core.Prefs
import com.spotlight.app.core.SearchIntegration
import com.spotlight.app.core.ThemeMode
import com.spotlight.app.search.DictionaryPack
import com.spotlight.app.search.PackException
import com.spotlight.app.search.SearchOptions
import com.spotlight.app.search.searchOptions
import com.spotlight.app.trigger.FloatingButtonService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal data class SettingsState(
    val theme: ThemeMode,
    val search: SearchOptions,
    val suggestions: Boolean,
    val includePersonal: Boolean,
    val recent: Boolean,
    val recentCount: Int,
    val floating: Boolean,
    val haptic: Boolean,
    val alias: Boolean,
)

/** 词库操作在 ViewModel 中执行，旋转屏幕不重复导入。 */
class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as SpotlightApp
    private val packs = app.dictionaries
    internal val diagnostics get() = app.diagnostics
    private val prefs = Prefs(app)
    private val handleIntent = Intent(app, FloatingButtonService::class.java)
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> state = readSettings() }

    internal var state by mutableStateOf(readSettings())
        private set
    var importing by mutableStateOf(false)
        private set
    var packList by mutableStateOf(emptyList<DictionaryPack>())
        private set
    var wordCount by mutableStateOf<Int?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    init {
        prefs.observe(listener)
        packOperation { }
    }

    private fun readSettings() = SettingsState(
        prefs.themeMode, prefs.searchOptions(), prefs.showSuggestions, prefs.includePersonal, prefs.showRecents,
        prefs.recentPackages.size, prefs.floatingHandleEnabled, prefs.hapticFeedback, prefs.searchAliasEnabled,
    )

    fun change(action: Prefs.() -> Unit) {
        prefs.action()
        state = readSettings()
    }

    fun onResume() {
        if (prefs.floatingHandleEnabled && !Settings.canDrawOverlays(app)) {
            setHandle(false)
        }
        state = readSettings()
    }

    fun setHandle(enabled: Boolean) {
        if (enabled && !Settings.canDrawOverlays(app)) {
            message = "没有获得悬浮窗权限，未开启把手"
            return
        }
        try {
            prefs.floatingHandleEnabled = enabled
            if (enabled) app.startForegroundService(handleIntent) else app.stopService(handleIntent)
        } catch (_: RuntimeException) {
            prefs.floatingHandleEnabled = false
            message = "系统未允许启动悬浮把手"
        }
    }

    fun setAlias(enabled: Boolean) {
        if (SearchIntegration.apply(app, enabled)) {
            prefs.searchAliasEnabled = enabled
        } else {
            message = "系统未允许更改搜索入口"
        }
    }

    fun importPack(uri: Uri) = packOperation {
        val loaded = packs.import(uri)
        prefs.dictionaryPackPath = loaded.path
        message = "已导入并启用 ${loaded.index.size} 条词条"
    }

    fun choosePack(path: String) = packOperation {
        val loaded = packs.load(path)
        if (loaded.path != path) throw PackException("词库已损坏或文件不存在，未切换")
        prefs.dictionaryPackPath = path
    }

    fun removePack(path: String) = packOperation {
        if (!packs.remove(path)) throw PackException("无法删除该词库")
        if (prefs.dictionaryPackPath == path) prefs.dictionaryPackPath = ""
        message = "词库已删除"
    }

    private fun packOperation(operation: suspend () -> Unit) {
        if (importing) return
        importing = true
        viewModelScope.launch {
            try {
                operation()
                val loaded = packs.load(prefs.dictionaryPackPath)
                if (loaded.path != prefs.dictionaryPackPath) {
                    prefs.dictionaryPackPath = ""
                    message = "所选词库不可用，已切换到内置词库"
                }
                wordCount = loaded.index.size
                packList = packs.list()
            } catch (e: CancellationException) {
                throw e
            } catch (e: PackException) {
                message = e.message
            } catch (_: Exception) {
                message = "读取词库失败，请检查文件和可用空间"
            } finally {
                importing = false
            }
        }
    }

    fun consumeMessage() {
        message = null
    }

    fun reset() {
        if (importing) return
        prefs.reset()
        setHandle(false)
        setAlias(true)
        diagnostics.clear()
        state = readSettings()
        packOperation { }
    }

    override fun onCleared() {
        prefs.stopObserving(listener)
        super.onCleared()
    }
}
