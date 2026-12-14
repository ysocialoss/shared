package cc.ysocial.shared.contract

import cc.ysocial.shared.contract.serialization.LenientListSerializer
import kotlinx.serialization.Serializable

/** Someone the viewer blocked. */
@Serializable
data class BlockedUser(
    val id: String,
    val handle: String,
    val displayName: String,
    val avatarUrl: String? = null,
    @Serializable(with = PaintOrNullSerializer::class)
    val paint: Paint? = null,
    @Serializable(with = EveStarOrNullSerializer::class)
    val eveStar: EveStar? = null,
    /** ISO 8601. */
    val blockedAt: String,
)

/** Response of `GET /api/blocks`: last blocked first, at most 500. */
@Serializable
data class BlockedUsers(
    @Serializable(with = BlockedUserListSerializer::class)
    val users: List<BlockedUser> = emptyList(),
)

/** Response of `PUT` / `DELETE /api/blocks/:handle`. */
@Serializable
data class BlockState(val blocking: Boolean)

internal object BlockedUserListSerializer : LenientListSerializer<BlockedUser>(BlockedUser.serializer())
