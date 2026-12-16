@file:OptIn(ExperimentalTime::class)

package cc.ysocial.shared.contract

import cc.ysocial.shared.contract.serialization.LenientListSerializer
import cc.ysocial.shared.contract.serialization.OrNullSerializer
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import kotlinx.serialization.SerialName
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
    /** Where each tab's next page starts; null once a tab has no more. */
    val nextCursors: ProfileCursors = ProfileCursors(),
) {
    /**
     * This page with the profile and follow state of [fresh], keeping the tabs as loaded, with any
     * further pages: for when only the counts changed, e.g. after following someone.
     */
    fun withHeaderOf(fresh: ProfilePage): ProfilePage = copy(
        profile = fresh.profile,
        pinnedPost = fresh.pinnedPost,
        isFollowing = fresh.isFollowing,
        isFollowedBy = fresh.isFollowedBy,
    )

    /** Where [tab]'s next page starts, or null at its end. */
    fun nextCursor(tab: ProfileTimelineTab): String? = when (tab) {
        ProfileTimelineTab.Posts -> nextCursors.posts
        ProfileTimelineTab.Replies -> nextCursors.replies
        ProfileTimelineTab.Reposts -> nextCursors.reposts
    }

    /**
     * This page with [page] of [tab] added after what's loaded, leaving out posts already there,
     * and [tab]'s cursor moved on.
     */
    fun plus(tab: ProfileTimelineTab, page: ProfileTimelinePage): ProfilePage = when (tab) {
        ProfileTimelineTab.Posts -> copy(
            posts = appendUnique(posts, page.posts) { it.id },
            nextCursors = nextCursors.copy(posts = page.nextCursor),
        )
        ProfileTimelineTab.Replies -> copy(
            replies = appendUnique(replies, page.replies) { it.post.id },
            nextCursors = nextCursors.copy(replies = page.nextCursor),
        )
        ProfileTimelineTab.Reposts -> copy(
            reposts = appendUnique(reposts, page.reposts) { it.id },
            repostedBy = repostedBy + page.repostedBy,
            nextCursors = nextCursors.copy(reposts = page.nextCursor),
        )
    }

    private fun <T> appendUnique(current: List<T>, incoming: List<T>, key: (T) -> String): List<T> {
        val seen = current.mapTo(HashSet(), key)
        return current + incoming.filter { seen.add(key(it)) }
    }
}

/** Where each profile tab's next page starts, for `GET /api/profiles/:handle/timeline`. */
@Serializable
data class ProfileCursors(val posts: String? = null, val replies: String? = null, val reposts: String? = null)

/** A profile tab that pages. */
enum class ProfileTimelineTab(val path: String) { Posts("posts"), Replies("replies"), Reposts("reposts") }

/** Response of `GET /api/profiles/:handle/timeline`: one more page of one tab. */
@Serializable
data class ProfileTimelinePage(
    @Serializable(with = PostListSerializer::class)
    val posts: List<Post> = emptyList(),
    @Serializable(with = ReplyThreadListSerializer::class)
    val replies: List<ReplyThread> = emptyList(),
    @Serializable(with = PostListSerializer::class)
    val reposts: List<Post> = emptyList(),
    val repostedBy: Map<String, RepostContext> = emptyMap(),
    val nextCursor: String? = null,
)

/** Response of `GET /api/profiles/:handle/card`: a profile without its tabs, e.g. for a link to it. */
@Serializable
data class ProfileCard(
    val profile: Profile,
    val isFollowing: Boolean = false,
    val isFollowedBy: Boolean = false,
    val isSelf: Boolean = false,
    val signedIn: Boolean = false,
)

/** A public profile. Times are ISO 8601. */
@Serializable
data class Profile(
    val id: String,
    val handle: String,
    val displayName: String,
    val avatarUrl: String? = null,
    @Serializable(with = PaintOrNullSerializer::class)
    val paint: Paint? = null,
    @Serializable(with = EveStarOrNullSerializer::class)
    val eveStar: EveStar? = null,
    val bannerUrl: String? = null,
    /** The part of the banner image to show; null shows the whole image, centre-cropped to 3:1. */
    @Serializable(with = BannerCropOrNullSerializer::class)
    val bannerCrop: BannerCrop? = null,
    val bio: String = "",
    val pronouns: String = "",
    val followerCount: Int = 0,
    val followingCount: Int = 0,
    val postCount: Int = 0,
    val createdAt: String,
    /** Set when the account is banned; the tabs are empty then. */
    val bannedAt: String? = null,
    val banReason: String? = null,
    /** Who banned them, if that's shown; [bannedByProfileHandle] when they have a profile to open. */
    val bannedBy: String? = null,
    val bannedByProfileHandle: String? = null,
    @Serializable(with = GithubAccountOrNullSerializer::class)
    val github: GithubAccount? = null,
    /** Accounts elsewhere, in the order they were linked. */
    @Serializable(with = ProfileConnectionListSerializer::class)
    val connections: List<ProfileConnection> = emptyList(),
    /** Websites they proved to own, e.g. `example.org`. */
    val domains: List<String> = emptyList(),
    @Serializable(with = ProfileBadgeListSerializer::class)
    val badges: List<ProfileBadge> = emptyList(),
    /** Advent rewards they show, see [AdventCosmetic]. */
    @Serializable(with = AdventCosmeticListSerializer::class)
    val cosmetics: List<AdventCosmetic> = emptyList(),
) {
    init {
        requireIsoTime(createdAt, "Profile.createdAt")
    }

    /** When the account was created, in milliseconds since the epoch. */
    val createdAtMillis: Long get() = Instant.parse(createdAt).toEpochMilliseconds()
}

/**
 * A post as shown in feeds and on profiles. [content] may be empty when the post has an
 * attachment ([images], [gif], [voice], [song], [poll], [quote] or [voiceChat]).
 */
@Serializable
data class Post(
    val id: String,
    val author: User,
    val content: String = "",
    val createdAt: String,
    /** Set when the text was edited after posting. ISO 8601. */
    val editedAt: String? = null,
    /** Until when the author can still edit the text, 15 minutes after posting. ISO 8601. */
    val editExpiresAt: String? = null,
    /** The post this one replies to, if any. */
    val parentId: String? = null,
    /** Who [parentId] is by; null for top-level posts and when the parent is hidden. */
    @Serializable(with = ReplyToOrNullSerializer::class)
    val replyTo: ReplyTo? = null,
    val likes: Int = 0,
    val replies: Int = 0,
    val reposts: Int = 0,
    /** How many visible posts quote this one. */
    val quotes: Int = 0,
    /** Whether the viewer has liked / reposted it. */
    val liked: Boolean = false,
    val reposted: Boolean = false,
    /** Whether the viewer has saved it. Only they can see that. */
    val saved: Boolean = false,
    /** Whether the author has pinned it to their profile. */
    val pinned: Boolean = false,
    val imageIds: List<String> = emptyList(),
    @SerialName("images")
    @Serializable(with = PostImageListSerializer::class)
    val imageDetails: List<PostImage> = emptyList(),
    @Serializable(with = PostGifOrNullSerializer::class)
    val gif: PostGif? = null,
    @Serializable(with = PostVoiceOrNullSerializer::class)
    val voice: PostVoice? = null,
    @Serializable(with = PostSongOrNullSerializer::class)
    val song: PostSong? = null,
    @Serializable(with = PostPollOrNullSerializer::class)
    val poll: PostPoll? = null,
    /** Set on quote posts, even when the quoted post is gone. */
    @Serializable(with = PostQuoteOrNullSerializer::class)
    val quote: PostQuote? = null,
    /** Set when the post is a voice chat; its [content] is the chat's title. */
    @Serializable(with = PostVoiceChatOrNullSerializer::class)
    val voiceChat: PostVoiceChat? = null,
    @Serializable(with = PostMentionListSerializer::class)
    val mentions: List<PostMention> = emptyList(),
    /** The `#topics` the server counted for this post, lowercase. Others in the text stay plain. */
    val topics: List<String> = emptyList(),
    /** "N friends liked this post" */
    val friendLikes: Int = 0,
    /** First few freinds that liked a post */
    @Serializable(with = UserListSerializer::class)
    val friendLikers: List<User> = emptyList(),
    /** In topic and search lists: the posts above this reply, root first. */
    @Serializable(with = PostListSerializer::class)
    val ancestors: List<Post> = emptyList(),
    /** In feeds: the author's own first reply to this post. */
    @Serializable(with = PostOrNullSerializer::class)
    val selfReply: Post? = null,
) {
    init {
        requireIsoTime(createdAt, "Post.createdAt")
    }

    /** When the post was written, in milliseconds since the epoch. */
    val createdAtMillis: Long get() = Instant.parse(createdAt).toEpochMilliseconds()

    /** When the text was last edited, in milliseconds since the epoch, or null if never. */
    val editedAtMillis: Long? get() = editedAt?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() }

    /** Until when the author can still edit the text, in milliseconds since the epoch, or null if unknown. */
    val editExpiresAtMillis: Long? get() = editExpiresAt?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() }

    /** The attached images, in order, with their size and placeholder where known. */
    val images: List<PostImage> get() = attachedImages(imageIds, imageDetails)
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

internal object BannerCropOrNullSerializer : OrNullSerializer<BannerCrop>(BannerCrop.serializer())

internal object PostListSerializer : LenientListSerializer<Post>(Post.serializer())

internal object PostOrNullSerializer : OrNullSerializer<Post>(Post.serializer())

internal object UserListSerializer : LenientListSerializer<User>(User.serializer())

internal object ReplyThreadListSerializer : LenientListSerializer<ReplyThread>(ReplyThread.serializer())

/** One version of a post's text, newest first in [PostEdits]. */
@Serializable
data class PostVersion(val content: String, val at: String) {
    init {
        requireIsoTime(at, "PostVersion.at")
    }

    val atMillis: Long get() = Instant.parse(at).toEpochMilliseconds()
}

/** Response of `GET /api/posts/:id/edits`: the current text first, then each earlier one. */
@Serializable
data class PostEdits(
    @Serializable(with = PostVersionListSerializer::class)
    val versions: List<PostVersion> = emptyList(),
)

internal object PostVersionListSerializer : LenientListSerializer<PostVersion>(PostVersion.serializer())

/** A post's likes after liking or unliking it. */
@Serializable
data class LikeState(val likes: Int, val liked: Boolean)

/** A post's public repost count after reposting or undoing it; [reposted] is the viewer's own. */
@Serializable
data class RepostState(val reposts: Int, val reposted: Boolean)

/** Whether the viewer has saved a post, after saving or unsaving it. */
@Serializable
data class SaveState(val saved: Boolean)

/**
 * Whether a post is pinned, after pinning or unpinning it. A profile has one pinned post: pinning
 * another takes its place, and [previousPinnedId] is the one that was pinned before.
 */
@Serializable
data class PinState(val pinned: Boolean, val previousPinnedId: String? = null)
