package cc.ysocial.shared.contract

import cc.ysocial.shared.contract.serialization.LenientListSerializer
import kotlinx.serialization.Serializable

/** Which of a profile's connections to list. */
enum class ConnectionList(val path: String) {
    Followers("followers"),
    Following("following"),
}

/** Someone in a followers or following list. */
@Serializable
data class ConnectionUser(
    val id: String,
    val handle: String,
    val displayName: String,
    val avatarUrl: String? = null,
    @Serializable(with = PaintOrNullSerializer::class)
    val paint: Paint? = null,
    @Serializable(with = EveStarOrNullSerializer::class)
    val eveStar: EveStar? = null,
    val bio: String? = null,
    /** This is the viewer themself. */
    val isSelf: Boolean = false,
    /** The viewer follows them. */
    val isFollowing: Boolean = false,
)

/**
 * Response of `GET /api/profiles/:handle/followers` and `.../following`: up to 50 people, most
 * recently followed first. Pass [nextCursor] to get the next page; null when there is none.
 */
@Serializable
data class ConnectionsPage(
    @Serializable(with = ConnectionUserListSerializer::class)
    val users: List<ConnectionUser> = emptyList(),
    val nextCursor: String? = null,
)

/** Response of `PUT` / `DELETE /api/profiles/:handle/follow`. */
@Serializable
data class FollowState(
    val isFollowing: Boolean,
    val isFollowedBy: Boolean = false,
    val followerCount: Int,
)

internal object ConnectionUserListSerializer : LenientListSerializer<ConnectionUser>(ConnectionUser.serializer())
