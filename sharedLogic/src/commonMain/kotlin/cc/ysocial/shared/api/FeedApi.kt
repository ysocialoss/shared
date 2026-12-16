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
    suspend fun personalized(): Boolean = client.get("api/feed/preferences").decode<FeedPreferences>().personalize

    /** `PATCH /api/feed/preferences`. Returns the setting as saved. */
    suspend fun setPersonalized(personalize: Boolean): Boolean =
        client.patch("api/feed/preferences") {
            contentType(ContentType.Application.Json)
            setBody(FeedPreferences(personalize))
            timeout { requestTimeoutMillis = 10_000 }
        }.decode<FeedPreferences>().personalize

    /** `POST /api/feed/reset`: forgets what the viewer looked at. Returns how many records were deleted. */
    suspend fun clearActivity(): Int =
        client.post("api/feed/reset") { timeout { requestTimeoutMillis = 15_000 } }.decode<Cleared>().cleared
}

/** Where in the app a post was seen. */
@Serializable
enum class FeedSurface(val id: String) {
    @SerialName("following") Following("following"),
    @SerialName("latest") Latest("latest"),
    @SerialName("thread") Thread("thread"),
    @SerialName("profile") Profile("profile"),
    @SerialName("topic") Topic("topic"),
    @SerialName("search") Search("search"),
    @SerialName("saved") Saved("saved"),
    @SerialName("other") Other("other"),
}

/** A place in a feed: the [position] of a post on a [surface]. */
data class FeedContext(val surface: FeedSurface, val position: Int? = null) {
    /** As sent along when the viewer does something with the post. */
    val header: String get() = "${surface.id} ${position ?: "-"} -"
}

@Serializable
enum class FeedEventType {
    /** A post was on screen; the value is its height in percent of the screen. */
    @SerialName("impression") Impression,

    /** How long it stayed on screen, in milliseconds. */
    @SerialName("dwell") Dwell,
    @SerialName("open") Open,

    /** How long its own view was open, in milliseconds. */
    @SerialName("detail_dwell") DetailDwell,
    @SerialName("expand") Expand,
    @SerialName("spoiler") Spoiler,
    @SerialName("media_open") MediaOpen,

    /** The detail is the link's domain. */
    @SerialName("link_open") LinkOpen,
    @SerialName("profile_open") ProfileOpen,

    /** How long a voice message or song was played, in milliseconds. */
    @SerialName("voice_play") VoicePlay,
    @SerialName("share") Share,

    /** The detail is the topic's name. */
    @SerialName("topic_open") TopicOpen,
}

/** Something the viewer did with a post in a feed. [at] is ISO 8601; [seq] counts up within a session. */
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
)

@Serializable
private data class FeedEvents(val sessionId: String, val client: String, val events: List<FeedEvent>)

@Serializable
private data class TrendingTopics(val topics: List<TopicCount> = emptyList())

@Serializable
private data class FeedPreferences(val personalize: Boolean)

@Serializable
private data class Cleared(val cleared: Int)

@Serializable
private data class TopicResponse(val topic: TopicTotal)

@Serializable
private data class TopicTotal(val posts: Int)
