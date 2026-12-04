package dev.podcast.nativeapp

import org.junit.Assert.assertTrue
import org.junit.Test

class PageMemoryTest {
    @Test
    fun accountChangeAndSignOutClearVisiblePagesAndScrollPositions() {
        val item = PodcastItem("1", "podcasts", "Show", "Author", "", "", "", 0)
        PageMemory.pages["en-US/主页/概览//"] =
            CachedPage(listOf(item), emptyList(), emptyList(), "", emptyList(), time = 0)
        PageMemory.positions["en-US/主页/概览//"] = 1 to 2

        PageMemory.validate("test-account-a")
        PageMemory.pages["en-US/主页/概览//"] =
            CachedPage(listOf(item), emptyList(), emptyList(), "", emptyList(), time = 0)
        PageMemory.validate("test-account-b")

        assertTrue(PageMemory.pages.isEmpty())
        assertTrue(PageMemory.positions.isEmpty())

        PageMemory.pages["en-US/主页/概览//"] =
            CachedPage(listOf(item), emptyList(), emptyList(), "", emptyList(), time = 0)
        PageMemory.clear()
        assertTrue(PageMemory.pages.isEmpty())
    }
}
