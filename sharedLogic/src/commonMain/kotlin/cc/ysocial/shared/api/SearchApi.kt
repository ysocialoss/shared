package cc.ysocial.shared.api

import cc.ysocial.shared.contract.FeedPage
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import kotlinx.serialization.Serializable
import cc.ysocial.shared.contract.EveStar
import cc.ysocial.shared.contract.EveStarOrNullSerializer
import cc.ysocial.shared.contract.Paint
import cc.ysocial.shared.contract.PaintOrNullSerializer

/** Someone found by a search. */
@Serializable
data class SearchUser(
    val id: String,
    val handle: String,
    val displayName: String,
    val avatarUrl: String? = null,
    @Serializable(with = PaintOrNullSerializer::class)
    val paint: Paint? = null,
    @Serializable(with = EveStarOrNullSerializer::class)
    val eveStar: EveStar? = null,
    val bio: String = "",
    val followerCount: Int = 0,
)

/** The best few people and topics for a search, and whether there are more of each. */
@Serializable
data class SearchOverview(
    val users: List<SearchUser> = emptyList(),
    val topics: List<TopicCount> = emptyList(),
    val moreUsers: Boolean = false,
    val moreTopics: Boolean = false,
)

@Serializable
data class SearchUsersPage(val users: List<SearchUser> = emptyList(), val nextCursor: String? = null)

@Serializable
data class SearchTopicsPage(val topics: List<TopicCount> = emptyList(), val nextCursor: String? = null)

/**
 * Narrows a post search. [from] (inclusive) and [to] (exclusive) are ISO 8601 with an offset;
 * [user] is a handle.
 */
data class PostSearchFilters(
    val from: String? = null,
    val to: String? = null,
    val user: String? = null,
    val oldestFirst: Boolean = false,
) {
    /** Whether these find posts on their own, without any text. */
    val narrowsPosts: Boolean get() = from != null || to != null || user != null
}

/** Search for people, topics and posts. Works signed out; rate limited per address. */
class SearchApi(private val client: HttpClient) {

    /** `GET /api/search?q=`: the best three people and topics. */
    suspend fun overview(query: String): SearchOverview =
        client.get("api/search") { parameter("q", query) }.decode()

    /** `GET /api/search?type=users&q=`: 20 people per page, best matches first. */
    suspend fun users(query: String, cursor: String? = null): SearchUsersPage =
        client.get("api/search") {
            parameter("type", "users")
            parameter("q", query)
            cursor?.let { parameter("cursor", it) }
        }.decode()

    /** `GET /api/search?type=topics&q=`: 20 topics per page, best matches first. */
    suspend fun topics(query: String, cursor: String? = null): SearchTopicsPage =
        client.get("api/search") {
            parameter("type", "topics")
            parameter("q", query)
            cursor?.let { parameter("cursor", it) }
        }.decode()

    /**
     * `GET /api/posts?q=`: posts and replies matching [query] and [filters]. Leave [query] null to
     * search by filters alone. Fails with `ApiError(400, "invalid_search")` for an impossible search.
     */
    suspend fun posts(query: String?, filters: PostSearchFilters = PostSearchFilters(), cursor: String? = null): FeedPage =
        client.get("api/posts") {
            query?.let { parameter("q", it) }
            filters.from?.let { parameter("from", it) }
            filters.to?.let { parameter("to", it) }
            filters.user?.let { parameter("user", it) }
            if (filters.oldestFirst) parameter("sort", "oldest")
            cursor?.let { parameter("cursor", it) }
        }.decode()

    companion object {
        /** The longest text the server searches for. */
        const val MAX_LENGTH = 100

        private const val MIN_LENGTH = 2

        /** [query] without leading `@` or `#`, with single spaces: what's actually searched for. */
        fun term(query: String): String = query.trimStart { it == '@' || it == '#' || it.isWhitespace() }
            .replace(Regex("\\s+"), " ").trim()

        /** Whether [query] is long enough to search for. */
        fun isSearchable(query: String): Boolean {
            val term = term(query)
            val length = term.count { !it.isLowSurrogate() }
            return length >= MIN_LENGTH && term.any { it.isLetterOrDigit() || it == '_' || it.isSurrogate() }
        }
    }
}
