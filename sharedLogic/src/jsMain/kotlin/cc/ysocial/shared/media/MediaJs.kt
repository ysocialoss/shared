package cc.ysocial.shared.media

import cc.ysocial.shared.network.MediaUrl
import kotlin.js.JsName
import kotlin.js.JsStatic

/** [Blurhash] for JS/TypeScript. */
@JsExport
@JsName("Blurhash")
class BlurhashJs private constructor() {
    companion object {
        /**
         * The placeholder as [width] × [height] RGBA pixels (a `Uint8ClampedArray` for
         * `new ImageData(pixels, width, height)`), or `null` when [hash] is not a valid BlurHash.
         * Decode small (e.g. 32 × 32) and let CSS scale it up; at most 256 × 256.
         */
        @JsStatic
        fun decode(hash: String, width: Int, height: Int, punch: Double = 1.0): dynamic {
            val argb = Blurhash.decode(hash, width, height, punch.toFloat()) ?: return null
            val rgba: dynamic = js("new Uint8ClampedArray(argb.length * 4)")
            for (index in argb.indices) {
                val pixel = argb[index]
                val at = index * 4
                rgba[at] = (pixel shr 16) and 0xFF
                rgba[at + 1] = (pixel shr 8) and 0xFF
                rgba[at + 2] = pixel and 0xFF
                rgba[at + 3] = 0xFF
            }
            return rgba
        }
    }
}

/**
 * [MediaUrl] for JS/TypeScript: media URLs on the page's own origin, as root-relative paths
 * (`/api/...`) like the web's own helpers. Absolute URLs from the API are kept.
 */
@JsExport
@JsName("MediaUrl")
class MediaUrlJs private constructor() {
    companion object {
        // Root-relative: the API is on the page's origin.
        private const val BASE = ""

        /**
         * A media URL from the API such as `avatarUrl` or a voice `url`, or `null` for anything
         * that isn't an http(s) URL or a root path.
         */
        @JsStatic
        fun resolve(url: String?): String? = MediaUrl.resolve(BASE, url)

        /** A GIF's URL as clients load it: Klipy media goes through the API's proxy. */
        @JsStatic
        fun gif(url: String?): String? = MediaUrl.gif(BASE, url)

        /** An image attached to a post, by its id. */
        @JsStatic
        fun postImage(imageId: String): String = MediaUrl.postImage(BASE, imageId)

        /** The sizes, in pixels, the API serves song covers in. */
        @JsStatic
        val SONG_COVER_SIZES: Array<Int> = MediaUrl.songCoverSizes.toTypedArray()

        /** A song's cover at the smallest served size of at least [size] pixels, or `null` without one. */
        @JsStatic
        fun songCover(coverMd5: String?, size: Int = 250): String? = MediaUrl.songCover(BASE, coverMd5, size)

        /** A song's 30 second preview; only for songs with `hasPreview`. */
        @JsStatic
        fun songPreview(songId: Double): String = MediaUrl.songPreview(BASE, songId.toLong())

        /** The image of a post's link preview card. */
        @JsStatic
        fun linkPreviewImage(postId: String, imageKey: String): String = MediaUrl.linkPreviewImage(BASE, postId, imageKey)

        /** The site icon of a link in a post. */
        @JsStatic
        fun linkPreviewIcon(postId: String, iconKey: String): String = MediaUrl.linkPreviewIcon(BASE, postId, iconKey)
    }
}
