package dev.podcast.nativeapp

import org.junit.Assert.assertEquals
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

    @Test fun searchFieldMorphProgressTracksScrollDirectly() {
        assertEquals(0f, searchFieldMorphProgress(0, 0, 120f), .001f)
        assertEquals(.5f, searchFieldMorphProgress(0, 60, 120f), .001f)
        assertEquals(1f, searchFieldMorphProgress(0, 120, 120f), .001f)
        assertEquals(1f, searchFieldMorphProgress(1, 0, 120f), .001f)
        assertEquals(0f, searchFieldMorphProgress(0, 400, 0f), .001f)
    }

    @Test fun searchFieldHorizontalClearanceLeadsVerticalMorph() {
        assertEquals(0f, searchFieldHorizontalProgress(0f), .001f)
        assertTrue(searchFieldHorizontalProgress(.14f) in .45f..0.55f)
        assertEquals(1f, searchFieldHorizontalProgress(.28f), .001f)
        assertEquals(1f, searchFieldHorizontalProgress(1f), .001f)
    }

    @Test fun searchCategorySwitchCarriesClampedHeaderOffsetForSameQuery() {
        assertEquals(84, searchCategoryInitialScrollOffset("abc", "abc", 84, 160f))
        assertEquals(160, searchCategoryInitialScrollOffset("abc", "abc", 500, 160f))
        assertEquals(0, searchCategoryInitialScrollOffset("abc", "abcd", 84, 160f))
        assertEquals(0, searchCategoryInitialScrollOffset("", "", 84, 160f))
    }
}
