package cc.ysocial.shared.api

import cc.ysocial.shared.contract.BannerCrop
import cc.ysocial.shared.contract.ConnectionList
import cc.ysocial.shared.contract.ProfileTimelineTab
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
                             "postCount": 1, "bannerUrl": "/api/banners/b.webp",
                             "bannerCrop": {"x": 0.1, "y": 0.2, "width": 0.5, "height": 0.25},
                             "createdAt": "2026-11-01T10:00:00.000Z", "badges": [],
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
        assertEquals("/api/banners/b.webp", page.profile.bannerUrl)
        assertEquals(BannerCrop(0.1, 0.2, 0.5, 0.25), page.profile.bannerCrop)
        assertEquals(true, page.isFollowedBy)
        assertNull(page.pinnedPost)
        assertEquals(listOf("p1"), page.posts.map { it.id })
        assertEquals(true, page.posts.single().liked)
        assertEquals("p0", page.replies.single().parent?.id)
        assertEquals("ytest", page.repostedBy.getValue("q1").by.handle)
    }

    private fun profileJson(posts: String, cursors: String) = """
        {"profile": {"id": "u1", "handle": "ytest", "displayName": "ytest", "avatarUrl": null, "bio": "",
                     "followerCount": 0, "followingCount": 0, "bannerUrl": null, "bannerCrop": null,
                     "createdAt": "2026-11-01T10:00:00.000Z"},
         "isFollowing": false, "isFollowedBy": false, "posts": [$posts], "replies": [], "reposts": [],
         "repostedBy": {}, "nextCursors": $cursors, "serverNow": "2026-12-07T16:45:18.882Z"}
    """

    @Test
    fun timelineLoadsTheNextPageOfATab() = runTest {
        val api = api { request ->
            if (request.url.encodedPath.endsWith("/timeline")) {
                assertEquals("https://api.example.com/api/profiles/ytest/timeline?tab=posts&cursor=c%3D1", request.url.toString())
                respond(
                    """{"posts": [${post("p2")}, ${post("p3")}], "replies": [], "reposts": [], "repostedBy": {}, "nextCursor": null}""",
                    HttpStatusCode.OK,
                    jsonHeaders,
                )
            } else {
                respond(profileJson(post("p1") + "," + post("p2"), """{"posts": "c=1", "replies": null, "reposts": "r"}"""), HttpStatusCode.OK, jsonHeaders)
            }
        }

        val first = api.profile("ytest")
        assertEquals("c=1", first.nextCursor(ProfileTimelineTab.Posts))
        assertNull(first.nextCursor(ProfileTimelineTab.Replies))
        val cursor = first.nextCursor(ProfileTimelineTab.Posts)!!
        val merged = first.plus(ProfileTimelineTab.Posts, api.timeline("ytest", ProfileTimelineTab.Posts, cursor))
        assertEquals(listOf("p1", "p2", "p3"), merged.posts.map { it.id })
        assertNull(merged.nextCursor(ProfileTimelineTab.Posts))
        assertEquals("r", merged.nextCursor(ProfileTimelineTab.Reposts))

        val refreshed = merged.withHeaderOf(first.copy(isFollowing = true, profile = first.profile.copy(followerCount = 9)))
        assertEquals(listOf("p1", "p2", "p3"), refreshed.posts.map { it.id })
        assertEquals(9, refreshed.profile.followerCount)
        assertEquals(true, refreshed.isFollowing)
    }

    @Test
    fun profileWithoutCursorsHasNoMorePages() = runTest {
        val api = api { respond(profileJson(post("p1"), "null").replace(""", "nextCursors": null""", ""), HttpStatusCode.OK, jsonHeaders) }
        assertNull(api.profile("ytest").nextCursor(ProfileTimelineTab.Posts))
    }

    @Test
    fun unknownHandleIsProfileNotFound() = runTest {
        val api = api { respond("""{"error": "profile_not_found"}""", HttpStatusCode.NotFound, jsonHeaders) }
        val error = assertFailsWith<ApiError> { api.profile("nobody") }
        assertEquals(404, error.status)
        assertEquals("profile_not_found", error.code)
    }

    @Test
    fun brokenBannerCropIsIgnored() = runTest {
        val api = api {
            respond(
                """{"profile": {"id": "u1", "handle": "ytest", "displayName": "ytest", "createdAt": "2026-11-01T10:00:00.000Z",
                    "bannerUrl": null, "bannerCrop": {"x": "left"}}}""",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }
        assertNull(api.profile("ytest").profile.bannerCrop)
    }

    @Test
    fun connectionsPassCursorAndDropBrokenUsers() = runTest {
        val api = api { request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("/api/profiles/ytest/following", request.url.encodedPath)
            assertEquals("2026-12-01T00:00:00.000Z|abc", request.url.parameters["cursor"])
            respond(
                """{"users": [
                    {"id": "u2", "handle": "moth", "displayName": "moth", "avatarUrl": null, "paint": null,
                     "eveStar": null, "bio": "hi", "isSelf": false, "isFollowing": true},
                    {"id": "u3"}
                   ], "nextCursor": null}""",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }
        val page = api.connections("ytest", ConnectionList.Following, cursor = "2026-12-01T00:00:00.000Z|abc")
        assertEquals(listOf("moth"), page.users.map { it.handle })
        assertEquals(true, page.users.single().isFollowing)
        assertNull(page.nextCursor)
    }

    @Test
    fun followAndUnfollowUseTheFollowPath() = runTest {
        val api = api { request ->
            assertEquals("https://api.example.com/api/profiles/moth/follow", request.url.toString())
            val following = request.method == HttpMethod.Put
            respond(
                """{"isFollowing": $following, "isFollowedBy": true, "followerCount": ${if (following) 5 else 4}}""",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }
        val followed = api.follow("moth")
        assertEquals(true, followed.isFollowing)
        assertEquals(5, followed.followerCount)
        val unfollowed = api.unfollow("moth")
        assertEquals(false, unfollowed.isFollowing)
        assertEquals(4, unfollowed.followerCount)
    }
}
