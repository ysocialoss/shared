@file:OptIn(ExperimentalJsExport::class)

package cc.ysocial.shared.network

import kotlin.js.ExperimentalJsExport
import kotlin.js.JsExport
import kotlinx.serialization.Serializable

/**
 * A failed API call.
 *
 * - [status] is the HTTP status, or `0` if the server was never reached.
 * - [code] is the API's error text from `{ "error": "..." }`, e.g. `paint_not_owned`, or
 *   `unexpected_response` when the body wasn't our error shape.
 * - [endpoint] is `"METHOD /path"` of the request, for tracing.
 */
@JsExport
class ApiError(
    val status: Int,
    val code: String,
    val endpoint: String? = null,
    cause: Throwable? = null,
) : Exception(code, cause) {
    /** Whether retrying the same request later can succeed (transport and capacity failures). */
    val isTransient: Boolean get() = status in TRANSIENT_STATUSES

    /**
     * Code shown to people next to the error message, e.g. `YS-1001`, so a report can be traced
     * to the exact cause. Known codes have a fixed number ([TRACE_CODES]); others get a stable
     * `YS-9xxx` derived from status and code. `YS-0001` means the server was never reached.
     */
    val traceCode: String
        get() {
            if (status == 0) return "YS-0001"
            TRACE_CODES[code]?.let { return "YS-$it" }
            val hash = "$status:$code".fold(0) { hash, char -> (hash * 31 + char.code) % 1000 }
            return "YS-${9000 + hash}"
        }

    internal companion object {
        const val NETWORK_UNAVAILABLE = "network_unavailable"
        const val UNEXPECTED_RESPONSE = "unexpected_response"
        const val REQUEST_TIMEOUT = "request_timeout"

        val TRANSIENT_STATUSES = setOf(0, 408, 425, 500, 502, 503, 504)
    }
}

/** Error body the API sends with non-2xx responses. */
@Serializable
internal data class ApiErrorBody(val error: String)
