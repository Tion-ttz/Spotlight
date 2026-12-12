package com.spotlight.app.content

import com.spotlight.app.SpotlightApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class SearchSection(val label: String) {
    ALL("全部"), PHOTOS("照片"), APPS("应用内"), SAVED("收藏"),
}

internal data class ContentResults(
    val photos: List<Photo> = emptyList(),
    val saved: List<SavedItem> = emptyList(),
    val similarTo: Photo? = null,
    val more: Boolean = false,
    val shared: List<SharedDocument> = emptyList(),
    val destinations: List<SearchDestination> = emptyList(),
    val localLoading: Boolean = false,
    val sharedLoading: Boolean = false,
    val sharedUnavailable: Boolean = false,
    val failed: Boolean = false,
) {
    val hasContent get() = photos.isNotEmpty() || saved.isNotEmpty() || shared.isNotEmpty()
}

/** 私人资料和共享索引各自取消过期的工作，扫描照片时不重复查询系统的 AppSearch。 */
internal class ContentSearch(private val app: SpotlightApp, private val scope: CoroutineScope) {
    private val library = app.library
    private val _state = MutableStateFlow(ContentResults())
    val state = _state.asStateFlow()
    private var localJob: Job? = null
    private var sharedJob: Job? = null
    private var destinationJob: Job? = null
    private var showDestinations = false
    private var section = SearchSection.ALL
    private var query = ""
    private var includePrivate = true
    private var limit = PAGE_SIZE

    init {
        scope.launch {
            library.state.map { it.revision }.distinctUntilChanged().collect { updateLocal() }
        }
    }

    fun search(raw: String, tab: SearchSection, includePersonal: Boolean, showApps: Boolean) {
        query = raw.trim()
        section = tab
        includePrivate = includePersonal
        limit = PAGE_SIZE
        localJob?.cancel()
        sharedJob?.cancel()
        if (!showApps) {
            destinationJob?.cancel()
            destinationJob = null
        }
        showDestinations = showApps
        val destinations = if (showApps) state.value.destinations else emptyList()
        _state.value = ContentResults(destinations = destinations)
        updateLocal()

        if (section == SearchSection.APPS && destinations.isEmpty() && destinationJob == null) refreshDestinations()
        val needsShared = section == SearchSection.APPS || section == SearchSection.ALL && includePersonal
        if (needsShared && showApps && query.isNotEmpty() && query.any(Char::isLetterOrDigit)) {
            val request = query
            _state.update { it.copy(sharedLoading = true) }
            sharedJob = scope.launch {
                delay(140)
                val hits = sharedDocuments(app, request)
                ensureActive()
                _state.update { it.copy(shared = hits.orEmpty(), sharedLoading = false, sharedUnavailable = hits == null) }
            }
        }
    }

    fun retryShared() {
        if (section == SearchSection.APPS) search(query, section, includePrivate, showDestinations)
    }

    fun refreshDestinations() {
        destinationJob?.cancel()
        destinationJob = null
        _state.update { it.copy(destinations = emptyList()) }
        if (section != SearchSection.APPS || !showDestinations) return
        destinationJob = scope.launch {
            val apps = try {
                searchDestinations(app)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            ensureActive()
            _state.update { it.copy(destinations = apps) }
        }
    }

    fun findSimilar(photo: Photo?) {
        _state.update { it.copy(similarTo = photo, photos = emptyList(), more = false) }
        updateLocal()
    }

    fun more() {
        if (!state.value.more || state.value.localLoading) return
        limit += PAGE_SIZE
        updateLocal()
    }

    private fun updateLocal() {
        localJob?.cancel()
        val all = section == SearchSection.ALL && query.isNotBlank() && includePrivate
        val info = library.state.value.info
        val pictures = (all || section == SearchSection.PHOTOS) && info.photos > 0
        val notes = (all || section == SearchSection.SAVED) && info.saved > 0
        if (!pictures && !notes) {
            _state.update {
                it.copy(photos = emptyList(), saved = emptyList(), localLoading = false, more = false, similarTo = null)
            }
            return
        }
        val request = query
        val page = if (all) 3 else limit
        val similar = state.value.similarTo
        _state.update { it.copy(localLoading = true, failed = false) }
        localJob = scope.launch {
            try {
                val photos = if (pictures) library.photos(request, page + 1, similar) else emptyList()
                val saved = if (notes) library.saved(request, page + 1) else emptyList()
                ensureActive()
                _state.update {
                    it.copy(
                        photos = photos.take(page), saved = saved.take(page), localLoading = false,
                        more = photos.size > page || saved.size > page,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(localLoading = false, failed = true) }
            }
        }
    }

    /** 在「全部」里命中私人资料或本地检索仍在进行时，不自动把文字发给在线服务。 */
    fun canAutoSend(): Boolean {
        val current = state.value
        return section == SearchSection.ALL && library.state.value.ready &&
            !current.localLoading && !current.sharedLoading && !current.hasContent && !current.failed && !current.sharedUnavailable
    }

    companion object {
        private const val PAGE_SIZE = 36
    }
}
