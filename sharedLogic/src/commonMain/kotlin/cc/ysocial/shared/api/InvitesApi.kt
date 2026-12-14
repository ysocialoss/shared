package cc.ysocial.shared.api

import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.http.encodeURLPathPart
import kotlin.time.Instant
import kotlinx.serialization.Serializable

/** An invite link, `<site>/invite/<code>`. Times are ISO 8601. */
@Serializable
data class Invite(
    val id: String,
    val code: String,
    val createdAt: String,
    val expiresAt: String,
    val redeemedAt: String? = null,
    /** `open`, `redeemed`, `expired` or `revoked`. */
    val status: String = "open",
    val redeemedBy: InvitePerson? = null,
) {
    val isOpen: Boolean get() = status == "open"
    val createdAtMillis: Long? get() = millis(createdAt)
    val expiresAtMillis: Long? get() = millis(expiresAt)
    val redeemedAtMillis: Long? get() = redeemedAt?.let(::millis)

    private fun millis(time: String) = runCatching { Instant.parse(time).toEpochMilliseconds() }.getOrNull()
}

@Serializable
data class InvitePerson(val handle: String, val displayName: String = "")

/** The viewer's invites, and how many of their [allowance] are [used]. */
@Serializable
data class InviteList(
    val allowance: Int = 0,
    val used: Int = 0,
    val remaining: Int = 0,
    val invites: List<Invite> = emptyList(),
)

/** Links that let someone join without waiting for approval. Needs an approved account. */
class InvitesApi(private val client: HttpClient) {

    /** `GET /api/invites`. */
    suspend fun list(): InviteList = client.get("api/invites").decode()

    /** `POST /api/invites`. Fails with `ApiError(409, "invite_limit_reached")` when none are left. */
    suspend fun create(): Invite = client.post("api/invites").decode()

    /** `DELETE /api/invites/:id`: the link stops working. It still counts as used. */
    suspend fun revoke(id: String) {
        client.delete("api/invites/${id.encodeURLPathPart()}")
    }
}
