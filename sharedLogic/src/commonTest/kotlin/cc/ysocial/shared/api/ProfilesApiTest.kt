package cc.ysocial.shared.api

import cc.ysocial.shared.network.ApiError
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
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

class ProfilesApiTest {

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    private fun api(handler: MockRequestHandler) = ProfilesApi(
        HttpClientFactory.create("https://api.example.com", MockEngine(handler), RetryPolicy(baseDelayMs = 0)),
    )

    private fun post(id: String, parentId: String? = null, createdAt: String = "2026-12-07T13:42:38.408Z") = """
        {"id": "$id", "parentId": ${parentId?.let { "\"$it\"" } ?: "null"}, "content": "Post $id",
         "createdAt": "$createdAt", "likes": 2, "replies": 1, "reposts": 0, "liked": true, "reposted": false,
         "images": [], "poll": null, "voiceChat": {"hostId": "u1"},
         "author": {"id": "u1", "handle": "ytest", "displayName": "ytest", "avatarUrl": null}}
    """

    @Test
    fun profileDecodesTabsAndDropsBrokenPosts() = runTest {
        val api = api { request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("https://api.example.com/api/profiles/ytest", request.url.toString())
            respond(
                """
                {"profile": {"id": "u1", "handle": "ytest", "displayName": "ytest", "avatarUrl": null,
                             "bio": "Hello", "pronouns": "they/them", "followerCount": 3, "followingCount": 4,
                             "postCount": 1, "createdAt": "2026-11-01T10:00:00.000Z", "badges": [],
                             "cosmetics": [], "connections": [], "domains": []},
                 "pinnedPost": null, "blocking": false, "blockedBy": false,
                 "isFollowing": false, "isFollowedBy": true,
                 "posts": [${post("p1")}, ${post("broken", createdAt = "yesterday")}],
                 "replies": [{"post": ${post("r1", parentId = "p0")}, "thread": [${post("root")}, ${post("p0")}]}],
                 "reposts": [${post("q1")}],
                 "repostedBy": {"q1": {"by": {"id": "u1", "handle": "ytest", "displayName": "ytest", "avatarUrl": null},
                                       "audience": null, "others": 0}},
                 "nextCursors": {"posts": null, "replies": null, "reposts": null},
                 "serverNow": "2026-12-07T16:45:18.882Z"}
                """,
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }

        val page = api.profile("ytest")
        assertEquals("they/them", page.profile.pronouns)
        assertEquals(3, page.profile.followerCount)
        assertEquals(1_793_527_200_000, page.profile.createdAtMillis)
        assertEquals(true, page.isFollowedBy)
        assertNull(page.pinnedPost)
        assertEquals(listOf("p1"), page.posts.map { it.id })
        assertEquals(true, page.posts.single().liked)
        assertEquals("p0", page.replies.single().parent?.id)
        assertEquals("ytest", page.repostedBy.getValue("q1").by.handle)
    }

    @Test
    fun unknownHandleIsProfileNotFound() = runTest {
        val api = api { respond("""{"error": "profile_not_found"}""", HttpStatusCode.NotFound, jsonHeaders) }
        val error = assertFailsWith<ApiError> { api.profile("nobody") }
        assertEquals(404, error.status)
        assertEquals("profile_not_found", error.code)
    }
}
