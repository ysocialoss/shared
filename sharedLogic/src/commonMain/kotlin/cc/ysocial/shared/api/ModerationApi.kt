package cc.ysocial.shared.api

import cc.ysocial.shared.contract.ModerationDecision
import cc.ysocial.shared.contract.ModerationNotices
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.contentType
import io.ktor.http.ContentType
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.Serializable

/** Decisions about the viewer and what became of their reports. Banned accounts can use it too. */
class ModerationApi(private val client: HttpClient) {

    /** `GET /api/moderation/notices`, the latest first. */
    suspend fun notices(): ModerationNotices = client.get("api/moderation/notices").decode()

    /** `POST /api/moderation/notices/seen`: nothing is new anymore. */
    suspend fun markSeen() {
        client.post("api/moderation/notices/seen")
    }

    /**
     * `POST /api/moderation/decisions/:id/appeal`, once per decision. Needs a [text] of
     * [ModerationDecision.APPEAL_LENGTH]. Fails with `already_appealed`, `decision_reversed` or
     * `appeal_window_closed`.
     */
    suspend fun appeal(decisionId: String, text: String) {
        client.post("api/moderation/decisions/${decisionId.encodeURLPathPart()}/appeal") {
            contentType(ContentType.Application.Json)
            setBody(Appeal(text.trim()))
        }
    }

    @Serializable
    private data class Appeal(val text: String)
}
