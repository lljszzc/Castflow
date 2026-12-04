package dev.podcast.nativeapp
import org.junit.Test
import org.junit.Assert.*
class PlayerGesturePolicyTest {
    @Test fun predictiveBackFollowsReversalsFromAPartlyExpandedPlayer() {
        val offsets = listOf(0f, .75f, .25f, 0f, 1f).map { PlayerGesturePolicy.backOffset(200f, 1000f, it) }
        assertEquals(listOf(200f, 392f, 264f, 200f, 456f), offsets)
    }
    @Test fun shortSlowPullReturnsToExpandedPlayer() { assertFalse(PlayerGesturePolicy.dismiss(140f,2000f,100f)) }
    @Test fun deliberatePullClosesEvenWithoutVelocity() { assertTrue(PlayerGesturePolicy.dismiss(500f,2000f,0f)) }
    @Test fun fastFlickCanCloseBeforeDistanceThreshold() { assertTrue(PlayerGesturePolicy.dismiss(150f,2000f,1800f)) }
    @Test fun UpwardOrInvalidInputDoesNotClose() {
        assertFalse(PlayerGesturePolicy.dismiss(-300f,2000f,-2000f))
        assertFalse(PlayerGesturePolicy.dismiss(Float.NaN,2000f,500f))
        assertFalse(PlayerGesturePolicy.dismiss(100f,0f,2000f))
    }
    @Test fun dragMapsOneToOneUntilItReachesTheMiniGeometry() {
        assertEquals(.8f, PlayerGesturePolicy.progressForDrag(1f, 500f, 2500f), .0001f)
        assertEquals(.2f, PlayerGesturePolicy.progressForDrag(.6f, 1000f, 2500f), .0001f)
        assertTrue(PlayerGesturePolicy.progressForDrag(1f, -100f, 2500f) > 1f)
        assertTrue(PlayerGesturePolicy.progressForDrag(.1f, 1000f, 2500f) < 0f)
    }
    @Test fun releaseUsesDistanceOrInheritedDownwardVelocity() {
        assertTrue(PlayerGesturePolicy.releaseToCollapsed(.8f, 0f))
        assertFalse(PlayerGesturePolicy.releaseToCollapsed(.9f, -.2f))
        assertTrue(PlayerGesturePolicy.releaseToCollapsed(.9f, -.8f))
        assertFalse(PlayerGesturePolicy.releaseToCollapsed(.97f, -2f))
    }
    @Test fun verticalVelocityIsConvertedToProgressVelocity() {
        assertEquals(-.6f, PlayerGesturePolicy.progressVelocity(1500f, 2500f), .0001f)
        assertEquals(0f, PlayerGesturePolicy.progressVelocity(1500f, 0f), .0001f)
        assertTrue(PlayerGesturePolicy.backProgress(1f) < .3f)
    }
}
