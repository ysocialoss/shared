package cc.ysocial.shared.api

import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What others see next to someone's picture. */
@Serializable
enum class PresenceStatus(val id: String) {
    @SerialName("online") Online("online"),
    @SerialName("idle") Idle("idle"),
    @SerialName("dnd") DoNotDisturb("dnd"),
    @SerialName("offline") Offline("offline"),
    ;

    companion object {
        fun of(id: String?): PresenceStatus? = entries.find { it.id == id }
    }
}

/** Who is around. Needs an approved account; friends (who follow each other) see each other's status. */
class PresenceApi(private val client: HttpClient) {

    /** `GET /api/presence`: the status the viewer chose. */
    suspend fun status(): PresenceStatus = client.get("api/presence").decode<Status>().status

    /** `PUT /api/presence`. Their other devices hear about it over the DM socket (`status`). */
    suspend fun setStatus(status: PresenceStatus) {
        client.put("api/presence") {
            contentType(ContentType.Application.Json)
            setBody(Status(status))
        }
    }

    /**
     * `POST /api/presence/seen`: the viewer is using the app, or left it open ([away]). They count as
     * offline [SEEN_SECONDS] after the last one, so send it every [HEARTBEAT_SECONDS].
     */
    suspend fun seen(away: Boolean) {
        client.post("api/presence/seen") {
            contentType(ContentType.Application.Json)
            setBody(Seen(away))
        }
    }

    /** `GET /api/presence/users?ids=`: the status of up to [MAX_USERS] people. Only friends are in the answer. */
    suspend fun users(ids: List<String>): Map<String, PresenceStatus> {
        require(ids.size <= MAX_USERS) { "At most $MAX_USERS people at once" }
        return client.get("api/presence/users") { parameter("ids", ids.joinToString(",")) }.decode<Users>().statuses
            .mapNotNull { (id, status) -> PresenceStatus.of(status)?.let { id to it } }
            .toMap()
    }

    companion object {
        const val MAX_USERS = 100
        const val HEARTBEAT_SECONDS = 45
        const val SEEN_SECONDS = 150
    }

    @Serializable
    private data class Status(val status: PresenceStatus)

    @Serializable
    private data class Seen(val away: Boolean)

    @Serializable
    private data class Users(val statuses: Map<String, String> = emptyMap())
}
