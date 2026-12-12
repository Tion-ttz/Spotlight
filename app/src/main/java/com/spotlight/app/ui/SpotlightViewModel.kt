package com.spotlight.app.ui

import android.app.Application
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.spotlight.app.SpotlightApp
import com.spotlight.app.core.Prefs
import com.spotlight.app.core.ThemeMode
import com.spotlight.app.search.AndroidSearchSources
import com.spotlight.app.search.AppEntry
import com.spotlight.app.search.HomeApps
import com.spotlight.app.search.SearchOptions
import com.spotlight.app.search.SearchSession
import com.spotlight.app.search.SpotlightResults
import com.spotlight.app.search.singleLineQuery
import com.spotlight.app.search.searchOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SpotlightUiState(
    val query: String = "",
    val appsReady: Boolean = false,
    val appLoadFailed: Boolean = false,
    val iconRevision: Int = 0,
    val home: HomeApps = HomeApps(),
    val options: SearchOptions = SearchOptions(),
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val results: SpotlightResults = SpotlightResults(),
)

class SpotlightViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as SpotlightApp
    private val prefs = Prefs(app)
    private val _state = MutableStateFlow(SpotlightUiState(options = prefs.searchOptions(), theme = prefs.themeMode))
    val state = _state.asStateFlow()
    private val session = SearchSession(viewModelScope, AndroidSearchSources(app.dictionaries)) { results ->
        _state.update { it.copy(results = results) }
    }
    private var installed = emptyList<AppEntry>()
    private var appJob: Job? = null
    private var initialized = false

    init {
        watchApps()
    }

    fun open(query: String?, newIntent: Boolean = false) {
        if (initialized && !newIntent) return
        initialized = true
        submit(query.orEmpty(), fromIntent = !query.isNullOrBlank())
    }

    fun onQueryChanged(raw: String) {
        if (raw != state.value.query) submit(raw, fromIntent = false)
    }

    private fun submit(raw: String, fromIntent: Boolean) {
        val value = singleLineQuery(raw)
        _state.update { it.copy(query = value) }
        session.search(value, state.value.options, external = fromIntent)
    }

    private fun watchApps() {
        appJob?.cancel()
        if (!state.value.options.apps) {
            installed = emptyList()
            session.setApps(installed)
            _state.update { it.copy(appsReady = true, appLoadFailed = false, home = HomeApps()) }
            return
        }
        session.awaitAppIndex()
        appJob = viewModelScope.launch {
            app.apps.changes.collectLatest { revision ->
                session.awaitAppIndex()
                _state.update { it.copy(appsReady = false, appLoadFailed = false) }
                try {
                    installed = app.apps.apps()
                    session.setApps(installed)
                    _state.update { it.copy(appsReady = true, iconRevision = revision, home = home()) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    _state.update { it.copy(appsReady = true, appLoadFailed = true) }
                }
            }
        }
    }

    /** 设置返回后刷新已有查询，包括词库、内容开关和主题。 */
    fun refreshDynamic() {
        val next = prefs.searchOptions()
        val old = state.value.options
        _state.update { it.copy(options = next, theme = prefs.themeMode, home = home()) }
        if (old.apps != next.apps) watchApps()
        // 设置切换后只刷新本地结果，不把开启联网之前输入的内容补发出去。
        if (old != next) session.search(state.value.query, next, external = true)
    }

    private fun home(): HomeApps = if (prefs.searchAppsEnabled) {
        HomeApps.from(
            installed, prefs.pinnedPackages,
            if (prefs.showRecents) prefs.recentPackages else emptyList(), prefs.showSuggestions,
        )
    } else HomeApps()

    fun retryApps() = app.apps.invalidate()

    fun icon(packageName: String): ImageBitmap? = app.apps.icon(packageName)

    fun togglePin(entry: AppEntry): Boolean {
        val current = state.value.home.pinned.map { it.packageName }
        prefs.pinnedPackages = when {
            entry.packageName in current -> current - entry.packageName
            current.size >= HomeApps.MAX_PINNED -> return false
            else -> current + entry.packageName
        }
        _state.update { it.copy(home = home()) }
        return true
    }

    fun clearRecents() {
        prefs.recentPackages = emptyList()
        _state.update { it.copy(home = home()) }
    }

    fun forget(entry: AppEntry) {
        prefs.recentPackages = prefs.recentPackages - entry.packageName
        _state.update { it.copy(home = home()) }
    }

    fun launch(entry: AppEntry): Boolean {
        if (!app.apps.launch(entry.packageName)) {
            retryApps()
            return false
        }
        prefs.recordLaunch(entry.packageName)
        return true
    }

    fun pause() = session.pause()
    fun defineOnline() = session.defineOnline()
    fun translateOnline() = session.translateOnline()
    fun explainWord(word: String) = session.explain(word)
    fun explainOnline() = session.explainOnline()
    fun dismissExplanation() = session.dismissExplanation()
}
