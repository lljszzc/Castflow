package dev.podcast.nativeapp

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Test

class ShelfLayoutTest {
    @Test
    fun commonPhoneWidthsRevealPartOfTheThirdShelfCard() {
        listOf(316.dp, 331.dp, 350.dp, 368.dp).forEach { available ->
            val card = shelfCardWidth(available)
            val visible = visibleThirdCardWidth(available)
            assertTrue("card width should shrink below 155dp at $available", card.value < 155f)
            assertTrue("third card should reveal at least 28dp at $available", visible.value >= 28f)
            assertTrue("third card should leave at least a quarter visible at $available", visible.value / card.value >= .24f)
        }
    }

    @Test
    fun veryNarrowLayoutStillKeepsAUsefulThirdCardPeek() {
        val available = 270.dp
        assertTrue(visibleThirdCardWidth(available).value >= 22f)
    }
}
