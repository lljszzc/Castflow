package dev.podcast.nativeapp
/** Distance and fling intent are independent; a tap or an upward fling never dismisses. */
object PlayerGesturePolicy {
    private const val collapseThreshold = .82f
    private const val flickThresholdProgressPerSecond = .70f

    fun backOffset(start: Float, height: Float, progress: Float): Float =
        start + (height - start) * .32f * progress.coerceIn(0f, 1f)

    fun backProgress(progress: Float): Float = 1f - .72f * smoothStep(progress)

    fun progressForDrag(startProgress: Float, dragPx: Float, travelPx: Float): Float {
        if (!startProgress.isFinite() || !dragPx.isFinite() || !travelPx.isFinite() || travelPx <= 0f) {
            return startProgress.coerceIn(0f, 1f)
        }
        val raw = startProgress - dragPx / travelPx
        return if (raw < 0f) raw * .12f else raw.coerceIn(0f, 1.025f)
    }

    fun progressVelocity(verticalVelocityPxPerSecond: Float, travelPx: Float): Float {
        if (!verticalVelocityPxPerSecond.isFinite() || !travelPx.isFinite() || travelPx <= 0f) return 0f
        return -verticalVelocityPxPerSecond / travelPx
    }

    fun releaseToCollapsed(progress: Float, progressVelocity: Float): Boolean {
        if (!progress.isFinite()) return false
        if (!progressVelocity.isFinite()) return progress < collapseThreshold
        return progress < collapseThreshold ||
            (progress < .96f && progressVelocity < -flickThresholdProgressPerSecond)
    }

    fun dismiss(distancePx: Float, heightPx: Float, velocityPxPerSecond: Float): Boolean {
        if(!distancePx.isFinite() || !heightPx.isFinite() || !velocityPxPerSecond.isFinite() || heightPx <= 0) return false
        return distancePx > heightPx*.18f || (distancePx > heightPx*.045f && velocityPxPerSecond > 1400f)
    }

    private fun smoothStep(value: Float): Float {
        val x = value.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }
}
