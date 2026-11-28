@file:OptIn(ExperimentalJsExport::class)

package cc.ysocial.shared.contract

import kotlin.js.ExperimentalJsExport
import kotlin.js.JsExport
import kotlinx.serialization.Serializable

/**
 * Response contract of `GET /ping`.
 *
 * Expected JSON: `{ "message": "pong" }`
 */
@JsExport
@Serializable
data class PingResponse(
    val message: String,
)
