package cc.ysocial.shared.dm

import cc.ysocial.shared.contract.User
import dev.whyoleg.cryptography.algorithms.ECDSA
import dev.whyoleg.cryptography.algorithms.RSA
import kotlin.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import cc.ysocial.shared.contract.EveStar
import cc.ysocial.shared.contract.EveStarOrNullSerializer
import cc.ysocial.shared.contract.Paint
import cc.ysocial.shared.contract.PaintOrNullSerializer

/** The public half of a DM device: what others encrypt to and verify against. */
interface DeviceKeys {
    val id: String
    val userId: String
    val encryptionKey: String
    val signingKey: String
}

data class SimpleDeviceKeys(
    override val id: String,
    override val userId: String,
    override val encryptionKey: String,
    override val signingKey: String,
) : DeviceKeys

/** This app's own device, with its private keys. Kept only in local storage (see [DmStore]). */
data class LocalDevice(
    val keys: SimpleDeviceKeys,
    val proof: String,
    internal val decryption: RSA.OAEP.PrivateKey,
    internal val signing: ECDSA.PrivateKey,
) : DeviceKeys by keys

/**
 * A device as the API lists it. `GET /devices` adds [label], [kind], [recovery] and [createdAt]
 * for the account's own devices; conversation contexts leave them out.
 */
@Serializable
data class DirectoryDevice(
    override val id: String,
    override val userId: String,
    override val encryptionKey: String,
    override val signingKey: String,
    val proof: String,
    val root: Boolean,
    val generation: Int = 1,
    val approvedBy: String? = null,
    val approval: String? = null,
    val revokedAt: String? = null,
    val revokedBy: String? = null,
    val revocation: String? = null,
    val label: String? = null,
    val kind: String? = null,
    val recovery: Boolean = false,
    val createdAt: String? = null,
) : DeviceKeys {
    /** Waiting for an existing device to approve it. */
    val pending: Boolean get() = !root && approval == null && revokedAt == null
}

/** A device list that passed [DmCrypto.verifyDirectory]. */
data class VerifiedDirectory(
    val root: DirectoryDevice,
    val verified: Map<String, DirectoryDevice>,
    /** Verified and not removed: the devices messages are encrypted for. */
    val active: List<DirectoryDevice>,
)

@Serializable
internal data class RecoveryFile(
    val format: String = FORMAT,
    val version: Int = 1,
    val userId: String,
    val deviceId: String,
    val encryptionKey: String,
    val signingKey: String,
    val proof: String,
    val encryptionPrivateKey: String,
    val signingPrivateKey: String,
) {
    companion object {
        const val FORMAT = "ysocial-chat-recovery"
    }
}

/** Body of `POST /conversations/:id/messages` (and of edits). */
@Serializable
data class EncryptedMessage(
    val id: String,
    val senderDeviceId: String,
    val version: Int,
    val iv: String,
    val ciphertext: String,
    val signature: String,
    val envelopes: Map<String, String>,
    /** The uploaded file or voice message this message carries. */
    val attachmentId: String? = null,
)

/** An encrypted attachment: upload [data]; [key] and [iv] (base64) go into the message. */
class EncryptedFile(val data: ByteArray, val key: String, val iv: String)

/** A message another device of the account can open, waiting to be shared with a new one. */
@Serializable
data class BackfillMessage(
    val id: String,
    val conversationId: String,
    val senderId: String,
    val senderDeviceId: String,
    val version: Int,
    val envelope: String,
    val sequence: String,
)

@Serializable
data class BackfillPage(val messages: List<BackfillMessage>, val more: Boolean)

@Serializable
data class EnvelopeItem(val messageId: String, val envelope: String)

@Serializable
data class PollVote(val userId: String, val option: Int)

/** A link's preview card; images load from the API with [DmApi.linkPreviewAssetPath]. */
@Serializable
data class LinkPreview(
    val kind: String? = null,
    val href: String,
    val title: String,
    val description: String? = null,
    val siteName: String? = null,
    val imageKey: String? = null,
    val iconKey: String? = null,
)

@Serializable
internal data class LinkPreviewList(val previews: List<LinkPreview> = emptyList())

@Serializable
data class DmPreferences(val enabled: Boolean = true, val readReceipts: Boolean = true)

/** `GET /notification-previews/:id`: the message a notification is about, to decrypt on this device. */
@Serializable
data class NotificationPreview(
    val conversationId: String,
    val group: Boolean = false,
    val author: PreviewAuthor,
    val devices: List<DirectoryDevice>,
    val message: WireMessage,
)

@Serializable
data class PreviewAuthor(val displayName: String, val handle: String)

/** A chat event written by the server; it shares the message sequence but has no ciphertext. */
@Serializable
data class SystemEvent(
    val type: String,
    val actorId: String,
    val targetIds: List<String> = emptyList(),
    val name: String? = null,
    val callId: String? = null,
    /** For [CALL]: how the call went, from the message. */
    val call: CallStatus? = null,
) {
    companion object {
        /** [actorId] started a call. */
        const val CALL = "call"

        /** [actorId] reset their chat identity: their security code changed. Never shown to them. */
        const val IDENTITY_CHANGED = "identity_changed"
    }
}

/** A call in the chat history: [endedAt] is null while it's going on, [joinedIds] is who was ever in it. */
@Serializable
data class CallStatus(val startedAt: String, val endedAt: String? = null, val joinedIds: List<String> = emptyList()) {
    val lastedSeconds: Long?
        get() = endedAt?.let { (Instant.parse(it) - Instant.parse(startedAt)).inWholeSeconds.coerceAtLeast(0) }
}

@Serializable
data class Reaction(val userId: String, val emoji: String)

@Serializable
data class Receipt(val userId: String, val readAt: String)

/** A message as the API returns it: ciphertext plus this device's [envelope]. */
@Serializable
data class WireMessage(
    val id: String,
    val senderId: String,
    val senderDeviceId: String,
    val version: Int,
    val iv: String = "",
    val ciphertext: String = "",
    val signature: String = "",
    val kind: String = "user",
    val system: SystemEvent? = null,
    /** For a [SystemEvent.CALL]: how the call went. */
    val call: CallStatus? = null,
    val envelope: String? = null,
    val sequence: String,
    val createdAt: String,
    val editedAt: String? = null,
    val reactions: List<Reaction> = emptyList(),
    val votes: List<PollVote> = emptyList(),
    val readBy: List<Receipt> = emptyList(),
)

@Serializable
internal data class SingleMessage(val message: WireMessage)

@Serializable
data class MessagePage(val messages: List<WireMessage>, val more: Boolean)

@Serializable
enum class InviteStatus {
    @SerialName("pending") Pending,
    @SerialName("accepted") Accepted,
    @SerialName("declined") Declined,
}

/** A conversation member. Groups have roles and invites; direct chats are always accepted members. */
@Serializable
data class DmMember(
    val id: String,
    val handle: String,
    val displayName: String,
    val avatarUrl: String? = null,
    @Serializable(with = PaintOrNullSerializer::class)
    val paint: Paint? = null,
    @Serializable(with = EveStarOrNullSerializer::class)
    val eveStar: EveStar? = null,
    val role: String = "member",
    val status: String = "accepted",
    val joinedSequence: String = "0",
    /** Whether sends must include this member's devices; groups skip members who can't receive. */
    val receives: Boolean = true,
) {
    fun toUser() = User(id, handle, displayName, avatarUrl, paint, eveStar)
}

/** An entry of `GET /conversations`. */
@Serializable
data class Conversation(
    val id: String,
    val kind: String = "direct",
    val name: String? = null,
    val role: String = "member",
    val peer: User? = null,
    val members: List<DmMember> = emptyList(),
    val lastMessageAt: String? = null,
    val unread: Int = 0,
    val requestSent: Int = 0,
    val invitedBy: String? = null,
    val inviteStatus: InviteStatus = InviteStatus.Accepted,
    /** No notifications and no ringing. */
    val muted: Boolean = false,
) {
    /** A request or group invite that [userId] hasn't answered. */
    fun isRequestFor(userId: String): Boolean = inviteStatus == InviteStatus.Pending && invitedBy != userId

    /** [userId] declined it, which blocks the other person here. */
    fun isBlockedBy(userId: String): Boolean = inviteStatus == InviteStatus.Declined && invitedBy != userId

    /** Has unread messages in a chat that [userId] is in. */
    fun isUnreadFor(userId: String): Boolean = unread > 0 && !isRequestFor(userId) && !isBlockedBy(userId)

    val isGroup: Boolean get() = kind == "group"
    val lastMessageAtMillis: Long? get() = lastMessageAt?.let { Instant.parse(it).toEpochMilliseconds() }
}

@Serializable
internal data class ConversationList(val conversations: List<Conversation>)

/** `GET /conversations/:id`: members and their devices, to verify and encrypt for. */
@Serializable
data class ConversationContextResponse(
    val kind: String = "direct",
    val name: String? = null,
    val members: List<DmMember>,
    val devices: List<DirectoryDevice>,
    val former: List<User> = emptyList(),
    val invitedBy: String? = null,
    val inviteStatus: InviteStatus = InviteStatus.Accepted,
    val requestSent: Int = 0,
    val selfOptedOut: Boolean = false,
    val peerOptedOut: Boolean = false,
)

@Serializable
internal data class DeviceList(val devices: List<DirectoryDevice>)

@Serializable
internal data class OpenedConversation(val id: String, val peerId: String? = null)

@Serializable
data class DmUnread(val unread: Int = 0, val requests: Int = 0)
