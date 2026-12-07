package cc.ysocial.shared.api

import cc.ysocial.shared.contract.ProfilePage
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.http.encodeURLPathPart

/** Public profiles. Works signed out; signed in, it includes whether the viewer follows them. */
class ProfilesApi(private val client: HttpClient) {

    /**
     * `GET /api/profiles/:handle`. Throws `ApiError(404, "profile_not_found")` for unknown handles.
     */
    suspend fun profile(handle: String): ProfilePage =
        client.get("api/profiles/${handle.encodeURLPathPart()}").decode<ProfilePage>()
}
