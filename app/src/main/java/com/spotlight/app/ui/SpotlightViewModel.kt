package com.spotlight.app.ui

import android.app.Application
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.spotlight.app.SpotlightApp
import com.spotlight.app.content.ContentSearch
import com.spotlight.app.content.LibraryDb
import com.spotlight.app.content.PhotoAnalyzer
import com.spotlight.app.content.readImage
import com.spotlight.app.content.SearchSection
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SpotlightUiState(
    val query: String = "",
    val section: SearchSection = SearchSection.ALL,
    val draft: SharedDraft? = null,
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
    internal val library = app.library
    internal val content = ContentSearch(app, viewModelScope)
    private var includePersonal = prefs.includePersonal
    private val session = SearchSession(
        viewModelScope, AndroidSearchSources(app.dictionaries), content::canAutoSend,
    ) { results ->
        _state.update { it.copy(results = results) }
    }
    private var installed = emptyList<AppEntry>()
    private var appJob: Job? = null
    private var initialized = false
    private var imageJob: Job? = null

    fun open(query: String?, newIntent: Boolean = false, draft: SharedDraft? = null) {
        if (initialized && !newIntent) return
        initialized = true
        imageJob?.cancel()
        // 分享页面不展示应用或个人搜索结果，冷启动时也无需加载拼音库。
        if (draft?.external == true) {
            appJob?.cancel()
            appJob = null
        } else if (appJob == null) {
            watchApps()
        }
        _state.update { it.copy(section = if (draft == null) SearchSection.ALL else SearchSection.SAVED, draft = draft) }
        submit(query.orEmpty(), fromIntent = !query.isNullOrBlank())
    }

    fun select(section: SearchSection) {
        if (state.value.section == section) return
        _state.update { it.copy(section = section) }
        // 切换分类时保留输入，但不能把在私人分类里输入的查询自动发送到网络。
        submit(state.value.query, fromIntent = true)
    }

    fun editDraft(value: SharedDraft) = _state.update { it.copy(draft = value) }

    fun closeDraft() = _state.update { it.copy(draft = null) }

    /** 只在按下识别后读取一次。旋转不中断识别，新意图不能收到上一张图片的文字。 */
    fun recognizeSharedImage() {
        val draft = state.value.draft ?: return
        val image = draft.image ?: return
        val uri = image.uri ?: return
        if (image.reading) return
        editDraft(draft.copy(image = image.copy(reading = true, error = null)))
        imageJob = viewModelScope.launch {
            val text = try {
                withContext(Dispatchers.IO) {
                    val bitmap = readImage(app.contentResolver, uri, 1920).bitmap
                    try {
                        ensureActive()
                        PhotoAnalyzer().use { it.recognizeText(bitmap) }
                    } finally {
                        // 取消时原生识别器可能还在使用位图，交给引用生命周期回收。
                        if (isActive) bitmap.recycle()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            ensureActive()
            if (text.isNullOrBlank()) {
                val reason = if (text == null) "无法读取或识别图片。请从相册重新分享。" else "未识别到文字。请尝试更清晰的图片。"
                editDraft(draft.copy(image = image.copy(error = reason)))
            } else {
                val body = listOf(text, draft.body).filter(String::isNotEmpty).distinct().joinToString("\n\n")
                editDraft(draft.copy(
                    image = null, body = body.take(LibraryDb.MAX_SAVED_LENGTH),
                    truncated = draft.truncated || body.length > LibraryDb.MAX_SAVED_LENGTH,
                ))
            }
        }
    }

    fun newDraft() = _state.update { it.copy(draft = SharedDraft("", "")) }

    fun onQueryChanged(raw: String) {
        if (raw != state.value.query) submit(raw, fromIntent = false)
    }

    private fun submit(raw: String, fromIntent: Boolean) {
        val value = singleLineQuery(raw)
        _state.update { it.copy(query = value) }
        val current = state.value
        val section = if (current.draft?.external == true) SearchSection.ALL else current.section
        content.search(value, section, includePersonal, current.options.apps)
        session.search(
            if (current.section == SearchSection.ALL) value else "",
            current.options, external = fromIntent,
        )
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
                content.refreshDestinations()
                session.awaitAppIndex()
                _state.update { it.copy(appsReady = false, appLoadFailed = false) }
                try {
                    installed = app.apps.apps { names ->
                        installed = names
                        session.setApps(names, ready = false)
                        _state.update { it.copy(appsReady = true, iconRevision = revision, home = home()) }
                    }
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
        if (old.apps != next.apps && state.value.draft?.external != true) watchApps()
        // 设置切换后只刷新本地结果，不把开启联网之前输入的内容补发出去。
        if (old != next || includePersonal != prefs.includePersonal) {
            includePersonal = prefs.includePersonal
            submit(state.value.query, fromIntent = true)
        }
        library.refreshPermissions()
    }

    private fun home(): HomeApps = if (prefs.searchAppsEnabled) {
        HomeApps.from(
            installed, prefs.pinnedPackages,
            if (prefs.showRecents) prefs.recentPackages else emptyList(), prefs.showSuggestions,
        )
    } else HomeApps()

    fun retryApps() = app.apps.invalidate()

    fun sourceLabel(packageName: String) = installed.firstOrNull { it.packageName == packageName }?.label ?: packageName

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
