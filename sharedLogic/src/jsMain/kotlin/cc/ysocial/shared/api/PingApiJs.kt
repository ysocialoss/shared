package cc.ysocial.shared.api

import cc.ysocial.shared.contract.PingResponse
import cc.ysocial.shared.network.HttpClientFactory
import kotlin.js.Promise
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.promise

/**
 * JS/TypeScript facade for [PingApi], since suspend functions cannot be exported to JS.
 *
 * ```ts
 * const api = new PingApiJs("https://api.example.com");
 * const res = await api.ping(); // res.message === "pong"
 * ```
 */
@JsExport
class PingApiJs(baseUrl: String) {
    private val scope = MainScope()
    private val api = PingApi(HttpClientFactory.create(baseUrl))

    fun ping(): Promise<PingResponse> = scope.promise { api.ping() }
}
