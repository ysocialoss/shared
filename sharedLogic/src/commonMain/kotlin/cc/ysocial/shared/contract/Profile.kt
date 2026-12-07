@file:OptIn(ExperimentalTime::class)

package cc.ysocial.shared.contract

import cc.ysocial.shared.contract.serialization.LenientListSerializer
import cc.ysocial.shared.contract.serialization.OrNullSerializer
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import kotlinx.serialization.Serializable

/**
 * Response of `GET /api/profiles/:handle`: the profile and the first page of each of its tabs.
 * Posts that fail to decode are left out rather than failing the whole page.
 */
@Serializable
data class ProfilePage(
    val profile: Profile,
    @Serializable(with = PostOrNullSerializer::class)
    val pinnedPost: Post? = null,
    val isFollowing: Boolean = false,
    val isFollowedBy: Boolean = false,
    /** The viewer blocks this profile, or is blocked by it. The tabs are empty then. */
    val blocking: Boolean = false,
    val blockedBy: Boolean = false,
    @Serializable(with = PostListSerializer::class)
    val posts: List<Post> = emptyList(),
    @Serializable(with = ReplyThreadListSerializer::class)
    val replies: List<ReplyThread> = emptyList(),
    /** Plain reposts and the person's own quote posts, newest first. */
    @Serializable(with = PostListSerializer::class)
    val reposts: List<Post> = emptyList(),
    /** Who reposted each post in [reposts], by post id. */
    val repostedBy: Map<String, RepostContext> = emptyMap(),
)

/** A public profile. Times are ISO 8601. */
@Serializable
data class Profile(
    val id: String,
    val handle: String,
    val displayName: String,
    val avatarUrl: String? = null,
    val bannerUrl: String? = null,
    val bio: String = "",
    val pronouns: String = "",
    val followerCount: Int = 0,
    val followingCount: Int = 0,
    val postCount: Int = 0,
    val createdAt: String,
    /** Set when the account is banned; the tabs are empty then. */
    val bannedAt: String? = null,
    val banReason: String? = null,
) {
    init {
        requireIsoTime(createdAt, "Profile.createdAt")
    }

    /** When the account was created, in milliseconds since the epoch. */
    val createdAtMillis: Long get() = Instant.parse(createdAt).toEpochMilliseconds()
}

/** A post as shown in feeds and on profiles. Only the fields the clients use so far. */
@Serializable
data class Post(
    val id: String,
    val author: User,
    val content: String = "",
    val createdAt: String,
    /** The post this one replies to, if any. */
    val parentId: String? = null,
    val likes: Int = 0,
    val replies: Int = 0,
    val reposts: Int = 0,
    /** Whether the viewer has liked / reposted it. */
    val liked: Boolean = false,
    val reposted: Boolean = false,
) {
    init {
        requireIsoTime(createdAt, "Post.createdAt")
    }

    /** When the post was written, in milliseconds since the epoch. */
    val createdAtMillis: Long get() = Instant.parse(createdAt).toEpochMilliseconds()
}

/** A reply and the visible posts above it, from the thread's root down to the direct parent. */
@Serializable
data class ReplyThread(
    val post: Post,
    @Serializable(with = PostListSerializer::class)
    val thread: List<Post> = emptyList(),
) {
    /** The post this reply answers, if it is still visible. */
    val parent: Post? get() = thread.lastOrNull()
}

/** Why a post is in a list as a repost: who reposted it, and how many others the viewer may see did too. */
@Serializable
data class RepostContext(val by: User, val others: Int = 0)

private fun requireIsoTime(value: String, field: String) =
    require(runCatching { Instant.parse(value) }.isSuccess) { "$field must be ISO 8601, was '$value'" }

internal object PostListSerializer : LenientListSerializer<Post>(Post.serializer())

internal object PostOrNullSerializer : OrNullSerializer<Post>(Post.serializer())

internal object ReplyThreadListSerializer : LenientListSerializer<ReplyThread>(ReplyThread.serializer())

/** A post's likes after liking or unliking it. */
@Serializable
data class LikeState(val likes: Int, val liked: Boolean)

/** A post's public repost count after reposting or undoing it; [reposted] is the viewer's own. */
@Serializable
data class RepostState(val reposts: Int, val reposted: Boolean)
