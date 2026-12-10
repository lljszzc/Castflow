package dev.podcast.nativeapp
import androidx.compose.animation.core.*
import kotlin.math.roundToInt

// App tuning, not claimed as official Xiaomi timing constants.
object MotionTokens {
    private const val playerProgressVisibilityThreshold = .0001f
    val enter = CubicBezierEasing(.18f,.78f,.22f,1f)
    val exit = CubicBezierEasing(.35f,0f,.18f,1f)
    fun page() = tween<Float>(240, easing = enter)
    fun themeWipe() = tween<Float>(520, easing = enter)
    fun themeWipeFade() = tween<Float>(480, easing = exit)
    // Critically damped springs preserve velocity without a visible overshoot at full screen.
    fun playerExpand() = spring<Float>(
        dampingRatio = 1f,
        stiffness = 420f,
        visibilityThreshold = playerProgressVisibilityThreshold
    )
    fun playerCollapse() = spring<Float>(
        dampingRatio = 1f,
        stiffness = 460f,
        visibilityThreshold = playerProgressVisibilityThreshold
    )
    fun playerRecover() = spring<Float>(
        dampingRatio = 1f,
        stiffness = 440f,
        visibilityThreshold = playerProgressVisibilityThreshold
    )
    fun dockMorph() = spring<Float>(dampingRatio = 1f, stiffness = 340f)
    fun <T> press() = tween<T>(160,easing = FastOutSlowInEasing)
    fun glow() = tween<Float>(180,easing = FastOutSlowInEasing)
    const val pressedScale = .97f
}

internal fun searchFieldMorphProgress(
    firstVisibleItemIndex: Int,
    firstVisibleItemOffset: Int,
    collapseDistancePx: Float
): Float {
    if (firstVisibleItemIndex > 0) return 1f
    if (collapseDistancePx <= 0f) return 0f
    return (firstVisibleItemOffset.coerceAtLeast(0) / collapseDistancePx).coerceIn(0f, 1f)
}

internal fun searchFieldHorizontalProgress(morphProgress: Float): Float {
    val t = (morphProgress.coerceIn(0f, 1f) / .28f).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

internal fun searchCategoryInitialScrollOffset(
    previousQuery: String,
    nextQuery: String,
    previousHeaderOffsetPx: Int,
    collapseDistancePx: Float
): Int {
    if (previousQuery.isBlank() || previousQuery != nextQuery) return 0
    val maxOffset = collapseDistancePx.roundToInt().coerceAtLeast(0)
    return previousHeaderOffsetPx.coerceIn(0, maxOffset)
}

internal fun searchFieldCollapsed(
    firstVisibleItemIndex: Int,
    firstVisibleItemOffset: Int,
    titleHeightPx: Float
): Boolean = firstVisibleItemIndex > 0 ||
    (titleHeightPx > 0f && firstVisibleItemOffset >= titleHeightPx)

internal data class NavigationMotionKey(
    val tab: String,
    val section: String,
    val categoryId: String?,
    val detailId: String?,
    val searchCategory: String? = null
)

/**
 * Search keeps its last results visible while the debounced query is replaced.
 * Every other navigation boundary must not reuse content from the previous page.
 */
internal fun canReusePageContent(loadedPage: String, pageKey: String, searchRoot: String?): Boolean =
    loadedPage == pageKey || (searchRoot != null && loadedPage.startsWith("$searchRoot/"))
