package cc.ysocial.shared.api

import cc.ysocial.shared.contract.FeedClient
import cc.ysocial.shared.contract.FeedEvent
import cc.ysocial.shared.contract.FeedEventBatch
import cc.ysocial.shared.contract.FeedEventType
import cc.ysocial.shared.contract.FeedPreferences
import cc.ysocial.shared.contract.FeedSurface
import cc.ysocial.shared.network.ApiError
import cc.ysocial.shared.network.HttpClientFactory
import cc.ysocial.shared.network.RetryPolicy
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

class FeedApiTest {

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    private fun api(handler: MockRequestHandler) = FeedApi(
        HttpClientFactory.create("https://api.example.com", MockEngine(handler), RetryPolicy(baseDelayMs = 0)),
    )

    private fun post(id: String, createdAt: String = "2026-12-07T13:42:38.408Z") = """
        {"id": "$id", "content": "Post $id", "createdAt": "$createdAt", "likes": 1, "replies": 0, "reposts": 1,
         "author": {"id": "u1", "handle": "ytest", "displayName": "ytest", "avatarUrl": null}}
    """

    @Test
    fun latestPagesWithTheCursorAndKeepsRepostContext() = runTest {
        val urls = mutableListOf<String>()
        val api = api { request ->
            urls += request.url.toString()
            val first = request.url.parameters["cursor"] == null
            respond(
                if (first) {
                    """{"posts": [${post("p1")}, ${post("broken", "soon")}, ${post("p2")}],
                        "repostedBy": {"p2": {"by": {"id": "u2", "handle": "moth", "displayName": "moh", "avatarUrl": null},
                                              "audience": "public", "others": 2}},
                        "nextCursor": "abc=", "serverNow": "2026-12-07T16:00:00.000Z"}"""
                } else {
                    """{"posts": [${post("p3")}], "repostedBy": {}, "nextCursor": null}"""
                },
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }

        val first = api.latest()
        assertEquals(listOf("p1", "p2"), first.posts.map { it.id })
        assertEquals("moth", first.repostedBy.getValue("p2").by.handle)
        assertEquals(2, first.repostedBy.getValue("p2").others)
        assertEquals("abc=", first.nextCursor)

        val second = api.latest(first.nextCursor)
        assertEquals(listOf("p3"), second.posts.map { it.id })
        assertNull(second.nextCursor)
        assertEquals(
            listOf("https://api.example.com/api/posts", "https://api.example.com/api/posts?cursor=abc%3D"),
            urls,
        )
    }

    @Test
    fun followingNeedsAnApprovedAccount() = runTest {
        val api = api { request ->
            assertEquals("https://api.example.com/api/feed/following", request.url.toString())
            respond("""{"error": "approval_required"}""", HttpStatusCode.Forbidden, jsonHeaders)
        }
        assertEquals("approval_required", assertFailsWith<ApiError> { api.following() }.code)
    }

    @Test
    fun followingRestoresFromAnAnchorAndReadsServerNow() = runTest {
        val api = api { request ->
            assertEquals("https://api.example.com/api/feed/following?anchor=p9", request.url.toString())
            respond(
                """{"posts": [${post("p1")}], "repostedBy": {}, "nextCursor": null, "serverNow": "2026-12-07T16:00:00.000Z"}""",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }
        val page = api.following(anchor = "p9")
        assertEquals(listOf("p1"), page.posts.map { it.id })
        assertEquals("2026-12-07T16:00:00.000Z", page.serverNow)
    }

    @Test
    fun readsPreferences() = runTest {
        val api = api { request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("https://api.example.com/api/feed/preferences", request.url.toString())
            respond("""{"personalize": false, "chosen": false}""", HttpStatusCode.OK, jsonHeaders)
        }
        assertEquals(FeedPreferences(personalize = false, chosen = false), api.preferences())
    }

    @Test
    fun turningPersonalizationOffReportsTheDeletedEvents() = runTest {
        val api = api { request ->
            assertEquals(HttpMethod.Patch, request.method)
            assertEquals("https://api.example.com/api/feed/preferences", request.url.toString())
            assertEquals("""{"personalize":false}""", request.body.toByteArray().decodeToString())
            respond("""{"personalize": false, "chosen": true, "cleared": 12}""", HttpStatusCode.OK, jsonHeaders)
        }
        assertEquals(FeedPreferences(personalize = false, chosen = true, cleared = 12), api.setPersonalize(false))
    }

    @Test
    fun setPersonalizeIsNotRetried() = runTest {
        var calls = 0
        val api = api {
            calls++
            respond("""{"error": "unavailable"}""", HttpStatusCode.ServiceUnavailable, jsonHeaders)
        }
        assertFailsWith<ApiError> { api.setPersonalize(true) }
        assertEquals(1, calls)
    }

    @Test
    fun resetReturnsTheDeletedCount() = runTest {
        val api = api { request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("https://api.example.com/api/feed/reset", request.url.toString())
            respond("""{"cleared": 3}""", HttpStatusCode.OK, jsonHeaders)
        }
        assertEquals(3, api.resetActivity())
    }

    @Test
    fun sendsEventsInTheApisShapeWithoutNulls() = runTest {
        val api = api { request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("https://api.example.com/api/feed/events", request.url.toString())
            assertEquals(
                """{"sessionId":"$SESSION","events":[""" +
                    """{"type":"dwell","postId":"p1","surface":"for_you","position":3,"seq":0,"value":1200,"at":"$AT"},""" +
                    """{"type":"topic_open","surface":"search","seq":1,"detail":"kotlin","at":"$AT"}],""" +
                    """"client":"mobile"}""",
                request.body.toByteArray().decodeToString(),
            )
            respond("", HttpStatusCode.NoContent)
        }
        api.sendEvents(
            FeedEventBatch(
                SESSION,
                listOf(
                    FeedEvent(FeedEventType.DWELL, "p1", FeedSurface.FOR_YOU, position = 3, seq = 0, value = 1200, at = AT),
                    FeedEvent(FeedEventType.TOPIC_OPEN, surface = FeedSurface.SEARCH, seq = 1, detail = "kotlin", at = AT),
                ),
                FeedClient.MOBILE,
            ),
        )
    }

    @Test
    fun eventsTheApiWouldRefuseFailWhenBuilt() {
        fun event(type: FeedEventType, postId: String? = "p1", value: Int? = null, detail: String? = null) =
            FeedEvent(type, postId, FeedSurface.LATEST, seq = 0, value = value, detail = detail, at = AT)

        assertFailsWith<IllegalArgumentException> { event(FeedEventType.OPEN, postId = null) }
        assertFailsWith<IllegalArgumentException> { event(FeedEventType.DWELL) }
        assertFailsWith<IllegalArgumentException> { event(FeedEventType.DWELL, value = 3_600_001) }
        assertFailsWith<IllegalArgumentException> { event(FeedEventType.LINK_OPEN, detail = "https://example.com") }
        assertFailsWith<IllegalArgumentException> { event(FeedEventType.TOPIC_OPEN, postId = null) }
        assertFailsWith<IllegalArgumentException> { event(FeedEventType.SHARE, detail = "x") }
        assertFailsWith<IllegalArgumentException> { FeedEventBatch(SESSION, emptyList()) }
        assertFailsWith<IllegalArgumentException> {
            FeedEventBatch(SESSION, List(FeedEventBatch.MAX_EVENTS + 1) { event(FeedEventType.OPEN) })
        }
        event(FeedEventType.LINK_OPEN, detail = "docs.example.com")
        event(FeedEventType.TOPIC_OPEN, postId = null, detail = "kotlin")
    }

    private companion object {
        const val SESSION = "0c6f3c2e-4c1e-4b8a-9a55-5d2f0d6f1a10"
        const val AT = "2026-12-08T10:00:00Z"
    }
}
