package cc.ysocial.shared.api

import cc.ysocial.shared.contract.ChangelogPage
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.put
import kotlinx.serialization.Serializable

/** The public changelog ("What's new") and whether the viewer has seen its latest release. */
class ChangelogApi(private val client: HttpClient) {

    /**
     * `GET /api/changelog`: up to 10 releases, newest first. Pass the previous page's
     * `nextCursor` as [before] for older ones, and add them with [ChangelogPage.plus]. Works
     * signed out.
     */
    suspend fun page(before: String? = null): ChangelogPage =
        client.get("api/changelog") { before?.let { parameter("before", it) } }.decode()

    /**
     * `GET /api/changelog/unseen`: whether a release came out since the viewer last called
     * [markSeen]. Always `false` signed out.
     */
    suspend fun unseen(): Boolean = client.get("api/changelog/unseen").decode<Unseen>().unseen

    /** `PUT /api/changelog/seen`: the viewer has seen everything released so far. Needs a session. */
    suspend fun markSeen() {
        client.put("api/changelog/seen")
    }

    @Serializable
    private data class Unseen(val unseen: Boolean = false)
}
