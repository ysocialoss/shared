package cc.ysocial.shared.api

import cc.ysocial.shared.contract.ChangelogCategory
import cc.ysocial.shared.contract.ChangelogPage
import cc.ysocial.shared.network.HttpClientFactory
import cc.ysocial.shared.network.RetryPolicy
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class ChangelogApiTest {

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    private fun api(handler: MockRequestHandler) = ChangelogApi(
        HttpClientFactory.create("https://api.example.com", MockEngine(handler), RetryPolicy(baseDelayMs = 0)),
    )

    private fun entry(id: String, category: String, body: String = "") =
        """{"id": "$id", "app": "web", "category": "$category", "title": "Title $id", "body": "$body",
            "publishedAt": null, "createdAt": "2026-12-01T10:00:00.000Z", "releaseId": "r", "releaseTag": "t"}"""

    private val pageJson = """
        {"upcoming": [],
         "releases": [
           {"id": "r2", "app": "web", "tag": "release-2", "createdAt": "2026-12-05T23:26:00.236Z",
            "entries": [${entry("e1", "fixed")}, ${entry("e2", "new", "First line\\n\\n  Second line ")},
                        ${entry("e3", "sparkly")}, ${entry("e4", "new")}]},
           {"id": "r1", "app": "web", "tag": "release-1", "createdAt": "2026-11-27T16:51:18.239Z",
            "entries": [${entry("e5", "improved")}]},
           {"id": "broken", "app": "web", "tag": "x", "createdAt": "yesterday", "entries": []}
         ],
         "nextCursor": "2026-11-27T16:51:18.239Z"}
    """

    private suspend fun samplePage(): ChangelogPage = api { respond(pageJson, HttpStatusCode.OK, jsonHeaders) }.page()

    @Test
    fun pageDecodesReleasesAndDropsWhatItCannotRead() = runTest {
        val api = api { request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("https://api.example.com/api/changelog?before=2026-11-27T16%3A51%3A18.239Z", request.url.toString())
            respond(pageJson, HttpStatusCode.OK, jsonHeaders)
        }
        val page = api.page(before = "2026-11-27T16:51:18.239Z")
        assertEquals(listOf("r2", "r1"), page.releases.map { it.id })
        // The unknown "sparkly" category is left out, not the whole release.
        assertEquals(listOf("e1", "e2", "e4"), page.releases[0].entries.map { it.id })
        assertEquals("2026-11-27T16:51:18.239Z", page.nextCursor)
    }

    @Test
    fun groupsFollowCategoryOrderAndBodiesSplitIntoPoints() = runTest {
        val release = samplePage().releases[0]
        assertEquals(listOf(ChangelogCategory.New, ChangelogCategory.Fixed), release.groups.map { it.category })
        assertEquals(listOf("e2", "e4"), release.groups[0].entries.map { it.id })
        assertEquals(listOf("First line", "Second line"), release.entries.first { it.id == "e2" }.points)
        assertEquals(emptyList(), release.entries.first { it.id == "e1" }.points)
    }

    @Test
    fun whatsNewShowsReleasesSinceLastConfirmedOrTheLatest() = runTest {
        val page = samplePage()
        val r1 = page.releases[1].createdAtMillis
        val r2 = page.releases[0].createdAtMillis
        assertEquals(listOf("r2"), page.whatsNewSince(null).map { it.id })
        assertEquals(listOf("r2", "r1"), page.whatsNewSince(r1 - 1).map { it.id })
        assertEquals(listOf("r2"), page.whatsNewSince(r1).map { it.id })
        // Nothing newer: the latest is still shown, so the popup is never empty.
        assertEquals(listOf("r2"), page.whatsNewSince(r2).map { it.id })
        assertEquals(r2, page.newestMillis)
        assertNull(ChangelogPage().newestMillis)
        assertEquals(emptyList(), ChangelogPage().whatsNewSince(null))
    }

    @Test
    fun plusAddsOlderReleasesWithoutDuplicates() = runTest {
        val page = samplePage()
        val older = ChangelogPage(releases = listOf(page.releases[1]), nextCursor = null)
        val merged = page.plus(older)
        assertEquals(listOf("r2", "r1"), merged.releases.map { it.id })
        assertNull(merged.nextCursor)
    }

    @Test
    fun unseenAndMarkSeen() = runTest {
        val requests = mutableListOf<String>()
        val api = api { request ->
            requests += "${request.method.value} ${request.url.encodedPath}"
            if (request.method == HttpMethod.Put) respond("", HttpStatusCode.NoContent)
            else respond("""{"unseen": true}""", HttpStatusCode.OK, jsonHeaders)
        }
        assertTrue(api.unseen())
        api.markSeen()
        assertEquals(listOf("GET /api/changelog/unseen", "PUT /api/changelog/seen"), requests)
        assertFalse(api { respond("{}", HttpStatusCode.OK, jsonHeaders) }.unseen())
    }
}
