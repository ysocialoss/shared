package cc.ysocial.shared.network

import io.ktor.http.encodeURLParameter
import io.ktor.http.encodeURLPathPart

/**
 * Media URLs from the API, such as `avatarUrl`: uploads are paths on the API (`/api/avatars/…`),
 * sign-in provider pictures are absolute. Resolves both to a URL a client can load, and refuses
 * anything else (other schemes, protocol-relative `//host` URLs, or relative paths).
 */
object MediaUrl {
    fun resolve(baseUrl: String, url: String?): String? {
        val value = url?.trim()
        if (value.isNullOrEmpty()) return null
        return when {
            value.startsWith("https://", ignoreCase = true) || value.startsWith("http://", ignoreCase = true) -> value
            value.startsWith("/") && !value.startsWith("//") -> baseUrl.trimEnd('/') + value
            else -> null
        }
    }

    private val klipyHost = Regex("^static\\d*\\.klipy\\.com$")

    /**
     * A GIF's URL as clients load it: Klipy media goes through the API's proxy
     * (`/api/gifs/media`), so the provider doesn't see who's viewing. Other https URLs are kept.
     */
    fun gif(baseUrl: String, url: String?): String? {
        val value = url?.trim()?.takeIf { it.startsWith("https://", ignoreCase = true) } ?: return null
        val host = value.removePrefix("https://").removePrefix("HTTPS://").substringBefore('/').substringBefore('?').substringBefore('#')
        if (!klipyHost.matches(host.lowercase())) return value
        return baseUrl.trimEnd('/') + "/api/gifs/media?u=" + value.encodeURLParameter()
    }

    /** An image attached to a post, by its id. */
    fun postImage(baseUrl: String, imageId: String): String =
        api(baseUrl, "post-images/${imageId.encodeURLPathPart()}")

    /** The sizes, in pixels, the API serves song covers in. */
    val songCoverSizes: List<Int> = listOf(56, 120, 250, 500)

    /**
     * A song's cover, at the smallest served size that is at least [size] pixels (or the largest),
     * or null when the song has none.
     */
    fun songCover(baseUrl: String, coverMd5: String?, size: Int = 250): String? {
        val hash = coverMd5?.takeIf { it.isNotBlank() } ?: return null
        val served = songCoverSizes.firstOrNull { it >= size } ?: songCoverSizes.last()
        return api(baseUrl, "songs/covers/${hash.encodeURLPathPart()}?size=$served")
    }

    /** A song's 30 second audio preview; only for songs that have one. Supports range requests. */
    fun songPreview(baseUrl: String, songId: Long): String = api(baseUrl, "songs/$songId/preview")

    /** The image of a post's link preview card. */
    fun linkPreviewImage(baseUrl: String, postId: String, imageKey: String): String =
        api(baseUrl, "posts/${postId.encodeURLPathPart()}/link-preview-image/${imageKey.encodeURLPathPart()}")

    /** The site icon of a link in a post. */
    fun linkPreviewIcon(baseUrl: String, postId: String, iconKey: String): String =
        api(baseUrl, "posts/${postId.encodeURLPathPart()}/link-preview-icon/${iconKey.encodeURLPathPart()}")

    private fun api(baseUrl: String, path: String) = baseUrl.trimEnd('/') + "/api/" + path
}
