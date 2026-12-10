package dev.podcast.nativeapp

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class CastflowUiState(
    val tab: String = "主页",
    val section: String = "概览",
    val query: String = "",
    val submittedQuery: String = "",
    val searchCategory: String = "节目",
    val detail: PodcastItem? = null,
    val browseCategory: BrowseCategory? = null,
    val rows: List<PodcastItem> = emptyList(),
    val shelves: List<EditorialSection> = emptyList(),
    val categories: List<BrowseCategory> = emptyList(),
    val homeWarning: String = "",
    val loading: Boolean = false,
    val error: String? = null,
    val hasMore: Boolean = false,
    val cursors: List<String> = emptyList(),
    val signedIn: Boolean = false,
    val pageKey: String = "",
    val refreshVersion: Int = 0
)

class CastflowViewModel(application: Application) : AndroidViewModel(application) {
    private val graph = CastflowGraph.get(application)
    val api get() = graph.api
    val downloads get() = graph.downloads
    val progress get() = graph.progress
    val libraryPreferences get() = graph.libraryPreferences
    val subtitles get() = graph.subtitles

    private val _state = MutableStateFlow(
        CastflowUiState(signedIn = graph.mediaUserToken() != null)
    )
    val state: StateFlow<CastflowUiState> = _state.asStateFlow()

    private val _downloadEntries = MutableStateFlow<Map<String, Downloads.Entry>>(emptyMap())
    val downloadEntries: StateFlow<Map<String, Downloads.Entry>> = _downloadEntries.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()
    private val _playbackRequest = MutableStateFlow(0)
    val playbackRequest: StateFlow<Int> = _playbackRequest.asStateFlow()
    private val _libraryRevision = MutableStateFlow(0)
    val libraryRevision: StateFlow<Int> = _libraryRevision.asStateFlow()

    private var loadJob: Job? = null
    private var paginationJob: Job? = null
    private var loadGeneration = 0
    private var handledRefresh = -1
    private var foreground = true
    private val playbackRequestCounter = AtomicInteger(0)

    fun setForeground(value: Boolean) {
        foreground = value
        if (!value) {
            loadJob?.cancelIfDownloads()
        } else {
            requestLoad()
        }
    }

    private fun Job.cancelIfDownloads() {
        if (_state.value.tab == "资料库" && _state.value.section == "下载") cancel()
    }

    internal fun applyShortcut(destination: ShortcutDestination) {
        _state.update {
            it.copy(
                tab = destination.tab,
                section = destination.section,
                detail = null,
                browseCategory = null,
                query = "",
                submittedQuery = "",
                error = null
            )
        }
        requestLoad()
    }

    fun selectTab(tab: String) {
        _state.update {
            it.copy(
                tab = tab,
                section = "概览",
                detail = null,
                browseCategory = null,
                rows = emptyList(),
                shelves = emptyList()
            )
        }
        requestLoad()
    }

    fun selectSection(section: String) {
        _state.update { it.copy(section = section, detail = null, browseCategory = null) }
        requestLoad()
    }

    fun updateQuery(query: String) {
        loadJob?.cancel()
        loadGeneration++
        val showLanding = query.isBlank()
        _state.update { searchInputChanged(it, query) }
        if (showLanding) requestLoad()
    }

    fun submitSearch() {
        val submitted = _state.value.query.trim()
        if (submitted.isBlank() &&
            _state.value.submittedQuery.isBlank() &&
            _state.value.categories.isNotEmpty()
        ) {
            return
        }
        _state.update { searchSubmitted(it, submitted) }
        requestLoad()
    }

    fun selectSearchCategory(category: String) {
        if (category !in setOf("节目", "单集")) return
        if (_state.value.searchCategory == category) return
        _state.update {
            it.copy(
                searchCategory = category,
                rows = emptyList(),
                shelves = emptyList(),
                cursors = emptyList(),
                hasMore = false,
                error = null
            )
        }
        requestLoad()
    }

    fun openDetail(item: PodcastItem) {
        _state.update { it.copy(detail = item, browseCategory = null) }
        requestLoad()
    }

    fun closeDetail() {
        _state.update { it.copy(detail = null) }
        requestLoad()
    }

    fun openCategory(category: BrowseCategory) {
        _state.update { it.copy(browseCategory = category, detail = null) }
        requestLoad()
    }

    fun closeCategory() {
        _state.update { it.copy(browseCategory = null) }
        requestLoad()
    }

    fun openChart(section: String) {
        _state.update { it.copy(tab = "排行榜", section = section, detail = null, browseCategory = null) }
        requestLoad()
    }

    fun back() {
        val current = _state.value
        when {
            current.detail != null -> _state.update { it.copy(detail = null) }
            current.browseCategory != null -> _state.update { it.copy(browseCategory = null) }
            current.tab == "排行榜" -> _state.update { it.copy(tab = "新发现", section = "概览") }
            current.tab == "资料库" && current.section != "概览" -> {
                _state.update { it.copy(section = "概览") }
            }
            else -> return
        }
        requestLoad()
    }

    fun setSignedIn(value: Boolean) {
        _state.update { it.copy(signedIn = value) }
        requestLoad()
    }

    fun refresh() {
        _state.update { it.copy(refreshVersion = it.refreshVersion + 1) }
        requestLoad()
    }

    fun signOut(clearCookies: (() -> Unit)? = null) {
        clearCookies?.invoke()
        graph.clearAccountState()
        api.storefront = "cn"
        _downloadEntries.value = emptyMap()
        _state.value = CastflowUiState()
        requestLoad()
    }

    fun newPlaybackRequest(): Int = playbackRequestCounter.incrementAndGet().also { _playbackRequest.value = it }
    fun mediaUserToken(): String? = graph.mediaUserToken()

    fun loadMore() {
        val current = _state.value
        if (!current.hasMore || current.cursors.isEmpty() || paginationJob?.isActive == true) return
        val generation = loadGeneration
        paginationJob = viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            runCatching { api.more(current.cursors) }
                .onSuccess { page ->
                    if (generation != loadGeneration) return@onSuccess
                    _state.update {
                        it.copy(
                            rows = (it.rows + page.items).distinctBy { item -> item.type + item.id },
                            cursors = page.cursors,
                            hasMore = page.cursors.isNotEmpty(),
                            loading = false
                        )
                    }
                    writeCache(_state.value)
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    _state.update { it.copy(loading = false) }
                    _messages.emit(error.message ?: "加载下一页失败")
                }
        }
    }

    fun togglePin(item: PodcastItem) {
        viewModelScope.launch(Dispatchers.IO) {
            graph.libraryPreferences.togglePin(item)
            _libraryRevision.value += 1
        }
    }

    fun download(item: PodcastItem) {
        viewModelScope.launch {
            runCatching {
                if (_state.value.tab == "资料库" && _state.value.section == "下载") {
                    graph.downloads.remove(item.id)
                    _downloadEntries.update { it - item.id }
                    _state.update { it.copy(rows = it.rows.filterNot { row -> row.id == item.id }) }
                } else {
                    val episode = withContext(Dispatchers.IO) {
                        if (item.audio.isBlank()) api.episode(item.id) else item
                    }
                    val queued = withContext(Dispatchers.IO) { graph.downloads.enqueue(episode) }
                    _messages.emit(if (queued) "已开始下载" else "已有下载记录")
                }
            }.onFailure { _messages.emit(it.message ?: "下载失败") }
        }
    }

    fun retryDownload(item: PodcastItem) {
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { graph.downloads.retry(item) } }
                .onSuccess {
                    refreshDownloadsOnce()
                    refresh()
                }
                .onFailure { _messages.emit("无法重试，请删除后重新下载") }
        }
    }

    private fun requestLoad() {
        loadJob?.cancel()
        val generation = ++loadGeneration
        loadJob = viewModelScope.launch {
            if (generation == loadGeneration) loadPage(generation)
        }
    }

    private suspend fun loadPage(generation: Int) {
        val snapshot = _state.value
        val pageRoot = pageRootKey(
            language = contentLanguage(),
            tab = snapshot.tab,
            section = snapshot.section,
            detailId = snapshot.detail?.id,
            browseCategoryId = snapshot.browseCategory?.id,
            searchCategory = snapshot.searchCategory,
            submittedQuery = snapshot.submittedQuery
        )
        val pageKey = pageKey(pageRoot, snapshot.tab, snapshot.query, snapshot.submittedQuery)
        val force = handledRefresh != snapshot.refreshVersion
        val account = graph.mediaUserToken()
        if (PageMemory.validate(account)) {
            _state.update {
                it.copy(rows = emptyList(), shelves = emptyList(), categories = emptyList(), homeWarning = "")
            }
        }

        if (snapshot.tab == "资料库" && snapshot.section == "下载" && snapshot.detail == null && snapshot.browseCategory == null) {
            handledRefresh = snapshot.refreshVersion
            _state.update { it.copy(pageKey = pageKey, loading = true, error = null, hasMore = false, cursors = emptyList()) }
            val entries = withContext(Dispatchers.IO) { graph.downloads.entries() }
            if (generation != loadGeneration) return
            _downloadEntries.value = entries.associateBy { it.item.id }
            _state.update { it.copy(rows = entries.map { entry -> entry.item }, loading = false, pageKey = pageKey) }
            while (foreground && generation == loadGeneration && _state.value.tab == "资料库" && _state.value.section == "下载") {
                if (_downloadEntries.value.values.none { it.active }) break
                delay(3000)
                val latest = withContext(Dispatchers.IO) { graph.downloads.entries() }
                if (generation != loadGeneration) break
                _downloadEntries.value = latest.associateBy { it.item.id }
            }
            return
        }

        val cached = PageMemory.pages[pageKey]
            ?: withContext(Dispatchers.IO) { graph.pageCache.read(account, pageKey) }?.also { PageMemory.pages[pageKey] = it }
        if (generation != loadGeneration) return
        _state.update {
            it.copy(
                pageKey = pageKey,
                rows = cached?.rows.orEmpty(),
                shelves = cached?.shelves.orEmpty(),
                categories = cached?.categories.orEmpty(),
                homeWarning = cached?.warning.orEmpty(),
                loading = cached == null,
                error = null,
                hasMore = cached?.cursors?.isNotEmpty() == true,
                cursors = cached?.cursors.orEmpty()
            )
        }
        if (cached != null && !force && android.os.SystemClock.elapsedRealtime() - cached.time < 60_000L) {
            handledRefresh = snapshot.refreshVersion
            return
        }

        handledRefresh = snapshot.refreshVersion
        try {
            if (snapshot.signedIn) api.accountRegion()
            var shelves = cached?.shelves.orEmpty()
            var categories = cached?.categories.orEmpty()
            var rows = emptyList<PodcastItem>()
            var cursors = emptyList<String>()
            var warning = ""
            when {
                snapshot.detail != null -> api.episodes(snapshot.detail.id).also {
                    rows = it.items
                    cursors = it.cursors
                }
                snapshot.browseCategory != null -> api.category(snapshot.browseCategory).also {
                    rows = it.items
                    cursors = it.cursors
                }
                snapshot.tab == "主页" -> {
                    val editorial = api.home(snapshot.signedIn)
                    shelves = editorial
                    warning = api.homeFailures.joinToString("、")
                }
                snapshot.tab == "搜索" && snapshot.submittedQuery.isBlank() -> categories = api.categories()
                snapshot.tab == "搜索" -> api.search(snapshot.submittedQuery, snapshot.searchCategory).also {
                    rows = it.items
                    cursors = it.cursors
                }
                snapshot.tab == "资料库" && snapshot.signedIn -> {
                    val path = when (snapshot.section) {
                        "已保存" -> "library/podcast-episodes"
                        "最新单集" -> "library/latest-episodes"
                        "最近播放" -> "recent/played/podcast-episodes"
                        else -> "library/podcasts"
                    }
                    api.library(path).also {
                        rows = it.items
                        cursors = it.cursors
                    }
                }
                snapshot.tab == "排行榜" -> api.charts(
                    episodes = snapshot.section == "单集",
                    subscribers = snapshot.section == "订阅节目"
                ).also {
                    rows = it.items
                    cursors = it.cursors
                }
                snapshot.tab == "新发现" -> shelves = api.discovery()
                else -> api.charts().also {
                    rows = it.items
                    cursors = it.cursors
                }
            }
            if (snapshot.detail != null || snapshot.browseCategory != null || (snapshot.tab != "新发现" && snapshot.tab != "主页")) {
                shelves = emptyList()
            }
            if (cached != null) {
                if (snapshot.tab != "排行榜") rows = updatedFirst(rows, cached.rows) { item -> item.type + ":" + item.id to item }
                if (snapshot.tab != "新发现") shelves = updatedFirst(shelves, cached.shelves) { section -> section.title to section.items }
                categories = updatedFirst(categories, cached.categories) { category -> category.id to category }
            }
            if (generation != loadGeneration) return
            val updated = _state.value.copy(
                rows = rows,
                shelves = shelves,
                categories = categories,
                homeWarning = warning,
                cursors = cursors,
                hasMore = cursors.isNotEmpty(),
                loading = false,
                error = null
            )
            _state.value = updated
            writeCache(updated)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            if (generation != loadGeneration) return
            _state.update { it.copy(loading = false, error = error.message ?: "加载失败，请重试") }
        }
    }

    private suspend fun refreshDownloadsOnce() {
        _downloadEntries.value = withContext(Dispatchers.IO) { graph.downloads.entries() }.associateBy { it.item.id }
    }

    private suspend fun writeCache(state: CastflowUiState) {
        val snapshot = CachedPage(
            state.rows,
            state.shelves,
            state.categories,
            state.homeWarning,
            state.cursors
        )
        PageMemory.pages[state.pageKey] = snapshot
        withContext(Dispatchers.IO) {
            graph.pageCache.write(graph.mediaUserToken(), state.pageKey, snapshot)
        }
    }
}

internal fun searchInputChanged(state: CastflowUiState, query: String): CastflowUiState =
    state.copy(
        query = query,
        submittedQuery = "",
        browseCategory = null,
        rows = emptyList(),
        shelves = emptyList(),
        cursors = emptyList(),
        hasMore = false,
        error = null
    )

internal fun searchSubmitted(state: CastflowUiState, submitted: String): CastflowUiState =
    state.copy(
        query = submitted,
        submittedQuery = submitted,
        rows = emptyList(),
        shelves = emptyList(),
        cursors = emptyList(),
        hasMore = false,
        error = null
    )

internal fun pageRootKey(
    language: String,
    tab: String,
    section: String,
    detailId: String?,
    browseCategoryId: String?,
    searchCategory: String,
    submittedQuery: String
): String {
    val base = "$language/$tab/$section/$detailId/$browseCategoryId"
    return if (tab == "搜索" &&
        submittedQuery.isNotBlank() &&
        detailId == null &&
        browseCategoryId == null
    ) {
        "$base/$searchCategory"
    } else {
        base
    }
}

internal fun pageKey(
    pageRoot: String,
    tab: String,
    query: String,
    submittedQuery: String
): String = "$pageRoot/${if (tab == "搜索") submittedQuery else query}"
