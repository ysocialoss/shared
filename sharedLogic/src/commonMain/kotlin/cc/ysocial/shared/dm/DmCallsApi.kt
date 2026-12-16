package cc.ysocial.shared.dm

import cc.ysocial.shared.api.VoiceChatTicket
import cc.ysocial.shared.contract.User
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.Serializable

/** Someone a call still rings for, and for how long. */
@Serializable
data class CallRing(val user: User, val ringMs: Long)

/** A call going on in a chat. [myRingMs] is how long it still rings for the viewer, null if it doesn't. */
@Serializable
data class DmCall(
    val id: String,
    val conversationId: String,
    val startedBy: String,
    val startedAt: String,
    val participants: List<User> = emptyList(),
    val ringing: List<CallRing> = emptyList(),
    val myRingMs: Long? = null,
)

/**
 * Voice calls in chats. Like voice chats the talking goes through LiveKit; a chat has one call at
 * most, and it ends when the last one leaves. The DM socket says `call` when one changed.
 */
class DmCallsApi(private val client: HttpClient) {

    /** `GET /api/dms/calls`: the calls going on in the viewer's chats. */
    suspend fun calls(): List<DmCall> = client.get("api/dms/calls").decode<Calls>().calls

    /**
     * `POST /api/dms/conversations/:id/call`: joins the call, or starts one ([start]) that rings for
     * the others. Fails with `dm_call_ended`, `dm_call_nobody`, `dm_blocked`, `dm_opted_out`,
     * `dm_recipient_opted_out` or `voice_chats_unavailable`.
     */
    suspend fun join(conversationId: String, start: Boolean): VoiceChatTicket =
        client.post(path(conversationId)) { json(Start(start)) }.decode()

    /** Stops it ringing for the viewer. */
    suspend fun decline(conversationId: String) {
        client.post("${path(conversationId)}/decline")
    }

    /** Tells the server the viewer hung up, so the others see it at once. */
    suspend fun left(conversationId: String) {
        client.post("${path(conversationId)}/left")
    }

    /** Shows the others that the viewer hears nobody. */
    suspend fun setDeafened(conversationId: String, deafened: Boolean) {
        client.post("${path(conversationId)}/deafen") { json(Deafen(deafened)) }
    }

    /** Shows the others whose screens the viewer watches, by user id. */
    suspend fun setWatching(conversationId: String, userIds: List<String>) {
        client.post("${path(conversationId)}/watching") { json(Watching(userIds)) }
    }

    private fun path(conversationId: String) = "api/dms/conversations/$conversationId/call"

    private inline fun <reified T : Any> HttpRequestBuilder.json(body: T) {
        contentType(ContentType.Application.Json)
        setBody(body)
        timeout { requestTimeoutMillis = 15_000 }
    }

    @Serializable
    private data class Calls(val calls: List<DmCall> = emptyList())

    @Serializable
    private data class Start(val start: Boolean)

    @Serializable
    private data class Deafen(val deafened: Boolean)

    @Serializable
    private data class Watching(val watching: List<String>)
}
