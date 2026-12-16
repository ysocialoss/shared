package cc.ysocial.shared.api

import cc.ysocial.shared.contract.NotificationKind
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
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class NotificationsApiTest {

    private val requests = mutableListOf<String>()
    private val bodies = mutableListOf<String>()

    private fun api(answer: String, status: HttpStatusCode = HttpStatusCode.OK) = NotificationsApi(
        HttpClientFactory.create(
            "https://api.example.com",
            MockEngine { request ->
                requests += "${request.method.value} ${request.url.encodedPathAndQuery}"
                bodies += request.body.toByteArray().decodeToString()
                respond(answer, status, headersOf(HttpHeaders.ContentType, "application/json"))
            },
            RetryPolicy(baseDelayMs = 0),
        ),
    )

    private val actor = """{"id": "u1", "handle": "kit", "displayName": "Kit", "avatarUrl": null, "paint": null}"""

    @Test
    fun listsNotificationsAndSkipsUnknownKinds() = runTest {
        val page = api(
            """{"notifications": [
                {"id": "n1", "kind": "friends_repost", "postId": "p1", "conversationId": null, "preview": "Hello", "chatPreview": false,
                 "onReply": true, "imageIds": ["i1"], "readAt": null, "createdAt": "2026-12-14T09:00:00.000Z", "actor": $actor},
                {"id": "n2", "kind": "something_new", "postId": null, "preview": null, "readAt": null, "createdAt": "2026-12-14T08:00:00.000Z", "actor": $actor},
                {"id": "n3", "kind": "follow", "postId": null, "preview": null, "onReply": false, "imageIds": [],
                 "readAt": "2026-12-14T08:30:00.000Z", "createdAt": "2026-12-14T07:00:00.000Z", "actor": $actor}
            ], "unreadCount": 7, "hideContent": false, "nextCursor": "abc"}""",
        ).list()
        assertEquals(listOf("n1", "n3"), page.notifications.map { it.id })
        val repost = page.notifications.first()
        assertEquals(NotificationKind.FriendsRepost, repost.kind)
        assertTrue(repost.onReply)
        assertNull(repost.readAt)
        assertEquals(7, page.unreadCount)
        assertEquals("abc", page.nextCursor)
        assertEquals(listOf("GET /api/notifications?extendedKinds=true&voiceChats=true"), requests)
    }

    @Test
    fun marksAsRead() = runTest {
        api("", HttpStatusCode.NoContent).run {
            markRead("n1")
            markAllRead("2026-12-14T09:00:00.000Z")
        }
        assertEquals(listOf("PUT /api/notifications/n1/read", "PUT /api/notifications/read"), requests)
        assertEquals("""{"through":"2026-12-14T09:00:00.000Z"}""", bodies.last())
    }

    @Test
    fun passesTheCursor() = runTest {
        api("""{"notifications": [], "unreadCount": 0, "hideContent": false, "nextCursor": null}""").list("a b")
        assertEquals("GET /api/notifications?extendedKinds=true&voiceChats=true&cursor=a+b", requests.single())
    }
}
