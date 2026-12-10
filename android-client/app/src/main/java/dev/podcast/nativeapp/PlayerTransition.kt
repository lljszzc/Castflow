package dev.podcast.nativeapp

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.runtime.MutableFloatState

internal data class CoverLayerGeometry(
    val centerX: Float,
    val centerY: Float,
    val width: Float,
    val height: Float
)

internal fun scaleRectAboutCenter(rect: Rect, scale: Float, viewport: Size): Rect {
    val safeScale = scale.coerceIn(.01f, 1f)
    val centerX = viewport.width / 2f
    val centerY = viewport.height / 2f
    return Rect(
        centerX + (rect.left - centerX) * safeScale,
        centerY + (rect.top - centerY) * safeScale,
        centerX + (rect.right - centerX) * safeScale,
        centerY + (rect.bottom - centerY) * safeScale
    )
}

internal fun interpolateRect(source: Rect, destination: Rect, progress: Float): Rect {
    val p = progress.coerceIn(0f, 1f)
    fun mix(start: Float, end: Float) = start + (end - start) * p
    return Rect(
        mix(source.left, destination.left),
        mix(source.top, destination.top),
        mix(source.right, destination.right),
        mix(source.bottom, destination.bottom)
    )
}

internal fun playerContainerBounds(
    source: Rect,
    viewport: Size,
    progress: Float
): Rect {
    val p = progress.coerceIn(0f, 1f)
    return interpolateRect(source, Rect(0f, 0f, viewport.width, viewport.height), p)
}

internal fun playerSurfaceCornerRadii(
    sourceHeight: Float,
    destination: List<Float>,
    progress: Float
): List<Float> {
    val p = progress.coerceIn(0f, 1f)
    val miniRadius = sourceHeight.coerceAtLeast(0f) / 2f
    return destination.map { radius -> miniRadius + (radius - miniRadius) * p }
}

internal fun playerSurfaceScaledCornerRadii(
    sourceHeight: Float,
    destination: List<Float>,
    progress: Float,
    scaleX: Float,
    scaleY: Float
): List<CornerRadius> {
    val safeScaleX = scaleX.coerceAtLeast(.001f)
    val safeScaleY = scaleY.coerceAtLeast(.001f)
    return playerSurfaceCornerRadii(sourceHeight, destination, progress).map { radius ->
        CornerRadius(radius / safeScaleX, radius / safeScaleY)
    }
}

internal fun coverLayerGeometry(
    source: Rect,
    destination: Rect,
    progress: Float,
    breathingScale: Float
): CoverLayerGeometry {
    val p = progress.coerceIn(0f, 1f)
    val destinationWidth = destination.width * breathingScale
    val destinationHeight = destination.height * breathingScale
    val centerX = source.center.x + (destination.center.x - source.center.x) * p
    val centerY = source.center.y + (destination.center.y - source.center.y) * p
    return CoverLayerGeometry(
        centerX = centerX,
        centerY = centerY,
        width = source.width + (destinationWidth - source.width) * p,
        height = source.height + (destinationHeight - source.height) * p
    )
}

internal fun miniArtworkAlpha(progress: Float): Float =
    (1f - progress.coerceIn(0f, 1f) / .06f).coerceIn(0f, 1f)

internal fun miniControlAlpha(progress: Float): Float =
    (1f - progress.coerceIn(0f, 1f) / .22f).coerceIn(0f, 1f)

internal fun playerDepthProgress(progress: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    return p * p * (3f - 2f * p)
}

/** 0 = full-player surface, 1 = mini-player frosted surface. */
internal fun playerGlassProgress(progress: Float): Float =
    1f - playerDepthProgress((progress.coerceIn(0f, 1f) / .6f).coerceIn(0f, 1f))

/** Opaque player color used before the live glass shell takes over. */
internal fun playerSurfaceTintAlpha(progress: Float): Float =
    playerDepthProgress(((progress.coerceIn(0f, 1f) - .3f) / .6f).coerceIn(0f, 1f))

internal fun miniPlayerShellAlpha(progress: Float): Float =
    1f - playerDepthProgress((progress.coerceIn(0f, 1f) / .035f).coerceIn(0f, 1f))

internal fun playerDockRevealProgress(progress: Float): Float =
    1f - playerDepthProgress((progress.coerceIn(0f, 1f) / .42f).coerceIn(0f, 1f))

internal fun playerContentProgress(progress: Float): Float {
    val fraction = ((progress.coerceIn(0f, 1f) - .62f) / .38f).coerceIn(0f, 1f)
    return fraction * fraction * (3f - 2f * fraction)
}

internal suspend fun animatePlayerProgress(
    state: MutableFloatState,
    target: Float,
    animationSpec: AnimationSpec<Float>,
    initialVelocity: Float = 0f
) {
    animate(
        initialValue = state.floatValue,
        targetValue = target,
        initialVelocity = initialVelocity,
        animationSpec = animationSpec
    ) { value, _ ->
        state.floatValue = value
    }
}
