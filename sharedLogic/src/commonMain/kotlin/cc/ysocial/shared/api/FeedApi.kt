package cc.ysocial.shared.api

import cc.ysocial.shared.contract.FeedPage
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.http.encodeURLPathPart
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
     */
    suspend fun following(cursor: String? = null): FeedPage =
        client.get("api/feed/following") { cursor?.let { parameter("cursor", it) } }.decode<FeedPage>()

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
}

@Serializable
private data class TopicResponse(val topic: TopicTotal)

@Serializable
private data class TopicTotal(val posts: Int)
