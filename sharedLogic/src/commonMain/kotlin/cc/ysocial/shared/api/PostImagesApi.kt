package cc.ysocial.shared.api

import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.delete
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.encodeURLParameter
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.Serializable

/** An image uploaded for a post. Attach it with [PostInput.attachmentIds]. */
@Serializable
data class UploadedImage(
    val id: String,
    val width: Int? = null,
    val height: Int? = null,
    val blurhash: String? = null,
)

/**
 * Images for posts and drafts. An uploaded image waits as a draft until it's posted or saved in a
 * draft; unused ones expire on the server.
 */
class PostImagesApi(private val client: HttpClient) {

    /**
     * `POST /api/post-images`: uploads a JPEG, PNG or WebP of at most [MAX_BYTES]. The server
     * checks it before answering, which takes a moment. Fails with e.g.
     * `ApiError(429, "post_image_draft_limit")` (too many unsent images) or `"upload_rejected"`.
     */
    suspend fun upload(bytes: ByteArray, fileName: String?): UploadedImage =
        client.post("api/post-images") {
            setBody(ByteArrayContent(bytes, ContentType.Application.OctetStream))
            fileName?.let { header("X-Post-Image-Name", it.take(255).encodeURLParameter()) }
            timeout { requestTimeoutMillis = 45_000 }
        }.decode()

    /** `DELETE /api/post-images/:id`: drops an image that won't be posted. Errors throw [cc.ysocial.shared.network.ApiError]. */
    suspend fun discard(id: String) {
        client.delete("api/post-images/${id.encodeURLPathPart()}") {
            timeout { requestTimeoutMillis = 10_000 }
        }
    }

    companion object {
        /** At most this many images per post. */
        const val MAX_IMAGES = 4

        /** The largest file the server takes. */
        const val MAX_BYTES = 8 * 1024 * 1024
    }
}
