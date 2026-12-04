package dev.podcast.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Test
import org.json.JSONObject

class ApiRoutesTest {
    @Test fun editorialGroupingAddsRequiredWebContext() {
        assertEquals(
            "/v1/editorial/cn/groupings/193394?platform=web&l=zh-Hans-CN",
            withEditorialWebContext("/v1/editorial/cn/groupings/193394", "zh-Hans-CN")
        )
    }

    @Test fun editorialRoutePreservesExistingQueryAndAvoidsDuplicates() {
        assertEquals(
            "/v1/editorial/cn/multirooms/6752873127?platform=web&l=en-US",
            withEditorialWebContext("/v1/editorial/cn/multirooms/6752873127?platform=web", "en-US")
        )
        assertEquals(
            "/v1/editorial/cn/groupings/193394?platform=web&l=zh-Hans-CN",
            withEditorialWebContext("/v1/editorial/cn/groupings/193394?platform=web&l=zh-Hans-CN", "zh-Hans-CN")
        )
    }

    @Test fun catalogRouteRemainsUnchanged() {
        val route = "/v1/catalog/cn/charts?chart=top&genre=1303&types=podcasts&limit=30"
        assertEquals(route, withEditorialWebContext(route, "zh-Hans-CN"))
    }

    @Test fun browseCategoryParsingPreservesRouteAndLocalizesHeading() {
        val payload = JSONObject(
            """{"data":{"id":"group-1","attributes":{"link":{"label":"紀錄片","url":"https://podcasts.apple.com/cn/viewGrouping?id=193394"}}}}"""
        )
        val category = parseBrowseCategories(payload, "cn", "zh-Hans-CN").single()
        assertEquals("紀錄片", category.title)
        assertEquals("/v1/editorial/cn/groupings/193394?platform=web&l=zh-Hans-CN", category.route)
    }

    @Test fun editorialParsingCollectsSectionsAndDeduplicatesTraditionalTitles() {
        val payload = JSONObject(
            """{"data":[{"id":"a","attributes":{"name":"新單集"},"relationships":{"contents":{"data":[{"id":"1","type":"podcast-episodes","attributes":{"name":"Episode"}}]}}},{"id":"b","attributes":{"name":"新单集"},"relationships":{"contents":{"data":[{"id":"2","type":"podcast-episodes","attributes":{"name":"Second"}}]}}}]}"""
        )
        val section = parseEditorialSections(payload).single()
        assertEquals("新单集", section.title)
        assertEquals(setOf("1", "2"), section.items.map { it.id }.toSet())
    }
}
