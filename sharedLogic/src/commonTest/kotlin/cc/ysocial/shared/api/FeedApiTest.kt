package cc.ysocial.shared.api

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
    fun topicLoadsItsPostsAndCount() = runTest {
        val urls = mutableListOf<String>()
        val api = api { request ->
            urls += request.url.toString()
            respond(
                if ("topics" in request.url.encodedPath) """{"topic": {"name": "größe", "posts": 7}}"""
                else """{"posts": [${post("p1")}], "repostedBy": {}, "nextCursor": "n"}""",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }
        assertEquals(listOf("p1"), api.topic("music").posts.map { it.id })
        api.topic("music", "n")
        assertEquals(7, api.topicPostCount("größe"))
        assertEquals(
            listOf(
                "https://api.example.com/api/posts?topic=music",
                "https://api.example.com/api/posts?topic=music&cursor=n",
                "https://api.example.com/api/topics/gr%C3%B6%C3%9Fe",
            ),
            urls,
        )
    }
}
