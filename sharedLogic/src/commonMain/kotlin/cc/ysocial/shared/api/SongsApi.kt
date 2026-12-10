package cc.ysocial.shared.api

import cc.ysocial.shared.contract.PostSong
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import kotlinx.serialization.Serializable

/** A song in the search results. Its cover comes from [cc.ysocial.shared.network.MediaUrl.songCover]. */
@Serializable
data class SongSearchItem(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String? = null,
    val coverMd5: String? = null,
    val duration: Int = 0,
    val explicit: Boolean = false,
    val hasPreview: Boolean = false,
)

/** One page of [SongsApi.search]; pass [nextIndex] for the next, null when there are no more. */
@Serializable
data class SongSearchPage(val items: List<SongSearchItem> = emptyList(), val nextIndex: Int? = null)

/** Songs attached to posts. Reading works signed out; searching and selecting need an account. */
class SongsApi(private val client: HttpClient) {

    /**
     * `GET /api/songs/:id`: the song as it is now. A song's links to other music services are
     * looked up after it's posted; while [PostSong.linksPending], call this again later: after
     * [FIRST_POLL_MS], then doubling the wait up to [LAST_POLL_MS].
     * Fails with `ApiError(404, "song_not_found")`.
     */
    suspend fun song(id: Long): PostSong = client.get("api/songs/$id").decode<SongResponse>().song

    /**
     * `GET /api/songs/search`: songs on Deezer matching [query], from [index]. Rate limited
     * (`ApiError(429, "song_search_limit")`).
     */
    suspend fun search(query: String, index: Int = 0): SongSearchPage =
        client.get("api/songs/search") {
            parameter("q", query.trim())
            parameter("index", index.coerceAtLeast(0))
        }.decode()

    /**
     * `POST /api/songs/:id/select`: picks a search result for a post or draft and returns the full
     * song; attach it with [PostInput.songId]. Fails with `ApiError(404, "song_not_found")`.
     */
    suspend fun select(id: Long): PostSong = client.post("api/songs/$id/select").decode<SongResponse>().song

    companion object {
        const val FIRST_POLL_MS = 15_000L
        const val LAST_POLL_MS = 5 * 60_000L
    }

    @Serializable
    private data class SongResponse(val song: PostSong)
}
