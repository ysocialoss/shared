package cc.ysocial.shared.api

import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.Serializable

/**
 * A GIF search result. Load [previewUrl] / [url] through [cc.ysocial.shared.network.MediaUrl.gif].
 * [token] attaches it to a post ([PostInput.gifToken]); it expires after a while.
 */
@Serializable
data class GifItem(
    val id: String,
    val title: String,
    val previewUrl: String,
    val url: String,
    val width: Int? = null,
    val height: Int? = null,
    val token: String = "",
)

@Serializable
data class GifPage(val items: List<GifItem> = emptyList(), val hasNext: Boolean = false)

/**
 * GIF search (Klipy, through the API). An empty query returns trending GIFs. Needs a signed-in
 * account with a profile; rate limited like other searches.
 */
class GifsApi(private val client: HttpClient) {
    /** `POST /api/banners/gifs/search`, pages from 1. */
    suspend fun search(query: String, page: Int = 1): GifPage =
        client.post("api/banners/gifs/search") {
            contentType(ContentType.Application.Json)
            setBody(SearchRequest(query.trim().take(100), page.coerceIn(1, 100)))
        }.decode()

    @Serializable
    private data class SearchRequest(val query: String, val page: Int)
}
