package dev.podcast.nativeapp

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.Player
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.delay
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import java.util.concurrent.atomic.AtomicReference
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

internal fun clock(ms: Long): String {
    val total = ms.coerceAtLeast(0) / 1000
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    val seconds = total % 60
    return if (hours > 0) {
        "$hours:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
    } else {
        "$minutes:${seconds.toString().padStart(2, '0')}"
    }
}

private class PlayerContainerShape : Shape {
    private var cornerRadii = listOf(0f, 0f, 0f, 0f)
    private var scaleX = 1f
    private var scaleY = 1f

    fun update(cornerRadii: List<Float>, scaleX: Float, scaleY: Float) {
        this.cornerRadii = cornerRadii
        this.scaleX = scaleX.coerceAtLeast(.001f)
        this.scaleY = scaleY.coerceAtLeast(.001f)
    }

    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: LayoutDirection, density: Density): Outline {
        fun radius(index: Int): CornerRadius = CornerRadius(
            (cornerRadii[index] / scaleX).coerceAtMost(size.width / 2f),
            (cornerRadii[index] / scaleY).coerceAtMost(size.height / 2f)
        )
        val path = Path().apply {
            addRoundRect(
                RoundRect(
                    0f,
                    0f,
                    size.width,
                    size.height,
                    radius(0),
                    radius(1),
                    radius(2),
                    radius(3)
                )
            )
        }
        return Outline.Generic(path)
    }
}

private class PlayerSurfaceShape(
    private val progress: State<Float>,
    private val source: Rect,
    private val viewport: Size,
    private val destinationRadii: List<Float>
) : Shape {
    override fun createOutline(
        size: androidx.compose.ui.geometry.Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val p = progress.value.coerceIn(0f, 1f)
        val bounds = playerContainerBounds(source, viewport, p)
        val scaleX = (bounds.width / source.width.coerceAtLeast(1f)).coerceAtLeast(.001f)
        val scaleY = (bounds.height / source.height.coerceAtLeast(1f)).coerceAtLeast(.001f)
        val radii = playerSurfaceScaledCornerRadii(
            source.height,
            destinationRadii,
            p,
            scaleX,
            scaleY
        )
        fun radius(index: Int) = CornerRadius(
            radii[index].x.coerceAtMost(size.width / 2f),
            radii[index].y.coerceAtMost(size.height / 2f)
        )
        val path = Path().apply {
            addRoundRect(
                RoundRect(
                    0f,
                    0f,
                    size.width,
                    size.height,
                    radius(0),
                    radius(1),
                    radius(2),
                    radius(3)
                )
            )
        }
        return Outline.Generic(path)
    }
}

@Composable
private fun PlayerMorphSurface(
    progress: State<Float>,
    source: Rect,
    viewport: Size,
    destinationRadii: List<Float>,
    background: Color
) {
    val density = LocalDensity.current
    val baseWidth = with(density) { source.width.coerceAtLeast(1f).toDp() }
    val baseHeight = with(density) { source.height.coerceAtLeast(1f).toDp() }
    val shape = remember(progress, source, viewport, destinationRadii) {
        PlayerSurfaceShape(progress, source, viewport, destinationRadii)
    }
    Box(
        Modifier
            .size(baseWidth, baseHeight)
            .graphicsLayer {
                val p = progress.value.coerceIn(0f, 1f)
                val bounds = playerContainerBounds(source, viewport, p)
                transformOrigin = TransformOrigin(0f, 0f)
                translationX = bounds.left
                translationY = bounds.top
                scaleX = (bounds.width / source.width.coerceAtLeast(1f)).coerceAtLeast(.001f)
                scaleY = (bounds.height / source.height.coerceAtLeast(1f)).coerceAtLeast(.001f)
            }
    ) {
        Glass(
            Modifier.fillMaxSize(),
            shape = shape,
            variant = GlassVariant.Standard
        ) {}
        Box(
            Modifier
                .fillMaxSize()
                .clip(shape)
                .graphicsLayer {
                    alpha = 1f - playerGlassProgress(progress.value)
                }
                .background(background)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullPlayer(
    item: PodcastItem,
    playing: Boolean,
    loading: Boolean,
    player: Player?,
    expandProgress: MutableFloatState,
    sourceBounds: Rect?,
    sourceCoverBounds: Rect?,
    onDismiss: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onSpeed: (Float) -> Unit,
    onQueue: () -> Unit,
    onSave: () -> Unit,
    onSleep: (Int) -> Unit,
    onStatusCoverage: (Boolean) -> Unit
) {
    val extracted = rememberArtworkColors(item.artwork)
    val palette = extracted.copy(background = extracted.playerBackground, foreground = Color.White)
    val theme = CastflowTokens.colors
    val context = LocalContext.current
    val background by animateColorAsState(palette.background.copy(alpha = 1f), label = "playerBackdrop")
    var menu by remember { mutableStateOf(false) }
    var menuAnchor by remember { mutableStateOf<Rect?>(null) }
    var sleep by remember { mutableStateOf(false) }
    var speed by remember { mutableStateOf(false) }
    val measuredCoverBounds = remember { AtomicReference<Rect?>(null) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val window = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    if (window.width <= 0 || window.height <= 0) return
    val viewport = Size(window.width.toFloat(), window.height.toFloat())
    val heightPx = viewport.height
    val screenWidth = viewport.width
    val heightDp = with(density) { window.height.toDp() }
    val widthDp = with(density) { window.width.toDp() }
    val shortLayout = heightDp < 680.dp || density.fontScale > 1.15f
    val coverDp = minOf(
        (widthDp - 60.dp).coerceAtLeast(0.dp) * .88f,
        heightDp * if (shortLayout) .23f else .43f
    )
    val coverSide = with(density) { coverDp.toPx() }
    val coverScale = animateFloatAsState(
        targetValue = if (playing) 1.035f else .965f,
        animationSpec = tween(480, easing = MotionTokens.enter),
        label = "playbackCoverScale"
    )
    val fallbackRadius = with(density) { 32.dp.toPx() }
    val cornerRadii = screenCornerRadii(fallbackRadius)
    val statusHeight = WindowInsets.statusBars.getTop(density).toFloat()
    val sourceContainer = remember(window, sourceBounds) {
        sourceBounds ?: Rect(
            16.dp.value * density.density,
            heightPx - 70.dp.value * density.density,
            screenWidth - 16.dp.value * density.density,
            heightPx - 20.dp.value * density.density
        )
    }
    val sourceCover = remember(window, sourceCoverBounds, sourceContainer) {
        sourceCoverBounds ?: Rect(
            sourceContainer.left + 11.dp.value * density.density,
            sourceContainer.center.y - 14.5f * density.density,
            sourceContainer.left + 40.dp.value * density.density,
            sourceContainer.center.y + 14.5f * density.density
        )
    }
    val fallbackCoverBounds = Rect(
        (screenWidth - coverSide) / 2f,
        statusHeight + 70.dp.value * density.density,
        (screenWidth + coverSide) / 2f,
        statusHeight + 70.dp.value * density.density + coverSide
    )
    val containerShape = remember { PlayerContainerShape() }
    val velocity = remember { VelocityTracker() }
    var animationJob by remember { mutableStateOf<Job?>(null) }
    var dragStartProgress by remember { mutableFloatStateOf(1f) }
    var dragDistance by remember { mutableFloatStateOf(0f) }
    var closing by remember { mutableStateOf(false) }
    var trackingBack by remember { mutableStateOf(false) }
    val closeLabel = stringResource(R.string.collapse_player)
    val coverageCallback by rememberUpdatedState(onStatusCoverage)
    val travelPx = heightPx.coerceAtLeast(1f)

    fun settleToProgress(target: Float, animation: AnimationSpec<Float>, initialVelocity: Float = 0f) {
        animationJob?.cancel()
        closing = target < .5f
        animationJob = scope.launch {
            animatePlayerProgress(expandProgress, target, animation, initialVelocity)
            if (target < .5f) onDismiss() else closing = false
        }
    }

    fun recoverPlayer(initialVelocity: Float = 0f) {
        settleToProgress(1f, MotionTokens.playerRecover(), initialVelocity)
    }

    fun closePlayer(initialVelocity: Float = 0f) {
        if (closing || trackingBack) return
        settleToProgress(0f, MotionTokens.playerCollapse(), initialVelocity)
    }

    LaunchedEffect(Unit) {
        animationJob = scope.launch {
            animatePlayerProgress(expandProgress, 1f, MotionTokens.playerExpand())
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            animationJob?.cancel()
            coverageCallback(false)
        }
    }
    LaunchedEffect(sourceContainer, statusHeight) {
        snapshotFlow {
            val p = expandProgress.floatValue.coerceIn(0f, 1f)
            scaleRectAboutCenter(sourceContainer, 1f - .06f * p, viewport).top * (1f - p) <= statusHeight
        }.collect { coverageCallback(it) }
    }

    if (Build.VERSION.SDK_INT >= 33) {
        PredictiveBackHandler(enabled = !menu && !speed && !sleep && !closing) { events ->
            trackingBack = true
            try {
                animationJob?.cancel()
                events.collect { event ->
                    expandProgress.floatValue = PlayerGesturePolicy.backProgress(event.progress)
                }
            } catch (cancel: CancellationException) {
                recoverPlayer()
                throw cancel
            } finally {
                trackingBack = false
            }
            closePlayer()
        }
    } else {
        BackHandler(enabled = !menu && !speed && !sleep && !closing) { closePlayer() }
    }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(travelPx, sourceContainer) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
                        val pointerId = down.id
                        var lastY = down.position.y
                        var dragging = false
                        var completed = false
                        var dragTarget = expandProgress.floatValue.coerceIn(0f, 1f)
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                            if (!change.pressed) {
                                if (dragging && !closing && !trackingBack) {
                                    val initialVelocity = PlayerGesturePolicy.progressVelocity(
                                        velocity.calculateVelocity().y,
                                        travelPx
                                    )
                                    if (PlayerGesturePolicy.releaseToCollapsed(dragTarget, initialVelocity)) {
                                        closePlayer(initialVelocity)
                                    } else {
                                        recoverPlayer(initialVelocity)
                                    }
                                }
                                completed = true
                                break
                            }
                            val deltaY = change.position.y - lastY
                            lastY = change.position.y
                            if (!dragging && abs(change.position.y - down.position.y) > viewConfiguration.touchSlop) {
                                dragging = true
                                dragStartProgress = expandProgress.floatValue.coerceIn(0f, 1f)
                                dragTarget = dragStartProgress
                                dragDistance = 0f
                                velocity.resetTracking()
                                animationJob?.cancel()
                            }
                            if (dragging && !closing && !trackingBack) {
                                change.consume()
                                dragDistance += deltaY
                                velocity.addPosition(change.uptimeMillis, Offset(0f, dragDistance))
                                dragTarget = PlayerGesturePolicy.progressForDrag(
                                    dragStartProgress,
                                    dragDistance,
                                    travelPx
                                )
                                expandProgress.floatValue = dragTarget
                            }
                        }
                        if (!completed && dragging && !closing && !trackingBack) recoverPlayer()
                    }
            }
    ) {
            PlayerMorphSurface(
                progress = expandProgress,
                source = sourceContainer,
                viewport = viewport,
                destinationRadii = cornerRadii,
                background = background
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = expandProgress.floatValue.coerceIn(0f, 1f)
                        val source = playerContainerBounds(sourceContainer, viewport, p)
                        transformOrigin = TransformOrigin(0f, 0f)
                        translationX = source.left
                        translationY = source.top
                        scaleX = (source.width / size.width).coerceAtLeast(.001f)
                        scaleY = (source.height / size.height).coerceAtLeast(.001f)
                        val radii = playerSurfaceCornerRadii(
                            sourceContainer.height,
                            cornerRadii,
                            p
                        )
                        containerShape.update(radii, scaleX, scaleY)
                        shape = containerShape
                        clip = true
                    }
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val p = expandProgress.floatValue.coerceIn(0f, 1f)
                            val source = playerContainerBounds(sourceContainer, viewport, p)
                            val sx = (source.width / size.width).coerceAtLeast(.001f)
                            val sy = (source.height / size.height).coerceAtLeast(.001f)
                            transformOrigin = TransformOrigin(0f, 0f)
                            scaleX = 1f / sx
                            scaleY = 1f / sy
                            val content = playerContentProgress(p)
                            alpha = content
                            translationY = (1f - content) * 16.dp.toPx()
                        }
                ) {
                    CompositionLocalProvider(LocalContentColor provides palette.foreground) {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .systemBarsPadding()
                                .padding(horizontal = 30.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .semantics { contentDescription = closeLabel }
                                .glassTap { closePlayer() },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                Modifier
                                    .size(48.dp, 4.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(palette.foreground.copy(alpha = .4f))
                            )
                        }
                        Spacer(Modifier.height(22.dp))
                        Spacer(Modifier.size(coverDp))
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .then(if (shortLayout) Modifier.verticalScroll(rememberScrollState()) else Modifier),
                            verticalArrangement = if (shortLayout) Arrangement.Top else Arrangement.Bottom
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    var titleOverflows by remember(item.id, item.title, coverDp) { mutableStateOf(false) }
                                    Box {
                                        androidx.compose.material3.Text(
                                            item.title,
                                            modifier = Modifier.fillMaxWidth().clipToBounds().then(
                                                if (titleOverflows) Modifier.basicMarquee(
                                                    initialDelayMillis = 1_400,
                                                    repeatDelayMillis = 2_000,
                                                    velocity = 18.dp
                                                ) else Modifier
                                            ),
                                            fontSize = 22.sp,
                                            lineHeight = 27.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = if (titleOverflows) 1 else 2,
                                            softWrap = !titleOverflows,
                                            overflow = if (titleOverflows) TextOverflow.Clip else TextOverflow.Ellipsis,
                                            onTextLayout = { if (!titleOverflows) titleOverflows = it.hasVisualOverflow }
                                        )
                                    }
                                    androidx.compose.material3.Text(
                                        item.author,
                                        fontSize = 20.sp,
                                        color = palette.secondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Row(Modifier.offset(x = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    SoftIconButton(
                                        onSave,
                                        Modifier.background(palette.foreground.copy(alpha = .12f), RoundedCornerShape(50))
                                    ) {
                                        LocalizedIcon(Icons.Rounded.StarOutline, "保存单集")
                                    }
                                    Box {
                                        SoftIconButton(
                                            onClick = { menu = true },
                                            modifier = Modifier.onGloballyPositioned { menuAnchor = it.boundsInWindow() }
                                        ) {
                                            LocalizedIcon(Icons.Rounded.MoreVert, "更多播放操作")
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(20.dp))
                            key(item.id) { PlaybackTimeline(player, item.id, palette, onSeek) }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = if (shortLayout) 10.dp else 32.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                SoftIconButton(
                                    onClick = {
                                        player?.let {
                                            onSeek((it.currentPosition - 15000).coerceAtLeast(0))
                                        }
                                    },
                                    Modifier.size(64.dp),
                                    enabled = player?.currentMediaItem?.mediaId == item.id &&
                                        player.isCurrentMediaItemSeekable && player.duration > 0
                                ) {
                                    LocalizedIcon(Icons.Rounded.Replay, "后退15秒", Modifier.size(40.dp))
                                }
                                SoftIconButton(onToggle, Modifier.size(84.dp), enabled = !loading) {
                                    if (loading) PlaybackLoading(48.dp, palette.foreground)
                                    else LocalizedIcon(
                                        if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        if (playing) "暂停" else "播放",
                                        Modifier.size(76.dp)
                                    )
                                }
                                SoftIconButton(
                                    onClick = {
                                        player?.let {
                                            onSeek((it.currentPosition + 30000).coerceAtMost(it.duration))
                                        }
                                    },
                                    Modifier.size(64.dp),
                                    enabled = player?.currentMediaItem?.mediaId == item.id &&
                                        player.isCurrentMediaItemSeekable && player.duration > 0
                                ) {
                                    LocalizedIcon(Icons.Rounded.Forward30, "前进30秒", Modifier.size(40.dp))
                                }
                            }
                            Row(
                                Modifier.fillMaxWidth().padding(bottom = 24.dp),
                                horizontalArrangement = Arrangement.SpaceAround
                            ) {
                                SoftTextButton(onClick = { speed = true }) {
                                    LocalizedText("倍速", color = palette.foreground)
                                }
                                SoftIconButton(onClick = { sleep = true }) {
                                    LocalizedIcon(Icons.Rounded.Bedtime, "睡眠定时")
                                }
                                SoftIconButton(onQueue) {
                                    LocalizedIcon(Icons.AutoMirrored.Rounded.QueueMusic, "待播列表")
                                }
                            }
                        }
                        }
                    }
                }
            }

            Box(
                Modifier
                    .offset(
                        x = (widthDp - coverDp) / 2f,
                        y = with(density) { statusHeight.toDp() } + 70.dp
                    )
                    .size(coverDp)
                    .onGloballyPositioned {
                        measuredCoverBounds.set(it.boundsInWindow())
                    }
            )

            AsyncImage(
                remember(item.artwork) {
                    coil.request.ImageRequest.Builder(context)
                        .data(item.artwork)
                        .size(1024)
                        .crossfade(false)
                        .build()
                },
                item.title,
                Modifier
                    .size(coverDp)
                    .graphicsLayer {
                        val p = expandProgress.floatValue.coerceIn(0f, 1f)
                        val scaledSource = sourceCover
                        val breathing = 1f + (coverScale.value - 1f) * p
                        val targetCover = measuredCoverBounds.get() ?: fallbackCoverBounds
                        val geometry = coverLayerGeometry(
                            scaledSource,
                            targetCover,
                            p,
                            breathing
                        )
                        val sx = (geometry.width / coverSide).coerceAtLeast(.001f)
                        val sy = (geometry.height / coverSide).coerceAtLeast(.001f)
                        val averageScale = (sx + sy) / 2f
                        transformOrigin = TransformOrigin.Center
                        scaleX = sx
                        scaleY = sy
                        translationX = geometry.centerX - coverSide / 2f
                        translationY = geometry.centerY - coverSide / 2f
                        val visualRadius = 7.dp.toPx() + (15.dp.toPx() - 7.dp.toPx()) * p
                        shape = RoundedCornerShape((visualRadius / averageScale).toDp())
                        clip = true
                        val coverSurface = 1f - playerGlassProgress(p)
                        shadowElevation = (8.dp * coverSurface).toPx()
                    }
            )

            Box(
                Modifier
                    .offset {
                        androidx.compose.ui.unit.IntOffset(
                            sourceContainer.left.roundToInt(),
                            sourceContainer.top.roundToInt()
                        )
                    }
                    .width(with(density) { sourceContainer.width.toDp() })
                    .height(with(density) { sourceContainer.height.toDp() })
                    .graphicsLayer {
                        alpha = miniControlAlpha(expandProgress.floatValue)
                    }
            ) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Spacer(Modifier.width(38.dp))
                    Column(Modifier.weight(1f)) {
                        androidx.compose.material3.Text(
                            item.title,
                            color = theme.text,
                            fontSize = 13.sp,
                            lineHeight = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        androidx.compose.material3.Text(
                            item.author,
                            color = theme.secondaryText,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    SoftIconButton(onToggle, Modifier.size(34.dp), enabled = !loading) {
                        if (loading) PlaybackLoading(22.dp, theme.text)
                        else LocalizedIcon(
                            if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            if (playing) "暂停" else "播放",
                            Modifier.size(25.dp),
                            tint = theme.text
                        )
                    }
                    SoftIconButton(onNext, Modifier.size(32.dp)) {
                        LocalizedIcon(Icons.Rounded.SkipNext, "下一集", Modifier.size(24.dp), tint = theme.text)
                    }
                }
            }
    }

    if (menu) {
        menuAnchor?.let { anchor ->
            GlassMenu(
                anchorBounds = anchor,
                actions = listOf(
                    GlassMenuAction("播放速度", Icons.Rounded.Speed) { speed = true },
                    GlassMenuAction("睡眠定时", Icons.Rounded.Bedtime) { sleep = true }
                ),
                onDismiss = { menu = false }
            )
        }
    }
    if (speed) {
        SoftOptions(
            "播放速度",
            listOf(.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).map { rate ->
                "${rate}×" to {
                    onSpeed(rate)
                    speed = false
                }
            },
            { speed = false }
        )
    }
    if (sleep) {
        SoftOptions(
            "睡眠定时",
            listOf(0, 15, 30, 45, 60).map { minutes ->
                (if (minutes == 0) "取消定时" else "$minutes 分钟后暂停") to {
                    onSleep(minutes)
                    sleep = false
                }
            },
            { sleep = false }
        )
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaybackTimeline(player: Player?, episodeId: String, palette: ArtworkColors, onSeek: (Long) -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var duration by remember { mutableLongStateOf(0) }
    var position by remember { mutableLongStateOf(0) }
    var seekable by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    DisposableEffect(player, episodeId) {
        fun update() {
            val active = player?.takeIf { it.currentMediaItem?.mediaId == episodeId }
            duration = active?.duration?.coerceAtLeast(0) ?: 0
            position = active?.currentPosition?.coerceAtLeast(0) ?: 0
            seekable = duration > 0 && active?.isCurrentMediaItemSeekable == true
            moving = active?.isPlaying == true
        }
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = update()
        }
        update()
        player?.addListener(listener)
        onDispose { player?.removeListener(listener) }
    }
    LaunchedEffect(player, moving, lifecycle) {
        if (moving && player != null) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                position = player.currentPosition.coerceAtLeast(0)
                delay(500)
            }
        }
    }
    var preview by remember(seekable) { mutableStateOf<Float?>(null) }
    val shown = preview?.toLong()?.coerceIn(0, duration) ?: position
    val range = duration.coerceAtLeast(1).toFloat()
    val thickness by animateDpAsState(if (preview == null) 5.dp else 9.dp, tween(140), label = "scrubThickness")
    val progressLabel = stringResource(R.string.playback_progress)
    Slider(
        value = shown.toFloat().coerceIn(0f, range),
        onValueChange = { preview = it },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { contentDescription = progressLabel },
        enabled = seekable,
        valueRange = 0f..range,
        onValueChangeFinished = {
            if (seekable && player?.currentMediaItem?.mediaId == episodeId) preview?.let {
                position = it.toLong().coerceIn(0, duration)
                onSeek(position)
            }
            preview = null
        },
        thumb = {},
        track = { slider ->
            Box(Modifier.fillMaxWidth().height(thickness).clip(RoundedCornerShape(50))
                .background(palette.foreground.copy(alpha = .20f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth((slider.value / range).coerceIn(0f, 1f))
                    .background(palette.foreground.copy(alpha = if (preview == null) .78f else 1f)))
            }
        }
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(clock(shown), color = palette.secondary)
        Text(if (duration > 0) "−" + clock(duration - shown) else "—", color = palette.secondary)
    }
}
