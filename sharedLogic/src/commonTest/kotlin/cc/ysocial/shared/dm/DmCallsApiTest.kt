package cc.ysocial.shared.dm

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
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class DmCallsApiTest {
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
    fun readsTheCallsAndWhoTheyRingFor() = runTest {
        val user = """{"id": "u", "handle": "kit", "displayName": "Kit"}"""
        val call = DmCallsApi(
            client(
                """{"calls": [{"id": "a", "conversationId": "c", "startedBy": "u", "startedAt": "2026-01-01T00:00:00Z",
                "participants": [$user], "ringing": [{"user": $user, "ringMs": 900}], "myRingMs": null}]}""",
            ),
        ).calls().single()
        assertEquals("c", call.conversationId)
        assertEquals(900, call.ringing.single().ringMs)
        assertEquals(null, call.myRingMs)
    }

    @Test
    fun answersACall() = runTest {
        val calls = DmCallsApi(client("{}"))
        calls.decline("c")
        calls.setDeafened("c", true)
        calls.setWatching("c", listOf("u"))
        calls.left("c")
        val path = "/api/dms/conversations/c/call"
        assertEquals(
            listOf("POST $path/decline", """POST $path/deafen {"deafened":true}""", """POST $path/watching {"watching":["u"]}""", "POST $path/left"),
            requests,
        )
    }

    @Test
    fun mutesAConversation() = runTest {
        val api = DmApi(client("""{"ids": ["m"]}"""))
        api.setMuted("c", true)
        assertEquals(listOf("m"), api.unreadMessages("c"))
        assertEquals(
            listOf("""PUT /api/dms/conversations/c/mute {"muted":true}""", "GET /api/dms/conversations/c/unread-messages"),
            requests,
        )
    }

    @Test
    fun aCallLasts() {
        assertEquals(90, CallStatus("2026-01-01T00:00:00Z", "2026-01-01T00:01:30Z").lastedSeconds)
        assertEquals(null, CallStatus("2026-01-01T00:00:00Z").lastedSeconds)
    }

    @Test
    fun aRequestIsForTheOtherSide() {
        val chat = Conversation(id = "c", kind = "direct", unread = 2, invitedBy = "them", inviteStatus = InviteStatus.Pending)
        assertTrue(chat.isRequestFor("me"))
        assertFalse(chat.isRequestFor("them"))
        assertFalse(chat.isUnreadFor("me"))
        assertTrue(chat.copy(inviteStatus = InviteStatus.Accepted).isUnreadFor("me"))
        assertTrue(chat.copy(inviteStatus = InviteStatus.Declined).isBlockedBy("me"))
    }
}
