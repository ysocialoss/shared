package cc.ysocial.shared.api

import cc.ysocial.shared.contract.BlockState
import cc.ysocial.shared.contract.BlockedUsers
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.put
import io.ktor.http.encodeURLPathPart

/**
 * Blocking people. Neither side can follow, message or interact with the other, and they don't see
 * each other's posts. The person blocked isn't told.
 */
class BlocksApi(private val client: HttpClient) {

    /** `GET /api/blocks`: who the viewer blocked, last blocked first. */
    suspend fun blocked(): BlockedUsers = client.get("api/blocks").decode()

    /**
     * `PUT /api/blocks/:handle`. Also removes follows between the two. Fails with
     * `ApiError(404, "profile_not_found")` and `ApiError(409, "cannot_block_self")`.
     */
    suspend fun block(handle: String): BlockState = client.put(path(handle)).decode()

    /** `DELETE /api/blocks/:handle`. Follows removed by blocking don't come back. */
    suspend fun unblock(handle: String): BlockState = client.delete(path(handle)).decode()

    private fun path(handle: String) = "api/blocks/${handle.encodeURLPathPart()}"
}
