package cc.ysocial.shared.contract

import kotlinx.serialization.Serializable

/**
 * One page of a feed: `GET /api/posts` (latest) and `GET /api/feed/following`. Newest activity
 * first; a reposted post appears once, at its newest repost, with [repostedBy] saying who.
 * Posts that fail to decode are left out.
 */
@Serializable
data class FeedPage(
    @Serializable(with = PostListSerializer::class)
    val posts: List<Post> = emptyList(),
    /** For posts that are here because of a repost, by post id. */
    val repostedBy: Map<String, RepostContext> = emptyMap(),
    /** Pass to the next call for the following page; `null` at the end. Opaque. */
    val nextCursor: String? = null,
    /** The server's clock when the page was made (ISO 8601), e.g. for "5 min ago" despite device clock skew. */
    val serverNow: String? = null,
)

/** Response of `GET /api/posts/states`. */
@Serializable
data class PostStates(
    @Serializable(with = PostListSerializer::class)
    val posts: List<Post> = emptyList(),
    val hiddenIds: List<String> = emptyList(),
)

/** Response of `GET /api/posts/:id/thread`. */
@Serializable
data class PostThread(
    val post: Post,
    @Serializable(with = PostListSerializer::class)
    val ancestors: List<Post> = emptyList(),
    @Serializable(with = PostListSerializer::class)
    val replies: List<Post> = emptyList(),
    val truncated: Boolean = false,
)
