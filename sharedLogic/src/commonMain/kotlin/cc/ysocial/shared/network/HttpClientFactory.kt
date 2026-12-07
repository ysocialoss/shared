package cc.ysocial.shared.network

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpRequestRetry
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpResponseValidator
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.sse.SSE
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.HttpRequest
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.json.Json

/** When reads are retried. Writes are never retried automatically. */
data class RetryPolicy(
    val maxRetries: Int = 5,
    val baseDelayMs: Long = 1_000,
    val maxDelayMs: Long = 30_000,
    /**
     * Called when a request starts retrying, e.g. to show a "reconnecting" banner. Returns the
     * function to call once that request is done, whether it succeeded or failed.
     */
    val onRetry: (() -> (() -> Unit))? = null,
) {
    /** Exponential backoff: base, 2×base, 4×base, ... capped at [maxDelayMs]. */
    internal fun delayFor(retry: Int): Long =
        (baseDelayMs shl (retry - 1).coerceIn(0, 5)).coerceAtMost(maxDelayMs)
}

/**
 * Builds the [HttpClient] used by all API classes.
 *
 * The platform engine (OkHttp on Android, Darwin on iOS, Fetch on JS) is picked automatically
 * from the dependencies of each source set. Pass [engine] explicitly to override it, e.g. with a
 * `MockEngine` in tests.
 *
 * HTTP and network failures surface as an [ApiError]; read bodies with [decode] so contract
 * violations do too. GET requests that fail with a transient error
 * ([ApiError.isTransient]) are retried according to [retry]. [auth] picks how the session is
 * sent: cookies in the browser, a bearer token in native apps.
 *
 * There is no default timeout. Set one per request with `timeout { requestTimeoutMillis = ... }`;
 * running out surfaces as `ApiError(408, "request_timeout")`.
 */
object HttpClientFactory {

    val json: Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    fun create(
        baseUrl: String,
        engine: HttpClientEngine? = null,
        retry: RetryPolicy = RetryPolicy(),
        auth: SessionAuth = SessionAuth.Browser,
    ): HttpClient {
        val config: HttpClientConfig<*>.() -> Unit = {
            // Status codes are checked by the validator below so they surface as ApiError.
            expectSuccess = false

            install(ContentNegotiation) {
                json(json)
            }

            if (auth is SessionAuth.Token) install(bearerTokenPlugin(auth.store))

            install(HttpTimeout)
            // Realtime: the feed stream (LiveFeed) and the DM socket (DmSocket).
            install(SSE)
            install(WebSockets) { pingIntervalMillis = WEBSOCKET_PING_MS }
            installPlatformDefaults()

            // Before HttpRequestRetry, so it wraps every attempt of a request.
            retry.onRetry?.let { install(retryListenerPlugin(it)) }

            install(HttpRequestRetry) {
                maxRetries = retry.maxRetries
                modifyRequest { request -> request.attributes.getOrNull(RetryState)?.started() }
                retryIf { request, response ->
                    request.method == HttpMethod.Get && response.status.value in ApiError.TRANSIENT_STATUSES
                }
                retryOnExceptionIf { request, cause ->
                    request.method == HttpMethod.Get &&
                        (cause is HttpRequestTimeoutException || cause.isNetworkFailure())
                }
                delayMillis(respectRetryAfterHeader = false) { attempt -> retry.delayFor(attempt) }
            }

            HttpResponseValidator {
                validateResponse { response ->
                    // 101 is the WebSocket handshake (DmSocket) succeeding.
                    if (response.status.isSuccess() || response.status == HttpStatusCode.SwitchingProtocols) {
                        return@validateResponse
                    }
                    val code = runCatching { json.decodeFromString<ApiErrorBody>(response.bodyAsText()).error }
                        .getOrDefault(ApiError.UNEXPECTED_RESPONSE)
                    throw ApiError(response.status.value, code, response.call.request.endpoint())
                }
                handleResponseExceptionWithRequest { cause, request ->
                    throw when (cause) {
                        is ApiError, is CancellationException -> cause
                        // A timeout is an IOException too, so it is checked first.
                        is HttpRequestTimeoutException ->
                            ApiError(408, ApiError.REQUEST_TIMEOUT, request.endpoint(), cause)
                        else ->
                            if (cause.isNetworkFailure()) {
                                ApiError(0, ApiError.NETWORK_UNAVAILABLE, request.endpoint(), cause)
                            } else {
                                cause
                            }
                    }
                }
            }

            defaultRequest {
                url(baseUrl.trimEnd('/') + "/")
            }
        }
        return if (engine != null) HttpClient(engine, config) else HttpClient(config)
    }

    private fun HttpRequest.endpoint() = "${method.value} ${url.encodedPath}"
}

private const val WEBSOCKET_PING_MS = 25_000L
