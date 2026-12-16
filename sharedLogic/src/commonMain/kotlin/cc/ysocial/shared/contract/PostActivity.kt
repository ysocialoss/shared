package cc.ysocial.shared.contract

import cc.ysocial.shared.contract.serialization.LenientListSerializer
import kotlinx.serialization.Serializable

/** What people did with a post, each listed on its own. */
enum class PostActivityType(val path: String) {
    Likes("likes"),
    Reposts("reposts"),
    Quotes("quotes"),
}

/** Someone in a post's activity. */
@Serializable
data class PostActivityUser(
    val id: String,
    val handle: String,
    val displayName: String,
    val avatarUrl: String? = null,
    @Serializable(with = PaintOrNullSerializer::class)
    val paint: Paint? = null,
    @Serializable(with = EveStarOrNullSerializer::class)
    val eveStar: EveStar? = null,
    /** In the quotes: their post that quotes this one. */
    val quoteId: String? = null,
    /** Among a poll's voters: the option they voted for. */
    val optionLabel: String? = null,
)

/**
 * Response of `GET /api/posts/:id/activity` and `.../poll/voters`: up to 50 people, most recent
 * first. Pass [nextCursor] to get the next page; null when there is none.
 */
@Serializable
data class PostActivityPage(
    @Serializable(with = PostActivityUserListSerializer::class)
    val users: List<PostActivityUser> = emptyList(),
    val nextCursor: String? = null,
)

internal object PostActivityUserListSerializer : LenientListSerializer<PostActivityUser>(PostActivityUser.serializer())
