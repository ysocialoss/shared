package cc.ysocial.shared.api

import cc.ysocial.shared.contract.LegalCategory
import cc.ysocial.shared.contract.ReportInput
import cc.ysocial.shared.contract.ReportReason
import cc.ysocial.shared.contract.ReportResult
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.Serializable

/** Reports to the moderators. The person reported doesn't see who sent it. */
class ReportsApi(private val client: HttpClient) {

    /**
     * `POST /api/reports` for a post. [input] must be complete ([ReportInput.isComplete]). Reporting
     * the same post again files nothing new ([ReportResult.alreadyReported]).
     *
     * Fails with `ApiError(404, "post_not_found")`, `ApiError(409, "own_content")` for the viewer's
     * own posts, and `ApiError(429, "report_rate_limited")` after too many reports.
     */
    suspend fun reportPost(postId: String, input: ReportInput): ReportResult {
        require(input.isComplete) { "The report is incomplete" }
        val illegal = input.reason == ReportReason.Illegal
        return client.post("api/reports") {
            contentType(ContentType.Application.Json)
            setBody(
                ReportRequest(
                    reason = input.reason,
                    details = input.details.trim(),
                    target = ReportTarget(type = "post", id = postId),
                    legalGround = input.legalGround.takeIf { illegal },
                    goodFaith = true.takeIf { illegal },
                ),
            )
        }.decode()
    }
}

@Serializable
private data class ReportTarget(val type: String, val id: String)

@Serializable
private data class ReportRequest(
    val reason: ReportReason,
    val details: String,
    val target: ReportTarget,
    val legalGround: LegalCategory? = null,
    val goodFaith: Boolean? = null,
)
