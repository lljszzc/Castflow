package dev.podcast.nativeapp

import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.animation.core.SpringSpec

class NavigationMotionTest {
    @Test fun categoryAndShowLayersChangeThePageMotionKey() {
        val search = NavigationMotionKey("搜索", "概览", null, null)
        val category = NavigationMotionKey("搜索", "概览", "197713", null)
        val show = NavigationMotionKey("搜索", "概览", "197713", "1456922519")

        assertNotEquals(search, category)
        assertNotEquals(category, show)
        assertNotEquals(search, show)
    }

    @Test fun returningRestoresThePreviousLayerKey() {
        val category = NavigationMotionKey("搜索", "概览", "197713", null)
        val show = NavigationMotionKey("搜索", "概览", "197713", "1456922519")

        assertNotEquals(show, category)
    }

    @Test fun tabChangesNeverReuseThePreviousPageContent() {
        val loaded = "zh-Hans-CN/主页/概览/null/null/"
        val search = "zh-Hans-CN/搜索/概览/null/null/"

        org.junit.Assert.assertFalse(canReusePageContent(loaded, search, null))
    }

    @Test fun searchQueryChangesCanKeepPreviousResultsDuringDebounce() {
        val root = "zh-Hans-CN/搜索/概览/null/null"
        val loaded = "$root/电影"
        val next = "$root/电影史"

        org.junit.Assert.assertTrue(canReusePageContent(loaded, next, root))
    }

    @Test fun searchCategoryChangesResetThePageMotionAndScrollState() {
        val shows = NavigationMotionKey("搜索", "概览", null, null, "节目")
        val episodes = NavigationMotionKey("搜索", "概览", null, null, "单集")
        assertNotEquals(shows, episodes)
    }

    @Test fun sourceRectScalesAroundTheViewportCenter() {
        val source = Rect(100f, 1800f, 900f, 1900f)
        val scaled = scaleRectAboutCenter(source, .94f, Size(1000f, 2000f))
        assertEquals(124f, scaled.left, .001f)
        assertEquals(1752f, scaled.top, .001f)
        assertEquals(876f, scaled.right, .001f)
        assertEquals(1846f, scaled.bottom, .001f)
    }

    @Test fun coverGeometryStartsAtMiniCoverAndEndsAtMeasuredDestination() {
        val mini = Rect(40f, 1800f, 98f, 1858f)
        val full = Rect(100f, 300f, 900f, 1100f)
        val start = coverLayerGeometry(mini, full, 0f, 1f)
        assertEquals(mini.center.x, start.centerX, .001f)
        assertEquals(mini.center.y, start.centerY, .001f)
        assertEquals(mini.width, start.width, .001f)
        assertEquals(mini.height, start.height, .001f)

        val end = coverLayerGeometry(mini, full, 1f, .965f)
        assertEquals(full.center.x, end.centerX, .001f)
        assertEquals(full.center.y, end.centerY, .001f)
        assertEquals(full.width * .965f, end.width, .001f)
        assertEquals(full.height * .965f, end.height, .001f)
    }

    @Test fun playerContainerReachesTheFullViewportAtExpandedProgress() {
        val source = Rect(52f, 2428f, 1168f, 2591f)
        val viewport = Size(1220f, 2656f)
        assertEquals(source, playerContainerBounds(source, viewport, 0f))
        assertEquals(Rect(0f, 0f, 1220f, 2656f), playerContainerBounds(source, viewport, 1f))
    }

    @Test fun playerSurfaceMorphsFromTheMiniCapsuleToScreenCorners() {
        val destination = listOf(66f, 54f, 78f, 62f)

        assertEquals(listOf(81.5f, 81.5f, 81.5f, 81.5f), playerSurfaceCornerRadii(163f, destination, 0f))
        assertEquals(listOf(73.75f, 67.75f, 79.75f, 71.75f), playerSurfaceCornerRadii(163f, destination, .5f))
        assertEquals(destination, playerSurfaceCornerRadii(163f, destination, 1f))
    }

    @Test fun scaledPlayerSurfacePreservesRoundedGeometryAfterGpuTransform() {
        val source = Rect(52f, 2428f, 1168f, 2591f)
        val viewport = Size(1220f, 2656f)
        val destination = listOf(66f, 54f, 78f, 62f)
        val scaleX = viewport.width / source.width
        val scaleY = viewport.height / source.height
        val expanded = playerSurfaceScaledCornerRadii(
            163f,
            destination,
            1f,
            scaleX,
            scaleY
        )

        expanded.zip(destination).forEach { (actual, expected) ->
            assertEquals(expected, actual.x * scaleX, .001f)
            assertEquals(expected, actual.y * scaleY, .001f)
        }
    }

    @Test fun playerSpringsUseSubPixelTerminationThresholds() {
        val expand = MotionTokens.playerExpand() as SpringSpec<Float>
        val collapse = MotionTokens.playerCollapse() as SpringSpec<Float>
        val recover = MotionTokens.playerRecover() as SpringSpec<Float>
        assertEquals(.0001f, expand.visibilityThreshold ?: 0f, .0000001f)
        assertEquals(.0001f, collapse.visibilityThreshold ?: 0f, .0000001f)
        assertEquals(.0001f, recover.visibilityThreshold ?: 0f, .0000001f)
    }

    @Test fun nonSymmetricContentChoreographyAvoidsEarlyTextReveal() {
        assertEquals(1f, miniArtworkAlpha(0f), .001f)
        assertEquals(0f, miniArtworkAlpha(.06f), .001f)
        assertEquals(1f, miniControlAlpha(0f), .001f)
        assertEquals(0f, miniControlAlpha(.22f), .001f)
        assertEquals(0f, playerContentProgress(.45f), .001f)
        assertEquals(0f, playerContentProgress(.62f), .001f)
        assertEquals(1f, playerContentProgress(1f), .001f)
        assertEquals(0f, playerDepthProgress(0f), .001f)
        assertEquals(.5f, playerDepthProgress(.5f), .001f)
        assertEquals(1f, playerDepthProgress(1f), .001f)
        assertEquals(1f, playerGlassProgress(0f), .001f)
        assertEquals(.5f, playerGlassProgress(.3f), .001f)
        assertEquals(0f, playerGlassProgress(.6f), .001f)
        assertEquals(0f, playerGlassProgress(1f), .001f)
        assertEquals(0f, playerSurfaceTintAlpha(.3f), .001f)
        assertEquals(.5f, playerSurfaceTintAlpha(.6f), .001f)
        assertEquals(1f, playerSurfaceTintAlpha(.9f), .001f)
        assertEquals(1f, playerSurfaceTintAlpha(1f), .001f)
        assertEquals(1f, miniPlayerShellAlpha(0f), .001f)
        assertEquals(0f, miniPlayerShellAlpha(.035f), .001f)
        assertEquals(1f, playerDockRevealProgress(0f), .001f)
        assertEquals(.5f, playerDockRevealProgress(.21f), .001f)
        assertEquals(0f, playerDockRevealProgress(.42f), .001f)
        assertEquals(0f, playerDockRevealProgress(1f), .001f)
    }
}
