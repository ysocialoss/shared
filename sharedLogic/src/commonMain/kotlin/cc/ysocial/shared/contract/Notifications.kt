package cc.ysocial.shared.contract

import cc.ysocial.shared.contract.serialization.LenientListSerializer
import kotlin.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What someone did to cause a notification. */
@Serializable
enum class NotificationKind {
    @SerialName("like") Like,
    @SerialName("repost") Repost,

    /** A repost only their friends see. */
    @SerialName("friends_repost") FriendsRepost,
    @SerialName("quote") Quote,
    @SerialName("reply") Reply,
    @SerialName("mention") Mention,
    @SerialName("follow") Follow,

    /** They followed back. */
    @SerialName("friend") Friend,
    @SerialName("voice_chat_invite") VoiceChatInvite,
}

/** Someone did something with the viewer or one of their posts. */
@Serializable
data class SocialNotification(
    val id: String,
    val kind: NotificationKind,
    val actor: User,
    /**
     * The post it's about: the viewer's own for likes and reposts, the other person's for replies,
     * quotes, mentions and voice chats. Null for follows.
     */
    val postId: String? = null,
    /** The start of the post's text. Null without a post, or when the viewer hides previews. */
    val preview: String? = null,
    /** For likes and reposts: the viewer's post is a reply. */
    val onReply: Boolean = false,
    val imageIds: List<String> = emptyList(),
    val createdAt: String,
    val readAt: String? = null,
) {
    init {
        require(runCatching { Instant.parse(createdAt) }.isSuccess) { "SocialNotification.createdAt must be ISO 8601, was '$createdAt'" }
    }

    val createdAtMillis: Long get() = Instant.parse(createdAt).toEpochMilliseconds()
}

/**
 * Response of `GET /api/notifications`: up to 20, newest first. Pass [nextCursor] to get the next
 * page; null when there is none. Kinds this version doesn't know are left out.
 */
@Serializable
data class NotificationsPage(
    @Serializable(with = SocialNotificationListSerializer::class)
    val notifications: List<SocialNotification> = emptyList(),
    /** All unread ones, not only this page's. */
    val unreadCount: Int = 0,
    /** The viewer hides what posts and messages say in notifications. */
    val hideContent: Boolean = false,
    val nextCursor: String? = null,
)

internal object SocialNotificationListSerializer : LenientListSerializer<SocialNotification>(SocialNotification.serializer())
