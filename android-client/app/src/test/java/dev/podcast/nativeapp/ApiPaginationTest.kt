package dev.podcast.nativeapp

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking

class ApiPaginationTest {
    private fun decode(api: Api, source: String): PageResult<PodcastItem> {
        val method = Api::class.java.getDeclaredMethod("resultsPage",JSONObject::class.java)
        method.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        return method.invoke(api,JSONObject(source)) as PageResult<PodcastItem>
    }
    @Test fun chartsUseNestedCursorAndResourceData() {
        val api = Api(userToken = { null })
        val page = decode(api,"""{"results":{"podcasts":[{"data":[{"id":"123","type":"podcasts","attributes":{"name":"A"}}],"next":"/v1/catalog/cn/charts?offset=30"}]}}""")
        assertEquals("123",page.items.single().id)
        assertEquals(listOf("/v1/catalog/cn/charts?offset=30"),page.cursors)
    }
    @Test fun searchRetainsBothIndependentResourceCursors() {
        val api = Api(userToken = { null })
        val page = decode(api,"""{"results":{"podcasts":{"data":[{"id":"1","type":"podcasts"}],"next":"/v1/catalog/cn/search?types=podcasts&offset=20"},"podcast-episodes":{"data":[{"id":"2","type":"podcast-episodes"}],"next":"/v1/catalog/cn/search?types=podcast-episodes&offset=20"}}}""")
        assertEquals(setOf("1","2"), page.items.map { it.id }.toSet())
        assertEquals(2,page.cursors.size)
    }
    @Test fun accountEmptyListDoesNotInventContentOrPagination() {
        val api = Api(userToken = { null })
        val page = decode(api,"""{"data":[]}""")
        assertTrue(page.items.isEmpty())
        assertTrue(page.cursors.isEmpty())
    }
    @Test fun pageResultsDoNotShareCursorsBetweenQueries() {
        val api = Api(userToken = { null })
        val first = decode(api,"""{"results":{"podcasts":{"data":[],"next":"/v1/catalog/cn/search?a=1"}}}""")
        val second = decode(api,"""{"results":{"podcast-episodes":{"data":[],"next":"/v1/catalog/cn/search?b=2"}}}""")
        assertEquals(listOf("/v1/catalog/cn/search?a=1"),first.cursors)
        assertEquals(listOf("/v1/catalog/cn/search?b=2"),second.cursors)
    }
    @Test fun itemParsesShowRelationshipAndEpisodeAudio() {
        val item = JSONObject(
            """{"id":"12","type":"podcast-episodes","attributes":{"name":"Episode","artistName":"Author","assetUrl":"https://example.test/audio.mp3","durationInMilliseconds":42000},"relationships":{"podcasts":{"data":{"id":"34","type":"podcasts"}}}}"""
        ).item()
        assertEquals("34",item.showId)
        assertEquals("https://example.test/audio.mp3",item.audio)
        assertEquals(42000,item.duration)
    }
    @Test fun concurrentUnauthorizedResponsesRefreshBearerOnce() = runBlocking {
        val loads = AtomicInteger()
        val api = Api(
            userToken = { null },
            bearerLoader = {
                Thread.sleep(30)
                loads.incrementAndGet()
                "constructed-test-bearer"
            }
        )
        val field = Api::class.java.getDeclaredField("bearer").apply { isAccessible = true }
        field.set(api, "failed-test-bearer")
        coroutineScope {
            (1..12).map {
                async { api.refreshBearerIfNeeded("failed-test-bearer") }
            }.awaitAll()
        }
        assertEquals(1, loads.get())
        assertEquals("constructed-test-bearer", field.get(api))
    }
}
