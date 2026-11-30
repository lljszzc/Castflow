package dev.podcast.nativeapp

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

class GlassMenuTest {
    @Test fun menuAlignsBelowAndRightOfTheAnchor() {
        assertEquals(
            IntOffset(660, 164),
            glassMenuPosition(
                anchor = IntRect(900, 80, 980, 136),
                popupSize = IntSize(320, 360),
                windowSize = IntSize(1080, 2400),
                margin = 16,
                gap = 28
            )
        )
    }

    @Test fun menuClampsInsideWindowAndMovesAboveOverflowingAnchor() {
        assertEquals(
            IntOffset(620, 1324),
            glassMenuPosition(
                anchor = IntRect(900, 1820, 980, 1876),
                popupSize = IntSize(360, 700),
                windowSize = IntSize(1080, 2040),
                margin = 16,
                gap = 24
            )
        )
    }
}
