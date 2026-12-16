package cc.ysocial.shared.api

import cc.ysocial.shared.contract.ProfileBadge
import cc.ysocial.shared.contract.ReportInput
import cc.ysocial.shared.contract.ReportReason
import cc.ysocial.shared.network.HttpClientFactory
import cc.ysocial.shared.network.RetryPolicy
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

class PresenceApiTest {
    private val requests = mutableListOf<String>()

    private fun client(answer: String) = HttpClientFactory.create(
        "https://api.example.com",
        MockEngine { request ->
            requests += "${request.method.value} ${request.url.encodedPath} ${request.body.toByteArray().decodeToString()}".trim()
            respond(answer, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        },
        RetryPolicy(baseDelayMs = 0),
    )

    @Test
    fun setsTheStatusAndSaysTheViewerIsHere() = runTest {
        val api = PresenceApi(client("""{"status": "dnd"}"""))
        assertEquals(PresenceStatus.DoNotDisturb, api.status())
        api.setStatus(PresenceStatus.Idle)
        api.seen(away = true)
        assertEquals(
            listOf("GET /api/presence", """PUT /api/presence {"status":"idle"}""", """POST /api/presence/seen {"away":true}"""),
            requests,
        )
    }

    @Test
    fun skipsStatusesItDoesNotKnow() = runTest {
        val api = PresenceApi(client("""{"statuses": {"a": "online", "b": "dancing"}}"""))
        assertEquals(mapOf("a" to PresenceStatus.Online), api.users(listOf("a", "b")))
    }

    @Test
    fun aReportedMessageComesAfterItsContext() = runTest {
        val api = ReportsApi(client("""{"status": "reported", "reference": "r"}"""))
        val target = ReportTarget.message("c", listOf(ReportedMessage("m1", "hi"), ReportedMessage("m2", "bad")))
        api.report(target, ReportInput(ReportReason.Harassment))
        assertEquals(
            """POST /api/reports {"reason":"harassment","details":"","target":{"type":"message","conversationId":"c","messageId":"m2","messages":[{"id":"m1","text":"hi"},{"id":"m2","text":"bad"}]}}""",
            requests.single(),
        )
    }

    @Test
    fun aProfileKeepsWhatItUnderstands() = runTest {
        val api = ProfilesApi(
            client(
                """{"profile": {"id": "u", "handle": "kit", "displayName": "Kit", "createdAt": "2026-01-01T00:00:00Z",
                "github": {"login": "kit", "contributionCount": null}, "domains": ["example.org"],
                "connections": [{"provider": "twitch", "username": "kit", "displayName": "Kit", "profileUrl": "https://www.twitch.tv/kit"},
                    {"provider": "someday", "username": "kit", "displayName": "Kit", "profileUrl": "https://example.org"}],
                "badges": [{"id": "1", "key": "og", "label": "OG", "icon": null, "tooltip": "", "rare": false},
                    {"id": "2", "key": "future", "label": "?", "icon": null, "tooltip": "", "rare": true}],
                "cosmetics": [{"year": 2026, "day": 3}]}, "isFollowing": false, "isFollowedBy": false}""",
            ),
        )
        val profile = api.card("kit").profile
        assertEquals("kit", profile.github?.login)
        assertEquals(listOf(ConnectionProvider.Twitch), profile.connections.map { it.provider })
        assertEquals(listOf(ProfileBadge.Key.Og), profile.badges.map { it.key })
        assertEquals(3, profile.cosmetics.single().day)
    }
}
