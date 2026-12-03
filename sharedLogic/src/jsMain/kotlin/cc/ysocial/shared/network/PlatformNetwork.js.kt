package cc.ysocial.shared.network

import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.js.JsError
import io.ktor.client.fetchOptions
import io.ktor.client.plugins.api.createClientPlugin
import kotlinx.io.IOException
import org.w3c.fetch.NO_STORE
import org.w3c.fetch.RequestCache

/**
 * `fetch` rejects with a `TypeError` when the request never got an answer (offline, DNS, refused
 * connection, blocked by CORS); Ktor wraps it as `Error("Fail to fetch", cause)`.
 */
internal actual fun Throwable.isNetworkFailure(): Boolean =
    generateSequence(this) { it.cause }.any {
        it is IOException || it is JsError || it.asDynamic().name == "TypeError"
    }

internal actual fun HttpClientConfig<*>.installPlatformDefaults() {
    install(NoStore)
}

/** Like the web client: API answers are always live, never served from the HTTP cache. */
private val NoStore = createClientPlugin("NoStore") {
    onRequest { request, _ ->
        request.fetchOptions { cache = RequestCache.NO_STORE }
    }
}
