package cc.ysocial.shared.api

import cc.ysocial.shared.contract.PostSong
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import kotlinx.serialization.Serializable

/** Songs attached to posts. Works signed out. */
class SongsApi(private val client: HttpClient) {

    /**
     * `GET /api/songs/:id`: the song as it is now. A song's links to other music services are
     * looked up after it's posted; while [PostSong.linksPending], call this again later: after
     * [FIRST_POLL_MS], then doubling the wait up to [LAST_POLL_MS].
     * Fails with `ApiError(404, "song_not_found")`.
     */
    suspend fun song(id: Long): PostSong = client.get("api/songs/$id").decode<SongResponse>().song

    companion object {
        const val FIRST_POLL_MS = 15_000L
        const val LAST_POLL_MS = 5 * 60_000L
    }

    @Serializable
    private data class SongResponse(val song: PostSong)
}
