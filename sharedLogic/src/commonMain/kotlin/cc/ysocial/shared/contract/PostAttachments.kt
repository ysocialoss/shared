@file:OptIn(ExperimentalTime::class)

package cc.ysocial.shared.contract

import cc.ysocial.shared.contract.serialization.LenientListSerializer
import cc.ysocial.shared.contract.serialization.OrNullSerializer
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * What a post can carry besides its text. A post has at most one of gif, voice, song and poll,
 * up to four images, and may quote another post. Each part decodes on its own: one that fails
 * to decode is left out instead of dropping the whole post.
 */

/**
 * An attached image. Load it through [cc.ysocial.shared.network.MediaUrl.postImage]. [width] and
 * [height] are in pixels and [blurhash] is a placeholder to show while it loads; all three are
 * missing for images the server hasn't measured.
 */
@Serializable
data class PostImage(
    val id: String,
    val width: Int? = null,
    val height: Int? = null,
    val blurhash: String? = null,
) {
    /** Width / height, or null when the size isn't known. */
    val aspectRatio: Float?
        get() {
            val w = width ?: return null
            val h = height ?: return null
            return if (w > 0 && h > 0) w.toFloat() / h else null
        }
}

/** A GIF from the GIF search. Load [url] through [cc.ysocial.shared.network.MediaUrl.gif]. */
@Serializable
data class PostGif(val url: String, val title: String = "GIF")

/**
 * A recorded voice message, or an uploaded audio file ([isAudioFile]). [url] is a path on the API;
 * resolve it with [cc.ysocial.shared.network.MediaUrl.resolve]. The server supports range requests,
 * so it can be streamed.
 */
@Serializable
data class PostVoice(
    val url: String,
    val durationMs: Long,
    val bytes: Long = 0,
    /** 48 levels from 0 to 100, for drawing a waveform. Missing on older recordings. */
    val waveform: List<Int>? = null,
    /** `voice` or `audio`; missing means `voice`. */
    val kind: String? = null,
    /** The uploaded file's name, for audio files. */
    val name: String? = null,
    /** In kbit/s, for audio files. */
    val bitrate: Int? = null,
) {
    val isAudioFile: Boolean get() = kind == "audio"
}

/**
 * A song from Deezer. [duration] is in seconds. When [hasPreview], a 30 second preview streams
 * from [cc.ysocial.shared.network.MediaUrl.songPreview]; the cover comes from
 * [cc.ysocial.shared.network.MediaUrl.songCover].
 */
@Serializable
data class PostSong(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String? = null,
    val coverMd5: String? = null,
    val duration: Int = 0,
    val explicit: Boolean = false,
    val hasPreview: Boolean = false,
    val deezerUrl: String,
    /** The song on other services, by service name (e.g. `spotify`, `appleMusic`); always has `deezer`. */
    val links: Map<String, String> = emptyMap(),
    /** Whether [links] covers all services yet; while [linksPending], more are being looked up. */
    val linksResolved: Boolean = false,
    val linksPending: Boolean = false,
) {
    /** [links] on the services clients know, most popular first. Unknown services are left out. */
    val services: List<SongLink>
        get() = SongService.entries.mapNotNull { service ->
            links[service.id]?.takeIf { it.startsWith("https://") }?.let { SongLink(service, it) }
        }
}

/** Where a song can be opened. */
data class SongLink(val service: SongService, val url: String)

/** The music services the API links songs to, by their key in [PostSong.links]. */
enum class SongService(val id: String, val displayName: String) {
    Spotify("spotify", "Spotify"),
    AppleMusic("appleMusic", "Apple Music"),
    SoundCloud("soundcloud", "SoundCloud"),
    Deezer("deezer", "Deezer"),
    Tidal("tidal", "TIDAL"),
    YouTubeMusic("youtubeMusic", "YouTube Music"),
    AmazonMusic("amazonMusic", "Amazon Music"),
    YouTube("youtube", "YouTube"),
    Pandora("pandora", "Pandora"),
    Napster("napster", "Napster"),
    Yandex("yandex", "Yandex Music"),
    Anghami("anghami", "Anghami"),
    Boomplay("boomplay", "Boomplay"),
    Audius("audius", "Audius"),
    Audiomack("audiomack", "Audiomack"),
    ITunes("itunes", "iTunes"),
    AmazonStore("amazonStore", "Amazon"),
}

/**
 * A poll with its current results. [selectedOption] is the viewer's vote (an index into
 * [options]), null when they haven't voted or are signed out. In an [anonymous] poll nobody can
 * see who voted for what.
 */
@Serializable
data class PostPoll(
    val title: String,
    val options: List<PollOption>,
    val anonymous: Boolean = false,
    val selectedOption: Int? = null,
) {
    val totalVotes: Int get() = options.sumOf { it.votes }

    /** The share of votes [option] has, from 0 to 1. */
    fun share(option: PollOption): Float = totalVotes.let { if (it == 0) 0f else option.votes.toFloat() / it }
}

@Serializable
data class PollOption(val label: String, val votes: Int = 0)

/**
 * The post a quote post embeds. [post] is null when that post was deleted, hidden, or its author
 * banned: show it as unavailable.
 */
@Serializable
data class PostQuote(
    @Serializable(with = QuotedPostOrNullSerializer::class)
    val post: QuotedPost? = null,
)

/**
 * A quoted post, one level deep: it carries its attachments, but a poll only as its title and a
 * quote of its own only as [isQuote].
 */
@Serializable
data class QuotedPost(
    val id: String,
    val author: User,
    val content: String = "",
    val createdAt: String,
    val editedAt: String? = null,
    val parentId: String? = null,
    val imageIds: List<String> = emptyList(),
    @SerialName("images")
    @Serializable(with = PostImageListSerializer::class)
    val imageDetails: List<PostImage> = emptyList(),
    @Serializable(with = PostGifOrNullSerializer::class)
    val gif: PostGif? = null,
    @Serializable(with = PostSongOrNullSerializer::class)
    val song: PostSong? = null,
    val pollTitle: String? = null,
    val isQuote: Boolean = false,
    @Serializable(with = PostMentionListSerializer::class)
    val mentions: List<PostMention> = emptyList(),
) {
    init {
        require(runCatching { Instant.parse(createdAt) }.isSuccess) { "QuotedPost.createdAt must be ISO 8601, was '$createdAt'" }
    }

    /** The attached images, in order. */
    val images: List<PostImage> get() = attachedImages(imageIds, imageDetails)

    val createdAtMillis: Long get() = Instant.parse(createdAt).toEpochMilliseconds()
}

/** Who a reply answers, so a reply shown outside its thread still has context. */
@Serializable
data class ReplyTo(val id: String, val handle: String, val displayName: String)

/**
 * A live voice chat started as a post; the post's text is its title. [audience] is `public`,
 * `friends` or `people` (invited only).
 */
@Serializable
data class PostVoiceChat(
    val audience: String,
    val hostId: String,
    val participantCount: Int = 0,
    val startedAt: String,
    val endedAt: String? = null,
) {
    val isLive: Boolean get() = endedAt == null
}

/**
 * An `@mention` in a post's text. [username] is the handle as written in the text (lowercase);
 * [handle] is the account's current one, which differs after a rename.
 */
@Serializable
data class PostMention(val id: String, val handle: String, val username: String)

/** [ids] in order, each with its details where the server sent them. */
internal fun attachedImages(ids: List<String>, details: List<PostImage>): List<PostImage> {
    val byId = details.associateBy { it.id }
    return ids.map { id -> byId[id] ?: PostImage(id) }
}

internal object PostImageListSerializer : LenientListSerializer<PostImage>(PostImage.serializer())

internal object PostMentionListSerializer : LenientListSerializer<PostMention>(PostMention.serializer())

internal object PostGifOrNullSerializer : OrNullSerializer<PostGif>(PostGif.serializer())

internal object PostVoiceOrNullSerializer : OrNullSerializer<PostVoice>(PostVoice.serializer())

internal object PostSongOrNullSerializer : OrNullSerializer<PostSong>(PostSong.serializer())

internal object PostPollOrNullSerializer : OrNullSerializer<PostPoll>(PostPoll.serializer())

internal object PostQuoteOrNullSerializer : OrNullSerializer<PostQuote>(PostQuote.serializer())

internal object QuotedPostOrNullSerializer : OrNullSerializer<QuotedPost>(QuotedPost.serializer())

internal object ReplyToOrNullSerializer : OrNullSerializer<ReplyTo>(ReplyTo.serializer())

internal object PostVoiceChatOrNullSerializer : OrNullSerializer<PostVoiceChat>(PostVoiceChat.serializer())
