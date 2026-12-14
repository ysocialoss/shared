package cc.ysocial.shared.api

import cc.ysocial.shared.contract.NotificationsPage
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.Serializable

/**
 * The viewer's notifications: likes, replies, follows and so on. Unread messages are counted
 * separately, by [cc.ysocial.shared.dm.DmApi.unread].
 *
 * Reading the list only needs a session; marking as read needs an approved account and fails with
 * `ApiError(403, "approval_required")` on the waitlist.
 */
class NotificationsApi(private val client: HttpClient) {

    /** `GET /api/notifications`: newest first. Pass a page's `nextCursor` to get the one after it. */
    suspend fun list(cursor: String? = null): NotificationsPage =
        client.get("api/notifications") {
            // Without these the API turns newer kinds into ones older apps know.
            parameter("extendedKinds", true)
            parameter("voiceChats", true)
            cursor?.let { parameter("cursor", it) }
        }.decode()

    /** `PUT /api/notifications/:id/read`. Marking one that's already read changes nothing. */
    suspend fun markRead(id: String) {
        client.put("api/notifications/${id.encodeURLPathPart()}/read")
    }

    /**
     * `PUT /api/notifications/read`: marks everything up to and including [through] as read. Pass
     * the newest shown notification's `createdAt`, so ones that just arrived stay unread.
     */
    suspend fun markAllRead(through: String) {
        client.put("api/notifications/read") {
            contentType(ContentType.Application.Json)
            setBody(ReadThrough(through))
        }
    }
}

@Serializable
private data class ReadThrough(val through: String)
