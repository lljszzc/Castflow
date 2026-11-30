package dev.podcast.nativeapp
import androidx.core.net.toUri

import androidx.core.content.edit

import android.content.ComponentName
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.Player
import android.os.Bundle
import android.webkit.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.lazy.rememberLazyListState
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.abs
import kotlin.math.sign
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var playerRequest by mutableIntStateOf(0)
    private var shortcutRequest by mutableIntStateOf(0)
    private var shortcutDestination by mutableStateOf<ShortcutDestination?>(null)
    private fun acceptIntent(intent: android.content.Intent) {
        if(intent.action == "dev.podcast.OPEN_PLAYER") playerRequest++
        ShortcutDestination.fromAction(intent.action)?.let {
            shortcutDestination = it
            shortcutRequest++
        }
    }
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        acceptIntent(intent)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        acceptIntent(intent)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT), navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT))
        AppUpdater.get(applicationContext).initializeOnColdStart()
        setContent {
            val context = LocalContext.current
            val themePreferences = remember { ThemePreferences(context.applicationContext) }
            var themeSelection by remember { mutableStateOf(themePreferences.read()) }
            var renderedThemeSelection by remember { mutableStateOf(themeSelection) }
            val systemIsDark = androidx.compose.foundation.isSystemInDarkTheme()
            val scope = rememberCoroutineScope()
            val wipeProgress = remember { Animatable(1f) }
            val wipeFade = remember { Animatable(1f) }
            var wipeColor by remember { mutableStateOf<Color?>(null) }
            var wipeAccent by remember { mutableStateOf<Color?>(null) }
            var wipeIsDark by remember { mutableStateOf<Boolean?>(null) }
            var wipeJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
            CastflowTheme(renderedThemeSelection) {
                Box(Modifier.fillMaxSize()) {
                    CompositionLocalProvider(LocalGlassState provides remember { HazeState() }) {
                        PodcastApp(
                            playerRequest,
                            shortcutDestination,
                            shortcutRequest,
                            themeSelection,
                            onThemeSelection = { next ->
                                if (next != themeSelection && wipeColor == null) {
                                    val nextColors = themeColorsFor(next, systemIsDark)
                                    wipeJob?.cancel()
                                    wipeJob = scope.launch {
                                        wipeProgress.snapTo(0f)
                                        wipeFade.snapTo(1f)
                                        wipeColor = nextColors.background
                                        wipeAccent = nextColors.accent
                                        wipeIsDark = nextColors.isDark
                                        themeSelection = next
                                        themePreferences.write(next)
                                        wipeProgress.animateTo(1f, MotionTokens.themeWipe())
                                        renderedThemeSelection = next
                                        delay(32)
                                        wipeFade.animateTo(0f, MotionTokens.themeWipeFade())
                                        wipeColor = null
                                        wipeAccent = null
                                        wipeIsDark = null
                                    }
                                }
                            },
                            systemBarDarkOverride = wipeIsDark
                        )
                    }
                    wipeColor?.let { incoming ->
                        ThemeWipeOverlay(
                            incomingColor = incoming,
                            accentColor = wipeAccent ?: incoming,
                            progress = wipeProgress.value,
                            opacity = wipeFade.value
                        )
                    }
                }
            }
        }
    }
}
data class CachedPage(val rows: List<PodcastItem>, val shelves: List<EditorialSection>, val categories: List<BrowseCategory>, val warning: String, val cursors: List<String>, val time: Long = android.os.SystemClock.elapsedRealtime())
private object PageMemory {
    private var accountDigest: ByteArray? = null
    val positions = mutableMapOf<String,Pair<Int,Int>>()
    val pages = object : LinkedHashMap<String,CachedPage>(24,.75f,true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String,CachedPage>?) = size > 24
    }
    fun validate(token: String?): Boolean {
        val digest = token?.let { java.security.MessageDigest.getInstance("SHA-256").digest(it.toByteArray()) }
        if (accountDigest.contentEquals(digest)) return false
        pages.clear()
        positions.clear()
        accountDigest = digest
        return true
    }
}
private fun sessionToken(): String? = CookieManager.getInstance().getCookie("https://podcasts.apple.com")?.split(';')?.map { it.trim() }?.firstOrNull { it.startsWith("media-user-token=") }?.substringAfter('=')

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun PodcastApp(
    playerRequest: Int = 0,
    shortcutDestination: ShortcutDestination? = null,
    shortcutRequest: Int = 0,
    themeSelection: ThemeSelection = ThemeSelection(),
    onThemeSelection: (ThemeSelection) -> Unit = {},
    systemBarDarkOverride: Boolean? = null
) {
    val context = LocalContext.current
    val colors = CastflowTokens.colors
    val scope = rememberCoroutineScope()
    val api = remember { Api(::sessionToken) }
    val appUpdater = remember { AppUpdater.get(context.applicationContext) }
    var compact by remember { mutableStateOf(false) }
    val gestureThreshold = with(LocalDensity.current) { 18.dp.toPx() }
    val downloads = remember { Downloads(context.applicationContext) }
    val progress = remember { ProgressStore(context.applicationContext) }
    var signedIn by remember { mutableStateOf(sessionToken() != null) }
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(shortcutDestination?.tab ?: "主页") }
    var section by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(shortcutDestination?.section ?: "概览") }
    val libraryPreferences = remember { LibraryPreferences(context) }
    var autoCheckUpdates by remember {
        mutableStateOf(appUpdater.autoCheckUpdatesEnabled)
    }
    var layoutRevision by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var menuAnchor by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var editor by remember { mutableStateOf<String?>(null) }
    var appSettings by remember { mutableStateOf(false) }
    var updateDialog by remember { mutableStateOf(false) }
    var updateGlassState by remember { mutableStateOf<HazeState?>(null) }
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var detail by remember { mutableStateOf<PodcastItem?>(null) }
    var episodeInfo by remember { mutableStateOf<PodcastItem?>(null) }
    var rows by remember { mutableStateOf(emptyList<PodcastItem>()) }
    var shelves by remember { mutableStateOf(emptyList<EditorialSection>()) }
    var categories by remember { mutableStateOf(emptyList<BrowseCategory>()) }
    var browseCategory by remember { mutableStateOf<BrowseCategory?>(null) }
    var homeWarning by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var auth by remember { mutableStateOf(false) }
    var miniPlayerBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var fullPlayer by remember { mutableStateOf(false) }
    LaunchedEffect(playerRequest) { if(playerRequest > 0) fullPlayer = true }
    LaunchedEffect(shortcutRequest) {
        if(shortcutRequest > 0) shortcutDestination?.let { destination ->
            auth = false
            fullPlayer = false
            detail = null
            episodeInfo = null
            browseCategory = null
            query = ""
            tab = destination.tab
            section = destination.section
        }
    }
    var playerCoversBars by remember { mutableStateOf(false) }
    var queue by remember { mutableStateOf(false) }
    var queueRefresh by remember { mutableIntStateOf(0) }
    var current by remember { mutableStateOf<PodcastItem?>(null) }
    var player by remember { mutableStateOf<MediaController?>(null) }
    val snackbar = remember { SnackbarHostState() }
    suspend fun SnackbarHostState.showLocalizedSnackbar(message: String) = showSnackbar(uiText(message,context))
    var pendingPlayback by remember { mutableStateOf<PodcastItem?>(null) }
    var playbackRequest by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(false) }
    fun syncController(p: Player?) {
        playing = p != null && p.playWhenReady && p.playbackState != Player.STATE_ENDED && p.playerError == null
        buffering = p != null && p.playWhenReady && p.playbackState == Player.STATE_BUFFERING
        val media = p?.currentMediaItem
        if (media == null) current = null
        else if (current?.id != media.mediaId) {
            val metadata = media.mediaMetadata
            current = PodcastItem(media.mediaId, "podcast-episodes", metadata.title?.toString().orEmpty(),
                metadata.artist?.toString().orEmpty(), metadata.artworkUri?.toString().orEmpty(), "", "", p.duration.coerceAtLeast(0))
        }
    }
    DisposableEffect(player) {
        val controller = player
        val listener = object : androidx.media3.common.Player.Listener {
            override fun onEvents(p: androidx.media3.common.Player, events: androidx.media3.common.Player.Events) {
                syncController(p)
                if (events.contains(Player.EVENT_TIMELINE_CHANGED)) queueRefresh++
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                buffering = false; playing = false
                scope.launch { snackbar.showLocalizedSnackbar("音频加载失败，请重试") }
            }
        }
        syncController(controller)
        controller?.addListener(listener)
        onDispose { controller?.removeListener(listener) }
    }
    val playbackLoading = pendingPlayback != null || buffering
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var downloadEntries by remember { mutableStateOf(emptyMap<String, Downloads.Entry>()) }
    var refresh by remember { mutableIntStateOf(0) }
    var hasMore by remember { mutableStateOf(false) }
    BackHandler(enabled = (browseCategory != null || detail != null || tab == "排行榜" || (tab == "资料库" && section != "概览")) && !auth && !fullPlayer) { if(detail != null) detail = null else if(browseCategory != null) browseCategory = null else if(tab == "排行榜") { tab = "新发现"; section = "概览" } else section = "概览" }
    val detailColors = rememberArtworkColors(detail?.artwork ?: "")
    val usesArtworkPage = detail != null && !colors.isDark
    val bg by animateColorAsState(if (usesArtworkPage) detailColors.background else colors.background, label = "coverBackground")
    val ink = if (usesArtworkPage) detailColors.foreground else colors.text
    val secondaryInk = if (usesArtworkPage) detailColors.secondary else colors.secondaryText
    val pageMotionKey = NavigationMotionKey(tab, section, browseCategory?.id, detail?.id)
    var loadedPage by remember { mutableStateOf("") }
    val pageRootKey = "${contentLanguage()}/$tab/$section/${detail?.id}/${browseCategory?.id}"
    val pageKey = "$pageRootKey/$query"
    val searchRoot = if (tab == "搜索" && detail == null && browseCategory == null) pageRootKey else null
    val loadedContentMatches = canReusePageContent(loadedPage, pageKey, searchRoot)
    val cachedForDisplay = remember(pageKey) { PageMemory.pages[pageKey] }
    val pageContentReady = loadedContentMatches || cachedForDisplay != null
    val pageRows = when {
        loadedPage == pageKey -> rows
        cachedForDisplay != null -> cachedForDisplay.rows
        loadedContentMatches -> rows
        else -> emptyList()
    }
    val pageShelves = when {
        loadedPage == pageKey -> shelves
        cachedForDisplay != null -> cachedForDisplay.shelves
        loadedContentMatches -> shelves
        else -> emptyList()
    }
    val pageCategories = when {
        loadedPage == pageKey -> categories
        cachedForDisplay != null -> cachedForDisplay.categories
        loadedContentMatches -> categories
        else -> emptyList()
    }
    val pageHomeWarning = when {
        loadedPage == pageKey -> homeWarning
        cachedForDisplay != null -> cachedForDisplay.warning
        loadedContentMatches -> homeWarning
        else -> ""
    }
    val pageHasMore = if (loadedPage == pageKey) hasMore else cachedForDisplay?.cursors?.isNotEmpty() == true
    val pageLoading = !pageContentReady || (loadedPage == pageKey && loading)
    val pageError = if (loadedPage == pageKey) error else null
    val pageEntranceOffset = with(LocalDensity.current) {
        if (detail != null || browseCategory != null) 6.dp.toPx() else 0f
    }
    DisposableEffect(Unit) {
        val future = MediaController.Builder(context, SessionToken(context, ComponentName(context, PlaybackService::class.java))).buildAsync()
        var disposed = false
        future.addListener({
            if (!disposed) try {
                player = future.get()
            } catch (_: java.util.concurrent.ExecutionException) {
                scope.launch { snackbar.showLocalizedSnackbar("播放器正在连接，请重试") }
            }
        }, context.mainExecutor)
        onDispose { disposed = true; MediaController.releaseFuture(future) }
    }
    var handledRefresh by remember { mutableIntStateOf(-1) }
    suspend fun load() {
        val force = handledRefresh != refresh
        handledRefresh = refresh
        error = null
        val cacheAccount = sessionToken()
        if(PageMemory.validate(cacheAccount)) loadedPage = ""
        if (tab == "资料库" && section == "下载" && detail == null && browseCategory == null) {
            if (loadedPage != pageKey) {
                rows = emptyList()
                compact = false
                loadedPage = pageKey
            }
            shelves = emptyList()
            categories = emptyList()
            hasMore = false
            api.clearPagination()
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                try {
                    do {
                        val entries = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { downloads.entries() }
                        downloadEntries = entries.associateBy { it.item.id }
                        rows = entries.map { it.item }
                        loading = false
                        if (entries.none { it.active }) break
                        delay(3000)
                    } while (true)
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    error = "加载失败，请重试"
                    loading = false
                }
            }
            return
        }
        val cached = PageMemory.pages[pageKey] ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { PageDiskCache(context).read(cacheAccount,pageKey) }?.also { PageMemory.pages[pageKey] = it }
        if(loadedPage != pageKey) {
            compact = detail != null
            rows = cached?.rows ?: emptyList(); shelves = cached?.shelves ?: emptyList()
            categories = cached?.categories ?: emptyList(); homeWarning = cached?.warning ?: ""
            loadedPage = pageKey
        }
        loading = cached == null && rows.isEmpty()
        if(cached != null && !force && android.os.SystemClock.elapsedRealtime()-cached.time < 60_000L) {
            api.restorePagination(cached.cursors); hasMore = api.next != null; loading = false; return
        }
        hasMore = false; api.clearPagination()
        try {
            if (signedIn) api.accountRegion()
            rows = when {
                detail != null -> api.episodes(detail!!.id)
                browseCategory != null -> api.category(browseCategory!!)
                tab == "主页" -> { shelves = api.home(signedIn); homeWarning = api.homeFailures.joinToString("、"); emptyList() }
                tab == "搜索" && query.isBlank() -> { categories = api.categories(); emptyList() }
                tab == "搜索" -> api.search(query)
                tab == "资料库" && signedIn -> api.library(when (section) { "已保存" -> "library/podcast-episodes"; "最新单集" -> "library/latest-episodes"; "最近播放" -> "recent/played/podcast-episodes"; else -> "library/podcasts" })
                tab == "资料库" -> emptyList()
                tab == "排行榜" -> api.charts(section == "单集", section == "订阅节目")
                tab == "新发现" -> { shelves = api.discovery(); emptyList() }
                else -> api.charts()
            }
            if (detail != null || browseCategory != null || (tab != "新发现" && tab != "主页")) {
                shelves = emptyList()
            }
            hasMore = api.next != null
            if(cached != null) {
                if (tab != "排行榜") rows = updatedFirst(rows,cached.rows) { it.type+":"+it.id to it }
                if (tab != "新发现") shelves = updatedFirst(shelves,cached.shelves) { it.title to it.items }
                categories = updatedFirst(categories,cached.categories) { it.id to it }
            }
            val snapshot = CachedPage(rows,shelves,categories,homeWarning,api.paginationSnapshot())
            PageMemory.pages[pageKey] = snapshot
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { PageDiskCache(context).write(cacheAccount,pageKey,snapshot) }
        } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; error = e.message ?: "加载失败，请重试" }
        finally { loading = false }
    }
    var paginationJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    LaunchedEffect(tab, section, detail, browseCategory, query, signedIn, refresh) {
        paginationJob?.cancel()
        hasMore = false
        if (tab == "搜索" && query.isNotBlank() && detail == null) delay(350)
        load()
    }
    fun play(item: PodcastItem, enqueue: Boolean = false, queueItems: List<PodcastItem> = emptyList()) {
        val request = if(enqueue) playbackRequest else ++playbackRequest
        if(!enqueue) pendingPlayback = item
        scope.launch {
        try {
            val ep = kotlinx.coroutines.withTimeout(30000) { if (item.audio.isBlank()) api.episode(item.id) else item }
            if(!enqueue && request != playbackRequest) return@launch
            if (ep.audio.isBlank()) { if(!enqueue && request == playbackRequest) pendingPlayback = null; snackbar.showLocalizedSnackbar("本单集未提供可用的公开音频"); return@launch }
            val controller = player ?: run { if(!enqueue && request == playbackRequest) pendingPlayback = null; snackbar.showLocalizedSnackbar("播放器正在连接，请重试"); return@launch }
            fun media(item: PodcastItem) = MediaItem.Builder().setMediaId(item.id).setUri(item.audio).setMediaMetadata(MediaMetadata.Builder().setTitle(item.title).setArtist(item.author).setArtworkUri(item.artwork.toUri()).build()).build()
            val media = media(ep)
            if (enqueue) { controller.addMediaItem(media); if(controller.mediaItemCount == 1) controller.prepare(); snackbar.showLocalizedSnackbar("已加入待播列表"); return@launch }
            val resume = kotlinx.coroutines.withTimeout(30000) { progress.resume(ep.id,api,signedIn) }
            if(request != playbackRequest) return@launch
            current = ep
            val contextualQueue = if(queueItems.none { it.id == ep.id } && ep.showId.isNotBlank()) {
                try { api.episodes(ep.showId) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { emptyList() }
            } else queueItems
            if(request != playbackRequest) return@launch
            val playbackQueue = buildPlaybackQueue(ep, contextualQueue)
            val currentIndex = playbackQueue.indexOfFirst { it.id == ep.id }.coerceAtLeast(0)
            controller.setMediaItems(playbackQueue.map(::media), currentIndex, resume)
            controller.prepare(); controller.setPlaybackSpeed(libraryPreferences.prefs.getFloat("speed",1f)); controller.play()
        } catch (e: Exception) {
            if(e is kotlinx.coroutines.CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            if(!enqueue && request == playbackRequest) pendingPlayback = null
            if(enqueue || request == playbackRequest) snackbar.showLocalizedSnackbar(if(e is kotlinx.coroutines.TimeoutCancellationException) "音频加载超时，请重试" else e.message ?: "无法播放")
        } finally { if(!enqueue && request == playbackRequest) pendingPlayback = null }
    } }
    fun update(item: PodcastItem, add: Boolean) { if (!signedIn) { auth = true; return }; scope.launch {
        try { api.update(item, add); snackbar.showLocalizedSnackbar(if (add) "已提交，正在更新资料库" else "已移除"); refresh++ }
        catch (e: Exception) { snackbar.showLocalizedSnackbar(e.message ?: "操作失败") }
    } }
    fun downloadItem(item: PodcastItem) { scope.launch {
        try { if(tab == "资料库" && section == "下载") { downloads.remove(item.id); refresh++ }
        else { val ep = if(item.audio.isBlank()) api.episode(item.id) else item; snackbar.showLocalizedSnackbar(if(downloads.enqueue(ep)) "已开始下载" else "已有下载记录") } }
        catch(e: Exception) { snackbar.showLocalizedSnackbar(e.message ?: "下载失败") }
    } }
    val effectiveDarkForSystemBars = systemBarDarkOverride ?: colors.isDark
    val lightStatusIcons = !effectiveDarkForSystemBars && (auth || (!playerCoversBars && bg.luminance() > .179f))
    val lightNavigationIcons = !effectiveDarkForSystemBars && (auth || !fullPlayer)
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    SideEffect {
        val activity = context as? android.app.Activity
        activity?.let { androidx.core.view.WindowCompat.getInsetsController(it.window,it.window.decorView).apply { isAppearanceLightStatusBars = lightStatusIcons; isAppearanceLightNavigationBars = lightNavigationIcons } }
    }
    Box(Modifier.fillMaxSize()) {
    Scaffold(snackbarHost = { SnackbarHost(snackbar) }, containerColor = bg, contentColor = ink, contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            BottomDock(compact, tab, pendingPlayback ?: current, playing, playbackLoading,
                onTab = { tab = it; detail = null; browseCategory = null; section = "概览" },
                onExpand = { compact = false }, onPlayer = { fullPlayer = true },
                onToggle = { player?.run { if(playWhenReady) pause() else { if(playbackState == androidx.media3.common.Player.STATE_IDLE) prepare(); play() } } },
                onNext = { player?.seekToNextMediaItem() }, onPlayerBounds = { miniPlayerBounds = it })
        }) { padding ->
        key(pageMotionKey) {
        val pageMotion = remember { androidx.compose.animation.core.Animatable(0f) }
        LaunchedEffect(Unit) { pageMotion.animateTo(1f, MotionTokens.page()) }
        val savedPosition = PageMemory.positions[pageKey]
        val pageListState = rememberLazyListState(savedPosition?.first ?: 0, savedPosition?.second ?: 0)
        var searchTitleHeightPx by remember { mutableFloatStateOf(0f) }
        val searchCollapsed by remember(pageListState, searchTitleHeightPx, searchRoot) {
            derivedStateOf {
                searchRoot != null && searchFieldCollapsed(
                    firstVisibleItemIndex = pageListState.firstVisibleItemIndex,
                    firstVisibleItemOffset = pageListState.firstVisibleItemScrollOffset,
                    titleHeightPx = searchTitleHeightPx
                )
            }
        }
        val searchMorph by animateFloatAsState(
            targetValue = if (searchCollapsed) 1f else 0f,
            animationSpec = MotionTokens.dockMorph(),
            label = "searchMorph"
        )
        val currentPageKey by rememberUpdatedState(pageKey)
        DisposableEffect(pageListState, pageMotionKey) {
            onDispose {
                PageMemory.positions[currentPageKey] =
                    pageListState.firstVisibleItemIndex to pageListState.firstVisibleItemScrollOffset
            }
        }
        val scrollIntent = remember(pageListState, gestureThreshold) { object : NestedScrollConnection {
            var travel = 0f
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if(source == NestedScrollSource.UserInput && abs(available.y) > .5f) {
                    if(sign(travel) != sign(available.y)) travel = 0f
                    travel += available.y
                    if(abs(travel) >= gestureThreshold) {
                        if(travel < 0 && pageListState.canScrollForward) compact = true
                        if(travel > 0) compact = false
                        travel = 0f
                    }
                }
                return Offset.Zero
            }
        } }
        Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().graphicsLayer {
            val progress = pageMotion.value
            alpha = .86f + .14f * progress
            translationY = (1f - progress) * pageEntranceOffset
        }.hazeSource(LocalGlassState.current).background(bg).nestedScroll(scrollIntent), state = pageListState, contentPadding = PaddingValues(start = 22.dp, top = statusBarTop, end = 22.dp, bottom = (padding.calculateBottomPadding() + 92.dp).coerceAtLeast(200.dp)), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item(key = "page-header") {
                PageHeader(
                    title = if (detail != null) "" else browseCategory?.title ?: tab,
                    showBack = browseCategory != null || detail != null || tab == "排行榜" || (tab == "资料库" && section != "概览"),
                    onBack = {
                        if (detail != null) detail = null
                        else if (browseCategory != null) browseCategory = null
                        else if (tab == "资料库") section = "概览"
                        else {
                            tab = "新发现"
                            section = "概览"
                        }
                    },
                    modifier = Modifier
                        .graphicsLayer { alpha = .86f + .14f * pageMotion.value }
                        .onGloballyPositioned {
                            if (searchRoot != null) searchTitleHeightPx = it.size.height.toFloat()
                        }
                )
            }
            if (searchRoot != null) {
                item(key = "fixed-search-space") { Spacer(Modifier.height(76.dp)) }
            }
            if (detail != null) item { val show = detail ?: return@item; Column(verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                AsyncImage(show.artwork, show.title, Modifier.fillMaxWidth(.72f).aspectRatio(1f).clip(RoundedCornerShape(18.dp)))
                androidx.compose.material3.Text(show.title, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                androidx.compose.material3.Text(show.author, fontSize = 20.sp, color = secondaryInk)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SoftIconButton(onClick = { libraryPreferences.togglePin(show); layoutRevision++ }) { LocalizedIcon(if(libraryPreferences.pins().any { it.id == show.id }) Icons.Rounded.PushPin else Icons.Rounded.Add, "置顶") }
                    SoftFilledButton(onClick = { pageRows.firstOrNull()?.let { play(it, queueItems = pageRows) } }, enabled = pageRows.isNotEmpty() && pageRows.first().type == "podcast-episodes", modifier = Modifier.weight(1f).height(52.dp), colors = ButtonDefaults.buttonColors(containerColor = ink, contentColor = bg)) { LocalizedIcon(Icons.Rounded.PlayArrow, null); LocalizedText("播放最新单集", fontSize = 17.sp) }
                    SoftIconButton(onClick = { update(show, true) }) { LocalizedIcon(Icons.Rounded.AddCircleOutline, "关注节目") }
                }
                var expanded by remember(show.id) { mutableStateOf(false) }
                androidx.compose.material3.Text(remember(show.description) { android.text.Html.fromHtml(show.description, 0).toString() }, color = secondaryInk, maxLines = if(expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().glassTap { expanded = !expanded })
                Row { SoftTextButton(onClick = { update(show, false) }) { LocalizedText("取消关注", color = ink) }; SoftTextButton(onClick = { expanded = !expanded }) { LocalizedText(if(expanded) "收起简介" else "更多", color = ink) } }
                LocalizedText("单集", Modifier.align(Alignment.Start), fontSize = 24.sp, fontWeight = FontWeight.Bold)
            } }
            if (tab == "排行榜" && detail == null) item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("节目", "单集", "订阅节目").forEach { label -> SoftTextButton(onClick = { section = label }, modifier = Modifier.background(if(section == label) colors.accentContainer else Color.Transparent,RoundedCornerShape(22.dp))) { LocalizedText(label,fontWeight = if(section == label) FontWeight.SemiBold else FontWeight.Normal) } }
            } }
            if(tab == "主页" && detail == null && pageHomeWarning.isNotBlank()) item { LocalizedText("暂未载入：$pageHomeWarning",color = colors.secondaryText,fontSize = 13.sp); SoftTextButton(onClick = { refresh++ }) { LocalizedText("重试") } }
            if (tab == "新发现" && detail == null && pageShelves.isEmpty()) item { LocalizedText("编辑精选", fontSize = 22.sp, fontWeight = FontWeight.Bold) }
            if (pageLoading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            pageError?.let { message -> item { LocalizedText(message, color = MaterialTheme.colorScheme.error); SoftTextButton(onClick = { refresh++ }) { LocalizedText("重试") } } }
            if (!pageLoading && pageRows.isEmpty() && pageShelves.isEmpty() && pageError == null && !(tab == "搜索" && query.isBlank() && pageCategories.isNotEmpty())) item { Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                LocalizedIcon(Icons.Rounded.Headphones, null, Modifier.size(54.dp), tint = colors.secondaryText)
                LocalizedText(when { tab == "资料库" && section != "下载" && !signedIn -> "登录后查看你的 Apple 播客资料库"; tab == "搜索" -> "搜索你感兴趣的声音"; else -> "这里暂时没有内容" }, Modifier.padding(top = 16.dp))
                if (!signedIn && tab == "资料库" && section != "下载") SoftFilledButton(onClick = { auth = true }) { LocalizedText("登录") }
            } }
            if(tab == "搜索" && query.isBlank() && browseCategory == null && detail == null) {
                item { LocalizedText("浏览分类",fontSize = 24.sp,fontWeight = FontWeight.Bold) }
                items(pageCategories.chunked(2)) { group -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    group.forEach { category -> Box(Modifier.weight(1f).height(90.dp).clip(RoundedCornerShape(16.dp)).background(Color(category.color)).glassTap { browseCategory = category }) {
                        AsyncImage(category.artwork,null,Modifier.fillMaxHeight().fillMaxWidth(.5f).align(Alignment.CenterEnd),contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                        LocalizedText(category.title,Modifier.align(Alignment.BottomStart).fillMaxWidth(.7f).padding(12.dp),fontWeight = FontWeight.Bold,fontSize = 17.sp,color = Color.White,maxLines = 2)
                    } }; if(group.size == 1) Spacer(Modifier.weight(1f))
                } }
            } else if((tab == "主页" || tab == "新发现") && detail == null && pageShelves.isNotEmpty()) {
                items(pageShelves, key = { it.id }) { shelf -> Column(Modifier.animateItem(fadeInSpec = tween(180),fadeOutSpec = tween(120),placementSpec = tween(220)),verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val chart = DiscoveryChart.entries.firstOrNull { it.shelfId == shelf.id }
                    if (chart == null) {
                        LocalizedText(shelf.title, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    } else {
                        Row(Modifier.fillMaxWidth().glassTap { section = chart.section; tab = "排行榜" }.heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            LocalizedText(chart.title, Modifier.weight(1f), fontSize = 23.sp, fontWeight = FontWeight.Bold)
                            LocalizedIcon(Icons.Rounded.ChevronRight, null)
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(shelf.items, key = { it.id }) { entry -> Column(Modifier.width(155.dp).glassTap { if(entry.type == "podcasts") detail = entry else episodeInfo = entry }) {
                            AsyncImage(entry.artwork,entry.title,Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp)))
                            androidx.compose.material3.Text(entry.title,Modifier.padding(top = 8.dp), maxLines = 2,overflow = TextOverflow.Ellipsis)
                            androidx.compose.material3.Text(entry.author,maxLines = 1,overflow = TextOverflow.Ellipsis,color = colors.secondaryText,fontSize = 13.sp)
                        } }
                    }
                } }
            } else if(tab == "资料库" && section == "概览" && detail == null) {
                item { LibraryHubHeader(libraryPreferences, layoutRevision, { section = it }, { detail = it }) }
                items(pageRows.chunked(2)) { group -> LibraryGridRow(group) { detail = it } }
            } else items(pageRows, key = { it.type + it.id }, contentType = { it.type }) { item ->
                Column(Modifier.animateItem(fadeInSpec = tween(180),fadeOutSpec = tween(120),placementSpec = tween(240))) { Row(Modifier.fillMaxWidth().glassTap { if (item.type == "podcasts") detail = item else episodeInfo = item }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Artwork(item, 70)
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { androidx.compose.material3.Text(item.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis); androidx.compose.material3.Text(item.author, fontSize = 13.sp, color = secondaryInk, maxLines = 1) }
                    if (item.type != "podcasts") SoftIconButton(onClick = { play(item, queueItems = if(detail != null) pageRows else emptyList()) }) { LocalizedIcon(Icons.Rounded.PlayCircle, "播放", tint = if(detail != null) ink else MaterialTheme.colorScheme.primary) }
                    if(item.type != "podcasts") Box {
                        var actions by remember(item.id) { mutableStateOf(false) }
                        var actionsAnchor by remember(item.id) { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
                        SoftIconButton(
                            onClick = { actions = true },
                            modifier = Modifier.onGloballyPositioned { actionsAnchor = it.boundsInWindow() }
                        ) { LocalizedIcon(Icons.Rounded.MoreVert, "单集操作", tint = ink) }
                        if (actions) {
                            actionsAnchor?.let { anchor ->
                                GlassMenu(
                                    anchorBounds = anchor,
                                    actions = listOf(
                                        GlassMenuAction("保存单集", Icons.Rounded.BookmarkAdd) { update(item, true) },
                                        GlassMenuAction("稍后播放", Icons.AutoMirrored.Rounded.PlaylistAdd) { play(item, true) },
                                        GlassMenuAction(
                                            if (tab == "资料库" && section == "下载") "删除下载" else "下载",
                                            if (tab == "资料库" && section == "下载") Icons.Rounded.Delete else Icons.Rounded.Download,
                                            dividerAfter = true
                                        ) { downloadItem(item) },
                                        GlassMenuAction("取消保存", Icons.Rounded.BookmarkRemove) { update(item, false) }
                                    ),
                                    onDismiss = { actions = false }
                                )
                            }
                        }
                    }
                }
                if(tab == "资料库" && section == "下载") downloadEntries[item.id]?.let { entry -> LocalizedText(entry.status, color = colors.secondaryText, fontSize = 13.sp)
                    if(entry.retryable) SoftTextButton(onClick = { runCatching { downloads.retry(item) }.onFailure { scope.launch { snackbar.showLocalizedSnackbar("无法重试，请删除后重新下载") } }; refresh++ }) { LocalizedText("重试下载") }
                }
                HorizontalDivider(color = colors.divider) }
            }
            if (pageHasMore) item { SoftTextButton(enabled = !pageLoading, onClick = { if (paginationJob?.isActive != true) paginationJob = scope.launch {
                loading = true
                try { rows = (rows + api.more()).distinctBy { it.type + it.id }; hasMore = api.next != null; PageMemory.pages[loadedPage] = CachedPage(rows,shelves,categories,homeWarning,api.paginationSnapshot()) }
                catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; snackbar.showLocalizedSnackbar(e.message ?: "加载下一页失败") }
                finally { loading = false }
            } }) { LocalizedText("加载更多") } }
        }
        TopScrollEdgeEffect(
            pageListState,
            bg,
            Modifier.align(Alignment.TopCenter).zIndex(1f)
        )
        if (searchRoot != null) {
            GlassSearchField(
                query = query,
                onQueryChange = {
                    query = it
                    browseCategory = null
                },
                statusBarTop = statusBarTop,
                compactProgress = searchMorph,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .zIndex(2f)
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = statusBarTop + 24.dp, end = 22.dp)
                .zIndex(2f)
                .graphicsLayer { alpha = .86f + .14f * pageMotion.value }
        ) {
            MoreMenuButton(
                onClick = { menu = true },
                modifier = Modifier.onGloballyPositioned { menuAnchor = it.boundsInWindow() }
            )
        }
        if (menu) {
            menuAnchor?.let { anchor ->
                GlassMenu(
                    anchorBounds = anchor,
                    actions = primaryMenuActions(
                        onEditPins = { editor = "编辑置顶项" },
                        onEditCategories = { editor = "编辑类别" },
                        onSettings = { appSettings = true },
                        onAccount = { auth = true }
                    ),
                    onDismiss = { menu = false }
                )
            }
        }
        }
        }
    }
    episodeInfo?.let { item -> EpisodeDetails(item, api, { episodeInfo = null }, { play(it, queueItems = if(detail != null) pageRows else emptyList()) }, { update(it,true) }, { play(it,true) }, { downloadItem(it) }, { ep, complete ->
        if(!signedIn) auth = true else scope.launch {
            try { api.savePosition(ep.id, if(complete) ep.duration.coerceAtLeast(0) else 0, complete, java.time.Instant.now().toString()); snackbar.showLocalizedSnackbar("播放状态已更新"); refresh++ }
            catch(e: Exception) { snackbar.showLocalizedSnackbar(e.message ?: "更新失败") }
        }
    }) }
    editor?.let { action -> LibraryEditor(libraryPreferences, action == "编辑置顶项", { editor = null }) { layoutRevision++; editor = null } }
    AnimatedVisibility(
        appSettings,
        enter = fadeIn(tween(220)) + slideInVertically(tween(300, easing = MotionTokens.enter)) { it / 18 },
        exit = fadeOut(tween(170)) + slideOutVertically(tween(240, easing = MotionTokens.exit)) { it / 20 }
    ) {
        SettingsScreen(
            themeSelection = themeSelection,
            onThemeSelection = onThemeSelection,
            region = api.storefront,
            signedIn = signedIn,
            preferences = libraryPreferences,
            player = player,
            autoCheckUpdatesEnabled = autoCheckUpdates,
            onAutoCheckUpdatesChanged = {
                autoCheckUpdates = it
                appUpdater.autoCheckUpdatesEnabled = it
            },
            onDismiss = { appSettings = false },
            onManageDownloads = {
                appSettings = false
                tab = "资料库"
                section = "下载"
            },
            onManageAccount = {
                appSettings = false
                auth = true
            },
            onCheckUpdate = {
                updateGlassState = null
                updateDialog = true
            }
        )
    }
    AnimatedVisibility(auth,enter = fadeIn(tween(180)) + slideInVertically(tween(260,easing = MotionTokens.enter)) { it/12 },exit = fadeOut(tween(140)) + slideOutVertically(tween(180)) { it/12 }) { AccountScreen(signedIn,api.storefront,api,::sessionToken, { auth = false }, { signedIn = true; auth = false; refresh++ }, {
        CookieManager.getInstance().removeAllCookies {
            CookieManager.getInstance().flush()
            signedIn = false
            api.storefront = "cn"
            rows = emptyList()
            auth = false
            refresh++
        }
    }) }
    if(fullPlayer) (pendingPlayback ?: current)?.let { displayed -> FullPlayer(displayed, playing, playbackLoading, player,
        onDismiss = { fullPlayer = false }, onToggle = { player?.run { if(playWhenReady) pause() else { if(playbackState == androidx.media3.common.Player.STATE_IDLE) prepare(); play() } } },
        onSeek = { player?.seekTo(it) }, onSpeed = { player?.setPlaybackSpeed(it) },
        onQueue = { fullPlayer = false; queue = true }, onSave = { if (!signedIn) fullPlayer = false; update(displayed, true) },
        sourceBounds = miniPlayerBounds, onSleep = { PlaybackService.active?.setSleep(it) }, onStatusCoverage = { playerCoversBars = it }) }
    if (queue) SoftSheet(onDismissRequest = { queue = false }) {
        val controller = player
        val entries = remember(queueRefresh, controller?.mediaItemCount) { (0 until (controller?.mediaItemCount ?: 0)).map { controller!!.getMediaItemAt(it) } }
        LazyColumn(Modifier.fillMaxWidth().navigationBarsPadding().padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { LocalizedText("待播列表", fontSize = 26.sp, fontWeight = FontWeight.Bold) }
            items(entries.size) { index -> Row(verticalAlignment = Alignment.CenterVertically) {
                LocalizedText(entries[index].mediaMetadata.title?.toString() ?: "单集", Modifier.weight(1f).glassTap { controller?.seekToDefaultPosition(index); controller?.play(); queue = false }, maxLines = 2)
                SoftIconButton(onClick = { controller?.moveMediaItem(index,index-1); queueRefresh++ }, enabled = index > 0) { LocalizedIcon(Icons.Rounded.ArrowUpward, "上移") }
                SoftIconButton(onClick = { controller?.removeMediaItem(index); queueRefresh++ }) { LocalizedIcon(Icons.Rounded.Close, "移除") }
            } }
            if (entries.isEmpty()) item { LocalizedText("尚无待播单集") }
        }
    }
    if (updateDialog) {
        UpdateDialog(
            appUpdater,
            glassState = updateGlassState,
            onDismiss = {
                updateDialog = false
                updateGlassState = null
            }
        )
    }
    }
}

@Composable
private fun GlassSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    statusBarTop: androidx.compose.ui.unit.Dp,
    compactProgress: Float,
    modifier: Modifier = Modifier
) {
    val colors = CastflowTokens.colors
    val progress = compactProgress.coerceIn(0f, 1f)
    val fieldHeight = lerp(56.dp, 40.dp, progress)
    val fieldTop = lerp(statusBarTop + 92.dp, statusBarTop + 28.dp, progress)
    val fieldEnd = lerp(22.dp, 82.dp, progress)
    val cornerRadius = lerp(18.dp, 20.dp, progress)
    Box(
        modifier
            .fillMaxWidth()
            .padding(start = 22.dp, top = fieldTop, end = fieldEnd)
    ) {
        Glass(
            Modifier.fillMaxWidth().height(fieldHeight),
            shape = RoundedCornerShape(cornerRadius),
            variant = GlassVariant.Control
        ) {
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxSize(),
                singleLine = true,
                textStyle = TextStyle(color = colors.text, fontSize = 16.sp, lineHeight = 20.sp),
                cursorBrush = SolidColor(colors.accent),
                decorationBox = { innerTextField ->
                    Row(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LocalizedIcon(
                            Icons.Rounded.Search,
                            null,
                            Modifier.size(22.dp),
                            tint = colors.text.copy(alpha = .82f)
                        )
                        Spacer(Modifier.width(12.dp))
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) {
                                LocalizedText(
                                    "节目、单集与创作者",
                                    color = colors.text.copy(alpha = .74f),
                                    fontSize = 16.sp,
                                    lineHeight = 20.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            innerTextField()
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun PageHeader(
    title: String,
    showBack: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(top = 24.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showBack) {
            SoftIconButton(onClick = onBack) {
                LocalizedIcon(Icons.AutoMirrored.Rounded.ArrowBack, "返回")
            }
        }
        LocalizedText(
            title,
            Modifier.weight(1f),
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 32.sp,
            maxLines = 2
        )
        Spacer(Modifier.size(48.dp))
    }
}

@Composable private fun ThemeWipeOverlay(
    incomingColor: Color,
    accentColor: Color,
    progress: Float,
    opacity: Float
) {
    Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = opacity }) {
        val extent = size.width + size.height
        val cut = progress.coerceIn(0f, 1f) * extent
        val veil = Brush.linearGradient(
            colors = listOf(
                incomingColor,
                androidx.compose.ui.graphics.lerp(incomingColor, accentColor, .18f),
                incomingColor
            ),
            start = Offset.Zero,
            end = Offset(size.width, size.height)
        )
        if (cut <= 0f) return@Canvas
        if (cut >= extent) {
            drawRect(veil)
            return@Canvas
        }

        val boundaryStart: Offset
        val boundaryEnd: Offset
        val path = Path()
        when {
            cut <= size.width -> {
                boundaryStart = Offset(cut, 0f)
                boundaryEnd = Offset(0f, cut)
                path.moveTo(0f, 0f)
                path.lineTo(boundaryStart.x, boundaryStart.y)
                path.lineTo(boundaryEnd.x, boundaryEnd.y)
            }
            cut <= size.height -> {
                boundaryStart = Offset(size.width, cut - size.width)
                boundaryEnd = Offset(0f, cut)
                path.moveTo(0f, 0f)
                path.lineTo(size.width, 0f)
                path.lineTo(boundaryStart.x, boundaryStart.y)
                path.lineTo(boundaryEnd.x, boundaryEnd.y)
            }
            else -> {
                boundaryStart = Offset(size.width, cut - size.width)
                boundaryEnd = Offset(cut - size.height, size.height)
                path.moveTo(0f, 0f)
                path.lineTo(size.width, 0f)
                path.lineTo(boundaryStart.x, boundaryStart.y)
                path.lineTo(boundaryEnd.x, boundaryEnd.y)
                path.lineTo(0f, size.height)
            }
        }
        path.close()
        drawPath(path, veil)
        drawLine(
            color = if (incomingColor.luminance() > .5f) {
                Color.Black.copy(alpha = .14f)
            } else {
                Color.White.copy(alpha = .30f)
            },
            start = boundaryStart,
            end = boundaryEnd,
            strokeWidth = 1.dp.toPx()
        )
    }
}
@Composable private fun Artwork(item: PodcastItem, size: Int) {
    val colors = CastflowTokens.colors
    AsyncImage(item.artwork, item.title, Modifier.size(size.dp).clip(RoundedCornerShape(14.dp)).background(colors.placeholder))
}
