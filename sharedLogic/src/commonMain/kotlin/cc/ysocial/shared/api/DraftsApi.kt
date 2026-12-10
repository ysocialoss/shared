@file:OptIn(ExperimentalTime::class)

package cc.ysocial.shared.api

import cc.ysocial.shared.contract.PostSong
import cc.ysocial.shared.contract.PostSongOrNullSerializer
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import kotlinx.serialization.Serializable

/**
 * A GIF in a draft. [token] comes back when a draft is loaded and attaches it to the post
 * ([PostInput.gifToken]); it's never sent when saving.
 */
@Serializable
data class DraftGif(
    val url: String,
    val previewUrl: String,
    val title: String,
    val width: Int? = null,
    val height: Int? = null,
    val token: String? = null,
)

/** A poll in a draft, as typed: the title and options may still be empty. */
@Serializable
data class DraftPoll(val title: String, val options: List<String>, val anonymous: Boolean = false)

/**
 * A post saved for later, kept on the server until [expiresAt]. Voice messages and audio files
 * can't be saved in drafts.
 */
@Serializable
data class PostDraft(
    val id: String,
    val content: String = "",
    val gif: DraftGif? = null,
    val poll: DraftPoll? = null,
    @Serializable(with = PostSongOrNullSerializer::class)
    val song: PostSong? = null,
    val imageIds: List<String> = emptyList(),
    val createdAt: String,
    val updatedAt: String,
    val expiresAt: String,
) {
    val updatedAtMillis: Long get() = Instant.parse(updatedAt).toEpochMilliseconds()

    /** Whole days until the server deletes it, never below 0. */
    fun daysLeft(nowMillis: Long): Int {
        val left = Instant.parse(expiresAt).toEpochMilliseconds() - nowMillis
        if (left <= 0) return 0
        return ((left + DAY_MS - 1) / DAY_MS).toInt()
    }

    /** Whether to warn that it's deleted soon. */
    fun expiresSoon(nowMillis: Long): Boolean = daysLeft(nowMillis) <= EXPIRY_WARNING_DAYS

    companion object {
        const val EXPIRY_WARNING_DAYS = 30
        private const val DAY_MS = 24 * 60 * 60 * 1000L
    }
}

/** What [DraftsApi.save] stores. It needs text, a GIF, poll, song or image. */
@Serializable
data class PostDraftInput(
    val content: String,
    val gif: DraftGif? = null,
    val poll: DraftPoll? = null,
    val songId: Long? = null,
    val imageIds: List<String> = emptyList(),
)

/** The viewer's saved post drafts. Needs a signed-in, approved account. */
class DraftsApi(private val client: HttpClient) {

    /** `GET /api/drafts`: every draft, most recently saved first. */
    suspend fun list(): List<PostDraft> = client.get("api/drafts").decode<DraftList>().drafts

    /**
     * `POST /api/drafts`, or `PUT /api/drafts/:id` to replace draft [id]. Fails with
     * `ApiError(429, ...)` when there are too many drafts, or `"invalid_draft_song"` when the song
     * is gone.
     */
    suspend fun save(input: PostDraftInput, id: String? = null): PostDraft {
        val body = input.copy(gif = input.gif?.copy(token = null))
        return if (id == null) {
            client.post("api/drafts") {
                contentType(ContentType.Application.Json)
                setBody(body)
                timeout { requestTimeoutMillis = 15_000 }
            }.decode()
        } else {
            client.put(path(id)) {
                contentType(ContentType.Application.Json)
                setBody(body)
                timeout { requestTimeoutMillis = 15_000 }
            }.decode()
        }
    }

    /** `DELETE /api/drafts/:id`. */
    suspend fun delete(id: String) {
        client.delete(path(id)) { timeout { requestTimeoutMillis = 10_000 } }
    }

    private fun path(id: String) = "api/drafts/${id.encodeURLPathPart()}"

    @Serializable
    private data class DraftList(val drafts: List<PostDraft> = emptyList())
}
