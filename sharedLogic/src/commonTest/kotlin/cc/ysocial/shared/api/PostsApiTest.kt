package cc.ysocial.shared.api

import cc.ysocial.shared.contract.LikeState
import cc.ysocial.shared.contract.RepostState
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
import kotlinx.coroutines.test.runTest

class PostsApiTest {

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    private fun api(handler: MockRequestHandler) = PostsApi(
        HttpClientFactory.create("https://api.example.com", MockEngine(handler), RetryPolicy(baseDelayMs = 0)),
    )

    @Test
    fun likeAndRepostUseTheirMethodsAndReturnTheNewState() = runTest {
        val calls = mutableListOf<String>()
        val api = api { request ->
            calls += "${request.method.value} ${request.url.encodedPath} ${request.body.toByteArray().decodeToString()}"
            val body = when (request.url.encodedPath.substringAfterLast('/')) {
                "like" -> """{"likes": ${if (request.method == HttpMethod.Put) 3 else 2}, "liked": ${request.method == HttpMethod.Put}}"""
                else -> """{"reposts": 1, "reposted": true, "repostAudience": "public"}"""
            }
            respond(body, HttpStatusCode.OK, jsonHeaders)
        }

        assertEquals(LikeState(3, true), api.like("p1"))
        assertEquals(LikeState(2, false), api.unlike("p1"))
        assertEquals(RepostState(1, true), api.repost("p1"))
        assertEquals(
            listOf(
                "PUT /api/posts/p1/like ",
                "DELETE /api/posts/p1/like ",
                """PUT /api/posts/p1/repost {"audience":"public"}""",
            ),
            calls,
        )
    }

    @Test
    fun replySendsTextAndReturnsThePost() = runTest {
        val api = api { request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/posts/p1/replies", request.url.encodedPath)
            assertEquals("""{"content":"Hi there","clientId":"c1"}""", request.body.toByteArray().decodeToString())
            respond(
                """{"post": {"id": "r1", "parentId": "p1", "content": "Hi there", "createdAt": "2026-12-07T18:00:00.000Z",
                    "author": {"id": "u1", "handle": "ytest", "displayName": "ytest", "avatarUrl": null}},
                    "serverNow": "2026-12-07T18:00:00.000Z"}""",
                HttpStatusCode.Created,
                jsonHeaders,
            )
        }
        val reply = api.reply("p1", "Hi there", clientId = "c1")
        assertEquals("r1", reply.id)
        assertEquals("p1", reply.parentId)
    }

    @Test
    fun statesAsksForTheIdsAndSplitsHiddenOnes() = runTest {
        val api = api { request ->
            assertEquals("https://api.example.com/api/posts/states?ids=p1%2Cp2", request.url.toString())
            respond(
                """{"viewerId": null, "posts": [{"id": "p1", "content": "Edited", "createdAt": "2026-12-07T18:00:00.000Z", "likes": 5,
                    "author": {"id": "u1", "handle": "ytest", "displayName": "ytest", "avatarUrl": null}}],
                    "hiddenIds": ["p2"]}""",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }
        val states = api.states(listOf("p1", "p2"))
        assertEquals(5, states.posts.single().likes)
        assertEquals(listOf("p2"), states.hiddenIds)
    }

    @Test
    fun threadReadsAncestorsAndReplies() = runTest {
        val author = """"author": {"id": "u1", "handle": "ytest", "displayName": "ytest", "avatarUrl": null}"""
        val api = api { request ->
            assertEquals("https://api.example.com/api/posts/p2/thread", request.url.toString())
            respond(
                """{"post": {"id": "p2", "content": "Middle", "createdAt": "2026-12-07T18:00:00.000Z", "parentId": "p1", $author},
                    "ancestors": [{"id": "p1", "content": "Root", "createdAt": "2026-12-07T17:00:00.000Z", $author}],
                    "replies": [{"id": "p3", "content": "Reply", "createdAt": "2026-12-07T19:00:00.000Z", "parentId": "p2", $author}, {"broken": true}],
                    "truncated": false, "serverNow": "2026-12-07T19:00:00.000Z"}""",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }
        val thread = api.thread("p2")
        assertEquals("p1", thread.ancestors.single().id)
        assertEquals("p2", thread.replies.single().parentId)
    }

    @Test
    fun writesAreNotRetried() = runTest {
        var attempts = 0
        val api = api {
            attempts++
            respond("""{"error": "temporarily_unavailable"}""", HttpStatusCode.ServiceUnavailable, jsonHeaders)
        }
        assertEquals(503, assertFailsWith<ApiError> { api.like("p1") }.status)
        assertEquals(1, attempts)
    }
}
