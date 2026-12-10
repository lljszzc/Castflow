package dev.podcast.nativeapp

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Test

class FullPlayerTest {
    @Test
    fun clockUsesHoursOnlyAtSixtyMinutesOrLonger() {
        assertEquals("59:59", clock(3_599_000))
        assertEquals("1:00:00", clock(3_600_000))
        assertEquals("1:01:01", clock(3_661_000))
        assertEquals("0:00", clock(-1))
    }

    @Test
    fun subtitleCoverGeometryMovesAndScalesWithoutAJump() {
        val hero = Rect(100f, 200f, 500f, 600f)
        val compact = Rect(24f, 80f, 140f, 196f)
        val halfway = lerpPlayerRect(hero, compact, .5f)
        assertEquals(62f, halfway.left)
        assertEquals(140f, halfway.top)
        assertEquals(320f, halfway.right)
        assertEquals(398f, halfway.bottom)
        assertEquals(compact, lerpPlayerRect(hero, compact, 2f))
    }
}
