package dev.podcast.nativeapp
import org.junit.Test
import org.junit.Assert.*
class EditorialPolicyTest {
    @Test fun traditionalAndSimplifiedHeadingsMerge() {
        val result = uniqueEditorialSections(listOf(EditorialSection("a","热门节目",emptyList()),EditorialSection("b","熱門節目",emptyList()),EditorialSection("c","新单集",emptyList())))
        assertEquals(listOf("热门节目","新单集"),result.map { it.title })
    }
    @Test fun discoveryKeepsOfficialRankAndUsesEditorialFallbackOnlyForMissingCharts() {
        fun episode(id: String) = PodcastItem(id, "podcast-episodes", id, "", "", "", "", 0)
        val previews = DiscoveryChart.entries.map { EditorialSection(it.shelfId, it.title, emptyList()) }.toMutableList()
        previews[0] = previews[0].copy(items = listOf(episode("2"), episode("1")))
        val editorial = listOf(EditorialSection("a", "熱門節目排行", listOf(episode("3"))),
            EditorialSection("b", "熱門單集排行", listOf(episode("4"))), EditorialSection("c", "其他", emptyList()))
        val merged = mergeDiscovery(previews, editorial)
        assertEquals(listOf("chart-shows", "chart-episodes", "chart-subscribers", "c"), merged.map { it.id })
        assertEquals(listOf("2", "1"), merged[0].items.map { it.id })
        assertEquals("4", merged[1].items.single().id)
    }
    @Test fun differentEditorialSectionsRemainSeparate() {
        assertEquals(2,uniqueEditorialSections(listOf(EditorialSection("a","最近播放",emptyList()),EditorialSection("b","继续播放",emptyList()))).size)
    }
    @Test fun categoryHeadsNormalizeAllTraditionalCharactersUsedByLabels() {
        val pairs = mapOf(
            "兒童與家庭" to "儿童与家庭",
            "創業" to "创业",
            "宗教與靈修" to "宗教与灵修",
            "小說" to "小说",
            "感情關係" to "感情关系",
            "書籍" to "书籍",
            "氣候" to "气候",
            "真實犯罪" to "真实犯罪",
            "紀錄片" to "纪录片",
            "語言學習" to "语言学习",
            "超自然奇談" to "超自然奇谈",
            "音樂" to "音乐",
            "體育" to "体育"
        )
        pairs.forEach { (traditional, simplified) ->
            assertEquals(simplified, editorialTitle(traditional))
        }
    }
}
