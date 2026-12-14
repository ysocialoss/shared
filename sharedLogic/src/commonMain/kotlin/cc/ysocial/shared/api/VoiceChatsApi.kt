package cc.ysocial.shared.api

import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.request.get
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

/** Voice chats, which are started by posting one: [PostInput.voiceChat]. */
class VoiceChatsApi(private val client: HttpClient) {

    /** `GET /api/voice-chats`: whether the server has voice chats turned on. */
    suspend fun available(): Boolean = client.get("api/voice-chats").decode<Availability>().available

    @Serializable
    private data class Availability(val available: Boolean = false)
}
