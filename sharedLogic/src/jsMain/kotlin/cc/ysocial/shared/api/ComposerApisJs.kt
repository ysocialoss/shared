package cc.ysocial.shared.api

import cc.ysocial.shared.contract.PostSong
import cc.ysocial.shared.contract.User
import kotlin.js.JsName
import kotlin.js.JsStatic
import kotlin.js.Promise
import kotlinx.coroutines.MainScope
import kotlinx.serialization.builtins.ListSerializer
import web.abort.AbortSignal

/*
 * The APIs behind the post composer: GIF and song pickers, image and voice uploads, drafts and
 * `#topic` / `@mention` suggestions. Results are plain objects in the API's JSON shape. See
 * `AuthApi` for errors and aborts.
 */

/** [GifsApi] for JS/TypeScript. */
@JsExport
@JsName("GifsApi")
class GifsApiJs private constructor() {
    companion object {
        private val scope = MainScope()
        private val api = GifsApi(webClient())

        /**
         * GIFs matching [query], trending when empty, pages from 1. Resolves to
         * `{ items: { id, title, previewUrl, url, width, height, token }[], hasNext }`; load the
         * URLs through `MediaUrl.gif` and attach with `PostInput.gifToken`.
         */
        @JsStatic
        fun search(query: String, page: Int = 1, signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) { toPlain(GifPage.serializer(), api.search(query, page)) }
    }
}

/** [SongsApi] for JS/TypeScript. Song ids are numbers. */
@JsExport
@JsName("SongsApi")
class SongsApiJs private constructor() {
    companion object {
        private val scope = MainScope()
        private val api = SongsApi(webClient())

        /** Poll a song whose `linksPending` is set first after this many ms... */
        @JsStatic
        val FIRST_POLL_MS: Int = SongsApi.FIRST_POLL_MS.toInt()

        /** ...then double the wait up to this many ms. */
        @JsStatic
        val LAST_POLL_MS: Int = SongsApi.LAST_POLL_MS.toInt()

        /** The song as it is now. Resolves to `Song`. Works signed out. */
        @JsStatic
        fun song(id: Double, signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) { toPlain(PostSong.serializer(), api.song(id.toLong())) }

        /** Songs matching [query] from [index]. Resolves to `{ items, nextIndex }`. */
        @JsStatic
        fun search(query: String, index: Int = 0, signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) { toPlain(SongSearchPage.serializer(), api.search(query, index)) }

        /** Picks a search result for a post or draft. Resolves to the full `Song`; attach its `id` as `songId`. */
        @JsStatic
        fun select(id: Double): Promise<dynamic> =
            scope.abortablePromise(null) { toPlain(PostSong.serializer(), api.select(id.toLong())) }
    }
}

/** [PostImagesApi] for JS/TypeScript. */
@JsExport
@JsName("PostImagesApi")
class PostImagesApiJs private constructor() {
    companion object {
        private val scope = MainScope()
        private val api = PostImagesApi(webClient())

        /** At most this many images per post. */
        @JsStatic
        val MAX_IMAGES: Int = PostImagesApi.MAX_IMAGES

        /** The largest file the server takes, in bytes. */
        @JsStatic
        val MAX_BYTES: Int = PostImagesApi.MAX_BYTES

        /**
         * Uploads a JPEG, PNG or WebP: a `File`, `Blob`, `ArrayBuffer` or `Uint8Array`. [fileName]
         * defaults to the file's name. Resolves to `{ id, width, height, blurhash }`; attach the id
         * with `PostInput.attachmentIds`.
         */
        @JsStatic
        fun upload(data: dynamic, fileName: String? = null, signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) {
                val name = fileName ?: (data.name as? String)
                toPlain(UploadedImage.serializer(), api.upload(bytesOf(data), name))
            }

        /** Drops an uploaded image that won't be posted. */
        @JsStatic
        fun discard(id: String): Promise<Unit> = scope.abortablePromise(null) { api.discard(id) }
    }
}

/** [VoicesApi] for JS/TypeScript. */
@JsExport
@JsName("VoicesApi")
class VoicesApiJs private constructor() {
    companion object {
        private val scope = MainScope()
        private val api = VoicesApi(webClient())

        @JsStatic
        val MAX_AUDIO_BYTES: Int = VoicesApi.MAX_AUDIO_BYTES

        @JsStatic
        val MAX_VOICE_BYTES: Int = VoicesApi.MAX_VOICE_BYTES

        @JsStatic
        val MIN_VOICE_MS: Int = VoicesApi.MIN_VOICE_MS.toInt()

        @JsStatic
        val MAX_VOICE_MS: Int = VoicesApi.MAX_VOICE_MS.toInt()

        /** Audio file extensions the server takes, lowercase without the dot. */
        @JsStatic
        val AUDIO_EXTENSIONS: Array<String> = VoicesApi.AUDIO_EXTENSIONS.toTypedArray()

        /** Audio file types the server takes. */
        @JsStatic
        val AUDIO_TYPES: Array<String> = VoicesApi.AUDIO_TYPES.toTypedArray()

        /** Whether a picked file is an audio file the server takes, by name or type. */
        @JsStatic
        fun isAudioUpload(fileName: String?, contentType: String?): Boolean =
            VoicesApi.isAudioUpload(fileName, contentType)

        /**
         * Uploads a recording (`Blob`, `ArrayBuffer` or `Uint8Array`) of [contentType], e.g.
         * `audio/webm`, and waits until the server has processed it. [jobId] is a UUID; pass the
         * same one when retrying. Resolves to `VoiceDraft` (`{ token, url, durationMs, bytes,
         * waveform, kind, name, bitrate }`); attach it with `PostInput.voiceToken`.
         */
        @JsStatic
        fun uploadVoice(data: dynamic, contentType: String, jobId: String, signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) {
                toPlain(VoiceDraft.serializer(), api.uploadVoice(bytesOf(data), contentType, jobId))
            }

        /**
         * Uploads an audio file (MP3, WAV, FLAC or M4A) and waits until it's processed. [fileName]
         * and [contentType] default to the `File`'s. Resolves to `VoiceDraft`.
         */
        @JsStatic
        fun uploadAudio(
            data: dynamic,
            jobId: String,
            fileName: String? = null,
            contentType: String? = null,
            signal: AbortSignal? = null,
        ): Promise<dynamic> =
            scope.abortablePromise(signal) {
                val name = fileName ?: (data.name as? String) ?: "audio"
                val type = contentType ?: (data.type as? String)?.takeIf { it.isNotEmpty() }
                toPlain(VoiceDraft.serializer(), api.uploadAudio(bytesOf(data), type, name, jobId))
            }

        /** Stops processing an upload that's no longer wanted, e.g. after aborting it. */
        @JsStatic
        fun cancelJob(jobId: String): Promise<Unit> = scope.abortablePromise(null) { api.cancelJob(jobId) }

        /** Drops a processed voice that won't be posted. */
        @JsStatic
        fun discard(token: String): Promise<Unit> = scope.abortablePromise(null) { api.discard(token) }
    }
}

/** [DraftsApi] for JS/TypeScript. Needs a signed-in, approved account. */
@JsExport
@JsName("DraftsApi")
class DraftsApiJs private constructor() {
    companion object {
        private val scope = MainScope()
        private val api = DraftsApi(webClient())

        /** Warn that a draft is deleted soon from this many days left on. */
        @JsStatic
        val EXPIRY_WARNING_DAYS: Int = PostDraft.EXPIRY_WARNING_DAYS

        /** Every draft, most recently saved first. Resolves to `PostDraft[]`. */
        @JsStatic
        fun list(signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) { toPlain(ListSerializer(PostDraft.serializer()), api.list()) }

        /**
         * Saves [input] (`{ content, gif?, poll?, songId?, imageIds? }`) as a new draft, or over
         * draft [id]. Resolves to the saved `PostDraft`.
         */
        @JsStatic
        fun save(input: dynamic, id: String? = null): Promise<dynamic> =
            scope.abortablePromise(null) {
                toPlain(PostDraft.serializer(), api.save(fromPlain(PostDraftInput.serializer(), input), id))
            }

        @JsStatic
        fun delete(id: String): Promise<Unit> = scope.abortablePromise(null) { api.delete(id) }

        /** Whole days until the server deletes [draft], never below 0. [now] defaults to the current time. */
        @JsStatic
        fun daysLeft(draft: dynamic, now: Double? = null): Int =
            fromPlain(PostDraft.serializer(), draft).daysLeft(nowMillis(now))

        /** Whether to warn that [draft] is deleted soon. */
        @JsStatic
        fun expiresSoon(draft: dynamic, now: Double? = null): Boolean =
            fromPlain(PostDraft.serializer(), draft).expiresSoon(nowMillis(now))

        private fun nowMillis(now: Double?): Long = (now ?: kotlin.js.Date.now()).toLong()
    }
}

/** [SuggestionsApi] for JS/TypeScript: autocomplete for the composer. */
@JsExport
@JsName("SuggestionsApi")
class SuggestionsApiJs private constructor() {
    companion object {
        private val scope = MainScope()
        private val api = SuggestionsApi(webClient())

        /** Topics starting with [prefix] (lowercase, without `#`). Resolves to `{ name, count }[]`. */
        @JsStatic
        fun topics(prefix: String, signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) { toPlain(ListSerializer(TopicCount.serializer()), api.topics(prefix)) }

        /** Up to three accounts whose handle contains [query]. Resolves to `User[]`. */
        @JsStatic
        fun mentions(query: String, signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) { toPlain(ListSerializer(User.serializer()), api.mentions(query)) }

        /**
         * Up to 20 accounts whose name or handle matches [query]. Resolves to
         * `{ id, handle, displayName, avatarUrl, bio }[]`.
         */
        @JsStatic
        fun people(query: String, signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) { toPlain(ListSerializer(FoundUser.serializer()), api.people(query)) }
    }
}

/** [VoiceChatsApi] for JS/TypeScript. Start a voice chat with `PostsApi.publish` and `PostInput.voiceChat`. */
@JsExport
@JsName("VoiceChatsApi")
class VoiceChatsApiJs private constructor() {
    companion object {
        private val scope = MainScope()
        private val api = VoiceChatsApi(webClient())

        /** Whether the server has voice chats turned on. */
        @JsStatic
        fun available(signal: AbortSignal? = null): Promise<Boolean> = scope.abortablePromise(signal) { api.available() }
    }
}
