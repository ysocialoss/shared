@file:OptIn(ExperimentalJsExport::class)

package cc.ysocial.shared.share

import kotlin.js.ExperimentalJsExport
import kotlin.js.JsExport

/** The links the share menu copies and sends. [origin] is the app's, e.g. `https://ysocial.cc`. */
@JsExport
object ShareLinks {
    fun post(origin: String, id: String): String = origin.trimEnd('/') + "/posts/" + id

    fun profile(origin: String, handle: String): String = origin.trimEnd('/') + "/@" + handle.removePrefix("@")
}
