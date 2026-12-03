package cc.ysocial.shared.network

import io.ktor.client.HttpClientConfig

/**
 * Whether [this] means the server was never reached (offline, DNS, refused connection).
 * Engines report that differently: OkHttp and Darwin throw an `IOException`, the browser's
 * `fetch` rejects with a `TypeError` that Ktor wraps in a plain `Error`.
 */
internal expect fun Throwable.isNetworkFailure(): Boolean

/** Engine settings only one platform needs, such as `fetch` options in the browser. */
internal expect fun HttpClientConfig<*>.installPlatformDefaults()
