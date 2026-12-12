package cc.ysocial.shared.api

import cc.ysocial.shared.contract.FeedEventBatch
import cc.ysocial.shared.contract.FeedPage
import cc.ysocial.shared.contract.FeedPreferences
import cc.ysocial.shared.contract.FeedReset
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.Serializable

/**
 * The home feeds, 20 posts per page (pass a page's `nextCursor` to get the one after it), and
 * the viewer's feed activity: whether it personalizes their feed, and recording it.
 */
class FeedApi(private val client: HttpClient) {

    /** `GET /api/posts`: everyone's posts, plus replies someone reposted. Works signed out. */
    suspend fun latest(cursor: String? = null): FeedPage =
        client.get("api/posts") { cursor?.let { parameter("cursor", it) } }.decode<FeedPage>()

    /**
     * `GET /api/feed/following`: posts and reposts from accounts the viewer follows, and their own.
     * Needs an approved account: `ApiError(401, "sign_in_required")` signed out,
     * `ApiError(403, "approval_required")` on the waitlist.
     *
     * Pass [anchor], a post id, instead of a cursor to restore a scroll position: the page then
     * starts right after that post. `ApiError(404, "feed_anchor_not_found")` when it's no longer in
     * the feed.
     */
    suspend fun following(cursor: String? = null, anchor: String? = null): FeedPage =
        client.get("api/feed/following") {
            anchor?.let { parameter("anchor", it) }
            cursor?.let { parameter("cursor", it) }
        }.decode<FeedPage>()

    /** `GET /api/feed/preferences`. Needs an approved account, as [following]. */
    suspend fun preferences(): FeedPreferences =
        client.get("api/feed/preferences").decode<FeedPreferences>()

    /**
     * `PATCH /api/feed/preferences`: answers the feed choice, or changes it. Turning it off
     * deletes the recorded activity ([FeedPreferences.cleared] says how much). Works on the
     * waitlist too, unlike [preferences].
     */
    suspend fun setPersonalize(personalize: Boolean): FeedPreferences =
        client.patch("api/feed/preferences") {
            contentType(ContentType.Application.Json)
            setBody(PreferencesRequest(personalize))
            timeout { requestTimeoutMillis = SETTING_TIMEOUT_MS }
        }.decode<FeedPreferences>()

    /** `POST /api/feed/reset`: deletes the recorded activity and returns how many events it held. */
    suspend fun resetActivity(): Int =
        client.post("api/feed/reset") {
            timeout { requestTimeoutMillis = RESET_TIMEOUT_MS }
        }.decode<FeedReset>().cleared

    /**
     * `POST /api/feed/events`: records what the viewer did. The API keeps them only while
     * personalization is on and drops them silently otherwise, so the viewer's choice needn't be
     * checked first. Stop sending on `ApiError` 401 or 403 (signed out, not onboarded).
     */
    suspend fun sendEvents(batch: FeedEventBatch) {
        client.post("api/feed/events") {
            contentType(ContentType.Application.Json)
            setBody(batch)
            timeout { requestTimeoutMillis = SETTING_TIMEOUT_MS }
        }
    }
}

private const val SETTING_TIMEOUT_MS = 10_000L
private const val RESET_TIMEOUT_MS = 15_000L

@Serializable
private data class PreferencesRequest(val personalize: Boolean)
