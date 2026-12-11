package cc.ysocial.shared.api

import cc.ysocial.shared.contract.ChangelogCategory
import cc.ysocial.shared.network.ApiError
import cc.ysocial.shared.network.HttpClientFactory
import cc.ysocial.shared.network.RetryPolicy
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

class BuildChangelogApiTest {

    // raw.githubusercontent.com serves JSON as text/plain.
    private val textHeaders = headersOf(HttpHeaders.ContentType, "text/plain; charset=utf-8")

    private fun api(handler: MockRequestHandler) = BuildChangelogApi(
        HttpClientFactory.create("https://raw.example.com", MockEngine(handler), RetryPolicy(baseDelayMs = 0)),
        "https://raw.example.com/releases/main/changelog.json",
    )

    private val file = """
        {"unreleased": [{"category": "new", "title": "Coming"}],
         "releases": [
           {"versionCode": 30, "versionName": "0.1.30", "date": "2026-12-01T10:00:00Z",
            "entries": [{"category": "fixed", "title": "Crash on start"}]},
           {"versionCode": 34, "versionName": "0.1.34", "date": "2026-12-11T10:00:00Z",
            "entries": [{"category": "fixed", "title": "B"}, {"category": "sparkly", "title": "?"},
                        {"category": "new", "title": "What's new", "body": "Popup\nThanks"}]},
           {"versionCode": 32, "versionName": "0.1.32", "date": "2026-12-05T10:00:00Z",
            "entries": [{"category": "improved", "title": "Faster"}]},
           {"versionCode": 33, "versionName": "0.1.33", "date": "not a date", "entries": []}
         ]}
    """

    private suspend fun changelog() = api { respond(file, HttpStatusCode.OK, textHeaders) }.fetch(nowMillis = 0)

    @Test
    fun fetchReadsTextPlainAndBustsTheCachePerMinute() = runTest {
        val api = api { request ->
            assertEquals("https://raw.example.com/releases/main/changelog.json?t=2", request.url.toString())
            assertNull(request.headers[HttpHeaders.Authorization])
            respond(file, HttpStatusCode.OK, textHeaders)
        }
        val changelog = api.fetch(nowMillis = 150_000)
        assertEquals(listOf("Coming"), changelog.unreleased.map { it.title })
        // The release with a bad date is dropped, the unknown category too.
        assertEquals(listOf(30, 34, 32), changelog.releases.map { it.versionCode })
        val release = changelog.releases[1].toRelease()
        assertEquals("0.1.34", release.tag)
        assertEquals(listOf(ChangelogCategory.New, ChangelogCategory.Fixed), release.groups.map { it.category })
        assertEquals(listOf("Popup", "Thanks"), release.entries.last().points)
    }

    @Test
    fun whatsNewIsWhatCameSinceTheAcknowledgedBuild() = runTest {
        val changelog = changelog()
        assertEquals(listOf("0.1.34", "0.1.32"), changelog.whatsNew(acknowledgedVersionCode = 31, installedVersionCode = 34).map { it.tag })
        // Builds newer than the installed one aren't shown yet.
        assertEquals(listOf("0.1.32"), changelog.whatsNew(acknowledgedVersionCode = 30, installedVersionCode = 33).map { it.tag })
        // Nothing acknowledged yet: the installed build's release.
        assertEquals(listOf("0.1.34"), changelog.whatsNew(acknowledgedVersionCode = null, installedVersionCode = 34).map { it.tag })
        // Nothing new since: still the latest installed one.
        assertEquals(listOf("0.1.34"), changelog.whatsNew(acknowledgedVersionCode = 34, installedVersionCode = 34).map { it.tag })
        assertEquals(emptyList(), changelog.whatsNew(acknowledgedVersionCode = null, installedVersionCode = 10))
        assertEquals(listOf("0.1.32", "0.1.30"), changelog.toPage(installedVersionCode = 33).releases.map { it.tag })
    }

    @Test
    fun aBrokenFileIsAnUnexpectedResponse() = runTest {
        val error = assertFailsWith<ApiError> { api { respond("<html>", HttpStatusCode.OK, textHeaders) }.fetch(0) }
        assertEquals(ApiError.UNEXPECTED_RESPONSE, error.code)
        assertEquals(404, assertFailsWith<ApiError> { api { respond("404: Not Found", HttpStatusCode.NotFound, textHeaders) }.fetch(0) }.status)
    }
}
