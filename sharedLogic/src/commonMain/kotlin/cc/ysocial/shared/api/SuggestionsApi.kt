package cc.ysocial.shared.api

import cc.ysocial.shared.contract.User
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import kotlinx.serialization.Serializable
import cc.ysocial.shared.contract.EveStar
import cc.ysocial.shared.contract.EveStarOrNullSerializer
import cc.ysocial.shared.contract.Paint
import cc.ysocial.shared.contract.PaintOrNullSerializer

/** A topic and how many posts use it. [name] is lowercase, without `#`. */
@Serializable
data class TopicCount(val name: String, val count: Int)

/** Autocomplete for the composer: `#topics` and `@mentions`. */
class SuggestionsApi(private val client: HttpClient) {

    /** `GET /api/topics?prefix=`: existing topics starting with [prefix] (lowercase, without `#`). */
    suspend fun topics(prefix: String): List<TopicCount> =
        client.get("api/topics") { parameter("prefix", prefix) }.decode<Topics>().topics

    /** `GET /api/profiles/suggestions?q=`: up to three accounts whose handle contains [query], best matches first. */
    suspend fun mentions(query: String): List<User> =
        client.get("api/profiles/suggestions") { parameter("q", query) }.decode<Users>().users

    /** `GET /api/search?type=users&q=`: up to 20 accounts whose name or handle matches [query], best matches first. */
    suspend fun people(query: String): List<FoundUser> =
        client.get("api/search") {
            parameter("type", "users")
            parameter("q", query)
        }.decode<Found>().users

    @Serializable
    private data class Found(val users: List<FoundUser> = emptyList())

    @Serializable
    private data class Topics(val topics: List<TopicCount> = emptyList())

    @Serializable
    private data class Users(val users: List<User> = emptyList())
}

/** Someone found by [SuggestionsApi.people]. */
@Serializable
data class FoundUser(
    val id: String,
    val handle: String,
    val displayName: String,
    val avatarUrl: String? = null,
    @Serializable(with = PaintOrNullSerializer::class)
    val paint: Paint? = null,
    @Serializable(with = EveStarOrNullSerializer::class)
    val eveStar: EveStar? = null,
    val bio: String? = null,
) {
    fun toUser(): User = User(id, handle, displayName, avatarUrl, paint, eveStar)
}
