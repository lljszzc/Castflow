package dev.podcast.nativeapp

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchMorphTest {
    @Test fun searchFieldCollapsesOnlyAfterTheTitleLeavesTheViewport() {
        assertFalse(searchFieldCollapsed(0, 47, 48f))
        assertTrue(searchFieldCollapsed(0, 48, 48f))
        assertTrue(searchFieldCollapsed(1, 0, 48f))
    }

    @Test fun searchFieldWaitsForAMeasuredTitleBeforeCollapsing() {
        assertFalse(searchFieldCollapsed(0, 400, 0f))
    }
}
