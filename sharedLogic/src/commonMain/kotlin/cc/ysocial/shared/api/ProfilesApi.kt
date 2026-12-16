package cc.ysocial.shared.api

import cc.ysocial.shared.contract.ConnectionList
import cc.ysocial.shared.contract.ConnectionsPage
import cc.ysocial.shared.contract.FollowState
import cc.ysocial.shared.contract.ProfileCard
import cc.ysocial.shared.contract.ProfilePage
import cc.ysocial.shared.contract.ProfileTimelinePage
import cc.ysocial.shared.contract.ProfileTimelineTab
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.put
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.Serializable

/** Public profiles. Works signed out; signed in, it includes whether the viewer follows them. */
class ProfilesApi(private val client: HttpClient) {

    /**
     * `GET /api/profiles/:handle`. Throws `ApiError(404, "profile_not_found")` for unknown handles.
     */
    suspend fun profile(handle: String): ProfilePage =
        client.get(path(handle)).decode<ProfilePage>()

    /**
     * `GET /api/profiles/:handle/card`: the profile without its tabs, e.g. for a link to it.
     * Throws `ApiError(404, "profile_not_found")` for unknown handles.
     */
    suspend fun card(handle: String): ProfileCard = client.get(path(handle) + "/card").decode()

    /**
     * `GET /api/profiles/:handle/followers` or `.../following`: one page of up to 50 people, most
     * recently followed first. Pass the previous page's `nextCursor` for the next one.
     */
    suspend fun connections(handle: String, list: ConnectionList, cursor: String? = null): ConnectionsPage =
        client.get(path(handle) + "/" + list.path) { cursor?.let { parameter("cursor", it) } }.decode()

    /**
     * `GET /api/profiles/:handle/timeline`: the next page of [tab], from the [cursor] in
     * [ProfilePage.nextCursors]. Add it with [ProfilePage.plus].
     */
    suspend fun timeline(handle: String, tab: ProfileTimelineTab, cursor: String): ProfileTimelinePage =
        client.get(path(handle) + "/timeline") {
            parameter("tab", tab.path)
            parameter("cursor", cursor)
        }.decode()

    /**
     * `GET /api/connections/twitch/live`: which of [handles] are live on Twitch, with their Twitch
     * login. At most 50 at once; the server checks about once a minute.
     */
    suspend fun twitchLive(handles: List<String>): Map<String, String> =
        client.get("api/connections/twitch/live") { parameter("handles", handles.joinToString(",")) }
            .decode<TwitchLive>().live.mapValues { it.value.login }

    /** `PUT /api/profiles/:handle/follow`. Needs a signed-in, approved account. */
    suspend fun follow(handle: String): FollowState = client.put(path(handle) + "/follow").decode()

    /** `DELETE /api/profiles/:handle/follow`. */
    suspend fun unfollow(handle: String): FollowState = client.delete(path(handle) + "/follow").decode()

    @Serializable
    private data class TwitchLive(val live: Map<String, TwitchLogin> = emptyMap())

    @Serializable
    private data class TwitchLogin(val login: String)

    private fun path(handle: String) = "api/profiles/${handle.encodeURLPathPart()}"
}
