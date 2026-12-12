package cc.ysocial.shared.contract

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Whether the viewer's activity personalizes their feed. `GET /api/feed/preferences` and the
 * response of `PATCH /api/feed/preferences`.
 */
@Serializable
data class FeedPreferences(
    val personalize: Boolean,
    /** Whether the viewer has answered the feed choice yet. Always `true` after a change. */
    val chosen: Boolean = true,
    /** After a change only: how many recorded events were deleted (turning it off deletes them all). */
    val cleared: Int? = null,
)

/** Response of `POST /api/feed/reset`. */
@Serializable
internal data class FeedReset(val cleared: Int)

/** Where in the app an event happened. */
@Serializable
enum class FeedSurface {
    @SerialName("for_you") FOR_YOU,
    @SerialName("following") FOLLOWING,
    @SerialName("latest") LATEST,
    @SerialName("thread") THREAD,
    @SerialName("profile") PROFILE,
    @SerialName("topic") TOPIC,
    @SerialName("search") SEARCH,
    @SerialName("saved") SAVED,
    @SerialName("other") OTHER,
}

/** What the viewer did. Likes, follows and the like are recorded by the server, not sent. */
@Serializable
enum class FeedEventType(internal val needsDuration: Boolean = false) {
    /** The post was at least half visible for 500 ms. */
    @SerialName("impression") IMPRESSION,
    /** The post was visible for [FeedEvent.value] ms. */
    @SerialName("dwell") DWELL(needsDuration = true),
    @SerialName("open") OPEN,
    /** The post's own page was open for [FeedEvent.value] ms. */
    @SerialName("detail_dwell") DETAIL_DWELL(needsDuration = true),
    @SerialName("expand") EXPAND,
    @SerialName("spoiler") SPOILER,
    @SerialName("media_open") MEDIA_OPEN,
    /** A link was opened; [FeedEvent.detail] is its domain, like `example.com`. */
    @SerialName("link_open") LINK_OPEN,
    @SerialName("profile_open") PROFILE_OPEN,
    /** A voice post played for [FeedEvent.value] ms. */
    @SerialName("voice_play") VOICE_PLAY(needsDuration = true),
    @SerialName("share") SHARE,
    /** A topic was opened; [FeedEvent.detail] is its name. The only type without a post. */
    @SerialName("topic_open") TOPIC_OPEN,
}

/** How the device is used; the API derives it from request headers when it's left out. */
@Serializable
enum class FeedClient {
    @SerialName("mobile") MOBILE,
    @SerialName("desktop") DESKTOP,
}

/**
 * One thing the viewer did in the feed. Checked against the API's rules when built, so a batch
 * the API would refuse with `invalid_feed_events` fails here with an [IllegalArgumentException].
 */
@Serializable
data class FeedEvent(
    val type: FeedEventType,
    /** Required for every type except [FeedEventType.TOPIC_OPEN]. */
    val postId: String? = null,
    val surface: FeedSurface,
    /** Position of the post in the list it was shown in, 0 to 9999. */
    val position: Int? = null,
    /** The feed request the post came from (UUID), when known. */
    val requestId: String? = null,
    /** Numbers the session's events from 0; the API drops repeats of a number. */
    val seq: Int,
    /** Milliseconds, 0 to 3,600,000; required for the duration types. */
    val value: Int? = null,
    /** The domain for [FeedEventType.LINK_OPEN], the topic for [FeedEventType.TOPIC_OPEN]. */
    val detail: String? = null,
    /** When it happened, ISO 8601 with an offset, e.g. `Instant.toString()`. */
    val at: String,
) {
    init {
        require(seq >= 0) { "seq must not be negative" }
        require(position == null || position in 0..MAX_POSITION) { "position must be 0..$MAX_POSITION" }
        require(value == null || value in 0..MAX_VALUE_MS) { "value must be 0..$MAX_VALUE_MS" }
        require(postId != null || type == FeedEventType.TOPIC_OPEN) { "$type needs a postId" }
        require(!type.needsDuration || value != null) { "$type needs a value" }
        when (type) {
            FeedEventType.LINK_OPEN ->
                require(detail != null && detail.length <= MAX_DETAIL && DOMAIN.matches(detail)) { "link_open needs a domain as detail" }
            FeedEventType.TOPIC_OPEN ->
                require(!detail.isNullOrBlank() && detail.length <= MAX_DETAIL) { "topic_open needs a topic as detail" }
            else -> require(detail == null) { "$type takes no detail" }
        }
    }

    private companion object {
        const val MAX_POSITION = 9_999
        const val MAX_VALUE_MS = 3_600_000
        const val MAX_DETAIL = 253
        val DOMAIN = Regex("""^[a-z0-9-]+(\.[a-z0-9-]+)*$""")
    }
}

/** Body of `POST /api/feed/events`: 1 to [MAX_EVENTS] events of one session. */
@Serializable
data class FeedEventBatch(
    /** A random UUID per app session, kept for the session's lifetime. */
    val sessionId: String,
    val events: List<FeedEvent>,
    val client: FeedClient? = null,
) {
    init {
        require(events.size in 1..MAX_EVENTS) { "a batch holds 1..$MAX_EVENTS events" }
    }

    companion object {
        const val MAX_EVENTS = 50
    }
}
