package cc.ysocial.shared.api

import cc.ysocial.shared.contract.PingResponse
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get

/**
 * Health check endpoint of the backend.
 *
 * iOS: suspend functions are exposed to Swift as `async` / completion-handler methods.
 * JS: use [cc.ysocial.shared.api.PingApiJs], which wraps this class in Promises.
 */
class PingApi(private val client: HttpClient) {

    /** Sends `GET /ping`. Throws a `ResponseException` on non-2xx status codes. */
    suspend fun ping(): PingResponse = client.get("ping").body()
}
