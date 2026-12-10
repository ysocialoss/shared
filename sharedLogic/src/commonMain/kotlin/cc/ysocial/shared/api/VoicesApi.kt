package cc.ysocial.shared.api

import cc.ysocial.shared.network.ApiError
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.encodeURLParameter
import io.ktor.http.encodeURLPathPart
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable

/**
 * A processed voice message or audio file, ready to post with [PostInput.voiceToken]. [waveform]
 * has 48 levels from 0 to 100. [kind] is `voice` or `audio`.
 */
@Serializable
data class VoiceDraft(
    val token: String,
    val url: String,
    val durationMs: Long,
    val bytes: Long = 0,
    val waveform: List<Int>? = null,
    val kind: String? = null,
    val name: String? = null,
    val bitrate: Int? = null,
) {
    val isAudioFile: Boolean get() = kind == "audio"
}

/** An upload being processed: done with a [VoiceDraft], or still [pending]. */
@Serializable
internal data class VoiceJob(
    val pending: Boolean = false,
    val token: String? = null,
    val url: String? = null,
    val durationMs: Long = 0,
    val bytes: Long = 0,
    val waveform: List<Int>? = null,
    val kind: String? = null,
    val name: String? = null,
    val bitrate: Int? = null,
) {
    fun draft(): VoiceDraft? {
        if (pending) return null
        val token = token ?: return null
        val url = url ?: return null
        return VoiceDraft(token, url, durationMs, bytes, waveform, kind, name, bitrate)
    }
}

/**
 * Voice messages and audio files for posts. The server converts an upload in the background;
 * [uploadVoice] and [uploadAudio] wait for that. A processed voice that isn't posted should be
 * dropped with [discard].
 */
class VoicesApi(
    private val client: HttpClient,
    private val pollMs: Long = 3_000,
) {

    /**
     * `POST /api/voices`: a recording of 2 seconds to 10 minutes and at most 20 MB, as WebM, Ogg,
     * MP4/M4A or WAV ([contentType], e.g. `audio/mp4`). [jobId] is a UUID; pass the same one when
     * retrying. Fails with e.g. `ApiError(400, "voice_too_short")` or `"voice_too_long"`.
     */
    suspend fun uploadVoice(bytes: ByteArray, contentType: String, jobId: String): VoiceDraft {
        val first = client.post("api/voices") {
            setBody(ByteArrayContent(bytes, ContentType.parse(contentType)))
            header("Idempotency-Key", jobId)
            timeout { requestTimeoutMillis = 120_000 }
        }.decode<VoiceJob>()
        return finish(first, jobId)
    }

    /**
     * `POST /api/voices/audio`: an MP3, WAV, FLAC or M4A file of at most [MAX_AUDIO_BYTES], shown
     * with [fileName] (its extension is dropped). [jobId] is a UUID; pass the same one when retrying.
     */
    suspend fun uploadAudio(bytes: ByteArray, contentType: String?, fileName: String, jobId: String): VoiceDraft {
        val first = client.post("api/voices/audio") {
            setBody(
                ByteArrayContent(
                    bytes,
                    contentType?.let { runCatching { ContentType.parse(it) }.getOrNull() } ?: ContentType.Application.OctetStream,
                ),
            )
            header("Idempotency-Key", jobId)
            header("X-Audio-Name", fileName.take(200).encodeURLParameter())
            timeout { requestTimeoutMillis = 120_000 }
        }.decode<VoiceJob>()
        return finish(first, jobId)
    }

    /** `DELETE /api/voices/jobs/:id`: stops processing an upload that's no longer wanted. */
    suspend fun cancelJob(jobId: String) {
        client.delete("api/voices/jobs/${jobId.encodeURLPathPart()}") { timeout { requestTimeoutMillis = 10_000 } }
    }

    /** `DELETE /api/voices`: drops a processed voice that won't be posted. */
    suspend fun discard(token: String) {
        client.delete("api/voices") {
            contentType(ContentType.Application.Json)
            setBody(DiscardRequest(token))
            timeout { requestTimeoutMillis = 10_000 }
        }
    }

    private suspend fun finish(first: VoiceJob, jobId: String): VoiceDraft {
        var job = first
        while (job.pending) {
            delay(pollMs)
            job = try {
                client.get("api/voices/jobs/${jobId.encodeURLPathPart()}") {
                    timeout { requestTimeoutMillis = 10_000 }
                }.decode()
            } catch (failure: ApiError) {
                // A replica from the previous release may still be draining.
                if (failure.status == 404 && failure.code == "route_not_found") {
                    throw ApiError(503, "voice_processing_unavailable", failure.endpoint, failure)
                }
                throw failure
            }
        }
        return job.draft() ?: throw ApiError(502, ApiError.UNEXPECTED_RESPONSE, "POST api/voices")
    }

    @Serializable
    private data class DiscardRequest(val token: String)

    companion object {
        /** The largest audio file the server takes. */
        const val MAX_AUDIO_BYTES = 50 * 1024 * 1024

        /** The largest recording the server takes. */
        const val MAX_VOICE_BYTES = 20 * 1024 * 1024

        /** The shortest recording the server takes. */
        const val MIN_VOICE_MS = 2_000L

        /** The longest recording the server takes. */
        const val MAX_VOICE_MS = 10 * 60_000L

        /** Audio file extensions the server takes. */
        val AUDIO_EXTENSIONS = setOf("mp3", "wav", "wave", "flac", "m4a")

        /** Audio file types the server takes. */
        val AUDIO_TYPES = setOf(
            "audio/mpeg", "audio/mp3", "audio/wav", "audio/x-wav", "audio/wave", "audio/vnd.wave",
            "audio/flac", "audio/x-flac", "audio/mp4", "audio/m4a", "audio/x-m4a",
        )

        /** Whether a picked file is an audio file the server takes, by name or type. */
        fun isAudioUpload(fileName: String?, contentType: String?): Boolean =
            fileName?.substringAfterLast('.', "")?.lowercase() in AUDIO_EXTENSIONS ||
                contentType?.lowercase() in AUDIO_TYPES
    }
}
