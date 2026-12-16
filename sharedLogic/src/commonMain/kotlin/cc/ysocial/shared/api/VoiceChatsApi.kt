package cc.ysocial.shared.api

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
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.Serializable

/** Who can see and join a voice chat post. */
enum class VoiceChatAudience(val id: String) {
    /** Only the people who were invited. */
    People("people"),

    /** People the host follows who follow them back. */
    Friends("friends"),
    Everyone("public"),
}

/** The voice chat to start with a post: [audience] is a [VoiceChatAudience.id]. */
@Serializable
data class VoiceChatInput(
    val audience: String,
    val inviteeIds: List<String>,
) {
    constructor(audience: VoiceChatAudience, inviteeIds: List<String>) : this(audience.id, inviteeIds)
}

/** A voice chat and who is in it right now. Times are ISO 8601. */
@Serializable
data class VoiceChatState(
    val postId: String,
    val hostId: String,
    val audience: String,
    val startedAt: String,
    val endedAt: String? = null,
    val participantCount: Int = 0,
    val participants: List<User> = emptyList(),
)

/** Lets the viewer into a chat's LiveKit room: connect to [url] with [token] within a few minutes. */
@Serializable
data class VoiceChatTicket(val url: String, val token: String)

/** How a vote to remove someone stands. */
@Serializable
data class KickVote(val votes: Int = 0, val needed: Int = 0, val kicked: Boolean = false)

/**
 * Voice chats, which are started by posting one: [PostInput.voiceChat]. The talking itself goes
 * through LiveKit; this is who may join and what the host and the others can do. A chat is known
 * by its post's id, and ends on its own once nobody has been in it for a while.
 */
class VoiceChatsApi(private val client: HttpClient) {

    /** `GET /api/voice-chats`: whether the server has voice chats turned on. */
    suspend fun available(): Boolean = client.get("api/voice-chats").decode<Availability>().available

    /** `GET /api/voice-chats/:postId`. Fails with `ApiError(404, "voice_chat_not_found")` if the viewer may not see it. */
    suspend fun state(postId: String): VoiceChatState = client.get(path(postId)).decode()

    /**
     * `POST /api/voice-chats/:postId/token`. Fails with `voice_chat_ended`, `voice_chat_full`,
     * `voice_chat_removed`, `voice_chat_not_found` or `voice_chats_unavailable`.
     */
    suspend fun join(postId: String): VoiceChatTicket = client.post("${path(postId)}/token") { json(NoInput()) }.decode()

    /** `POST /api/voice-chats/:postId/end`, for the host: ends it for everybody. */
    suspend fun end(postId: String) {
        client.post("${path(postId)}/end") { json(NoInput()) }
    }

    /** `POST /api/voice-chats/:postId/deafen`: shows the others that the viewer hears nobody. */
    suspend fun setDeafened(postId: String, deafened: Boolean) {
        client.post("${path(postId)}/deafen") { json(Deafen(deafened)) }
    }

    /** `POST /api/voice-chats/:postId/watching`: shows the others whose screens the viewer watches, by user id. */
    suspend fun setWatching(postId: String, userIds: List<String>) {
        client.post("${path(postId)}/watching") { json(Watching(userIds)) }
    }

    /** `POST /api/voice-chats/:postId/mute/:userId`, for the host: mutes someone for everybody. */
    suspend fun setMuted(postId: String, userId: String, muted: Boolean) {
        client.post("${path(postId)}/mute/${userId.encodeURLPathPart()}") { json(Mute(muted)) }
    }

    /** `POST /api/voice-chats/:postId/remove/:userId`, for the host. They can't come back. */
    suspend fun remove(postId: String, userId: String) {
        client.post("${path(postId)}/remove/${userId.encodeURLPathPart()}") { json(NoInput()) }
    }

    /**
     * `POST /api/voice-chats/:postId/kick-vote/:userId`: votes to remove someone, or takes the vote
     * back. Fails with `vote_kick_unavailable` when there are too few people.
     */
    suspend fun voteToKick(postId: String, userId: String, vote: Boolean): KickVote =
        client.post("${path(postId)}/kick-vote/${userId.encodeURLPathPart()}") { json(Vote(vote)) }.decode()

    private fun path(postId: String) = "api/voice-chats/${postId.encodeURLPathPart()}"

    private inline fun <reified T : Any> HttpRequestBuilder.json(body: T) {
        contentType(ContentType.Application.Json)
        setBody(body)
        timeout { requestTimeoutMillis = 15_000 }
    }

    @Serializable
    private class NoInput

    @Serializable
    private data class Deafen(val deafened: Boolean)

    @Serializable
    private data class Watching(val watching: List<String>)

    @Serializable
    private data class Mute(val muted: Boolean)

    @Serializable
    private data class Vote(val vote: Boolean)

    @Serializable
    private data class Availability(val available: Boolean = false)
}
