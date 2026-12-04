package dev.podcast.nativeapp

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
}
