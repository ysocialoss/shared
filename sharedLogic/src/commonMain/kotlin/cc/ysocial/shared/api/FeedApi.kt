package cc.ysocial.shared.api

import cc.ysocial.shared.contract.FeedPage
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The home feeds, 20 posts per page. Pass a page's `nextCursor` to get the one after it. */
class FeedApi(private val client: HttpClient) {

    /** `GET /api/posts`: everyone's posts, plus replies someone reposted. Works signed out. */
    suspend fun latest(cursor: String? = null): FeedPage =
        client.get("api/posts") { cursor?.let { parameter("cursor", it) } }.decode<FeedPage>()

    /**
     * `GET /api/feed/following`: posts and reposts from accounts the viewer follows, and their own.
     * Needs an approved account: `ApiError(401, "sign_in_required")` signed out,
     * `ApiError(403, "approval_required")` on the waitlist.
     *
     * With [anchor], the id of a post in this feed, the page starts at that post, to continue where
     * someone stopped reading. Fails with `ApiError(404, "feed_anchor_not_found")` once it's gone.
     */
    suspend fun following(cursor: String? = null, anchor: String? = null): FeedPage =
        client.get("api/feed/following") {
            cursor?.let { parameter("cursor", it) }
            anchor?.let { parameter("anchor", it) }
        }.decode<FeedPage>()

    /** `GET /api/topics`: the most used topics of the last 24 hours, most used first. */
    suspend fun trendingTopics(): List<TopicCount> = client.get("api/topics").decode<TrendingTopics>().topics

    /**
     * `POST /api/feed/events`: what the viewer looked at, at most 50 [events] at a time. Only counted
     * for people who chose a personalised feed. [sessionId] is a UUID for this run of the app.
     */
    suspend fun sendEvents(sessionId: String, events: List<FeedEvent>) {
        require(events.size in 1..MAX_FEED_EVENTS) { "a batch holds 1..$MAX_FEED_EVENTS events" }
        client.post("api/feed/events") {
            // Counts the app as a phone, not a desktop browser.
            header("Sec-CH-UA-Mobile", "?1")
            contentType(ContentType.Application.Json)
            setBody(FeedEvents(sessionId, "mobile", events))
            timeout { requestTimeoutMillis = 10_000 }
        }
    }

    /**
     * `GET /api/posts?topic=`: the posts and replies that use a topic, newest first. [topic] is its
     * name without `#`; an impossible one fails with `ApiError(400, "invalid_topic")`. Works signed out.
     */
    suspend fun topic(topic: String, cursor: String? = null): FeedPage =
        client.get("api/posts") {
            parameter("topic", topic)
            cursor?.let { parameter("cursor", it) }
        }.decode<FeedPage>()

    /** `GET /api/topics/:name`: how many posts and replies use [topic]; 0 for one nobody has used. */
    suspend fun topicPostCount(topic: String): Int =
        client.get("api/topics/${topic.encodeURLPathPart()}").decode<TopicResponse>().topic.posts

    /** `GET /api/feed/preferences`: whether the viewer's activity is used to suggest posts. */
    suspend fun personalized(): Boolean = preferences().personalize

    /** `GET /api/feed/preferences`, with whether the viewer has answered the feed choice yet. */
    suspend fun preferences(): FeedPreferences = client.get("api/feed/preferences").decode<FeedPreferences>()

    /** `PATCH /api/feed/preferences`. Returns the setting as saved. */
    suspend fun setPersonalized(personalize: Boolean): Boolean = updatePreferences(personalize).personalize

    /**
     * `PATCH /api/feed/preferences`: answers the feed choice, or changes it. Turning it off deletes
     * the recorded activity; [FeedPreferences.cleared] says how much.
     */
    suspend fun updatePreferences(personalize: Boolean): FeedPreferences =
        client.patch("api/feed/preferences") {
            contentType(ContentType.Application.Json)
            setBody(PreferencesRequest(personalize))
            timeout { requestTimeoutMillis = 10_000 }
        }.decode<FeedPreferences>()

    /** `POST /api/feed/reset`: forgets what the viewer looked at. Returns how many records were deleted. */
    suspend fun clearActivity(): Int =
        client.post("api/feed/reset") { timeout { requestTimeoutMillis = 15_000 } }.decode<Cleared>().cleared
}

/** Where in the app a post was seen. */
@Serializable
enum class FeedSurface(val id: String) {
    @SerialName("for_you") ForYou("for_you"),
    @SerialName("following") Following("following"),
    @SerialName("latest") Latest("latest"),
    @SerialName("thread") Thread("thread"),
    @SerialName("profile") Profile("profile"),
    @SerialName("topic") Topic("topic"),
    @SerialName("search") Search("search"),
    @SerialName("saved") Saved("saved"),
    @SerialName("other") Other("other"),
}

/** A place in a feed: the [position] of a post on a [surface], from the feed request [requestId] (UUID). */
data class FeedContext(val surface: FeedSurface, val position: Int? = null, val requestId: String? = null) {
    /** As sent along when the viewer does something with the post. */
    val header: String get() = "${surface.id} ${position ?: "-"} ${requestId ?: "-"}"
}

@Serializable
enum class FeedEventType(internal val needsDuration: Boolean = false) {
    /** A post was on screen; the value is its height in percent of the screen. */
    @SerialName("impression") Impression,

    /** How long it stayed on screen, in milliseconds. */
    @SerialName("dwell") Dwell(needsDuration = true),
    @SerialName("open") Open,

    /** How long its own view was open, in milliseconds. */
    @SerialName("detail_dwell") DetailDwell(needsDuration = true),
    @SerialName("expand") Expand,
    @SerialName("spoiler") Spoiler,
    @SerialName("media_open") MediaOpen,

    /** The detail is the link's domain. */
    @SerialName("link_open") LinkOpen,
    @SerialName("profile_open") ProfileOpen,

    /** How long a voice message or song was played, in milliseconds. */
    @SerialName("voice_play") VoicePlay(needsDuration = true),
    @SerialName("share") Share,

    /** The detail is the topic's name. */
    @SerialName("topic_open") TopicOpen,
}

/**
 * Something the viewer did with a post in a feed. [at] is ISO 8601; [seq] counts up within a session.
 * [requestId] is the feed request the post came from (UUID), when known. Checked against the API's
 * rules when built, so an event the API would refuse fails here with an [IllegalArgumentException].
 */
@Serializable
data class FeedEvent(
    val type: FeedEventType,
    val postId: String? = null,
    val surface: FeedSurface,
    val position: Int? = null,
    val seq: Int,
    val value: Long? = null,
    val detail: String? = null,
    val at: String,
    val requestId: String? = null,
) {
    init {
        require(seq >= 0) { "seq must not be negative" }
        require(position == null || position in 0..MAX_POSITION) { "position must be 0..$MAX_POSITION" }
        require(value == null || value in 0..MAX_VALUE_MS) { "value must be 0..$MAX_VALUE_MS" }
        require(postId != null || type == FeedEventType.TopicOpen) { "$type needs a postId" }
        require(!type.needsDuration || value != null) { "$type needs a value" }
        when (type) {
            FeedEventType.LinkOpen ->
                require(detail != null && detail.length <= MAX_DETAIL && DOMAIN.matches(detail)) { "link_open needs a domain as detail" }
            FeedEventType.TopicOpen ->
                require(!detail.isNullOrBlank() && detail.length <= MAX_DETAIL) { "topic_open needs a topic as detail" }
            else -> require(detail == null) { "$type takes no detail" }
        }
    }

    private companion object {
        const val MAX_POSITION = 9_999
        const val MAX_VALUE_MS = 3_600_000L
        const val MAX_DETAIL = 253
        val DOMAIN = Regex("""^[a-z0-9-]+(\.[a-z0-9-]+)*$""")
    }
}

/** At most this many events go in one [FeedApi.sendEvents] call. */
const val MAX_FEED_EVENTS = 50

/** Whether the viewer's activity personalizes their feed. */
@Serializable
data class FeedPreferences(
    val personalize: Boolean,
    /** Whether the viewer has answered the feed choice yet. Always `true` after a change. */
    val chosen: Boolean = true,
    /** After a change only: how many recorded events were deleted (turning it off deletes them all). */
    val cleared: Int? = null,
)

@Serializable
private data class FeedEvents(val sessionId: String, val client: String, val events: List<FeedEvent>)

@Serializable
private data class TrendingTopics(val topics: List<TopicCount> = emptyList())

@Serializable
private data class PreferencesRequest(val personalize: Boolean)

@Serializable
private data class Cleared(val cleared: Int)

@Serializable
private data class TopicResponse(val topic: TopicTotal)

@Serializable
private data class TopicTotal(val posts: Int)
