package cc.ysocial.shared.api

import cc.ysocial.shared.contract.CatalogPaint
import kotlin.js.Promise
import kotlinx.coroutines.MainScope
import kotlinx.serialization.builtins.ListSerializer
import web.abort.AbortSignal

/**
 * JS/TypeScript facade for [PaintsApi]. Results are plain objects in the API's JSON shape, like
 * the web's `api.paints` and `api.setPaint`. See [AuthApiJs] for errors, aborts and `retryReads`.
 */
@JsExport
class PaintsApiJs(baseUrl: String, retryReads: Boolean = true) {
    private val scope = MainScope()
    private val api = PaintsApi(webClient(baseUrl, retryReads))

    /** Resolves to `{ paints: CatalogPaint[] }`. Paints that fail to decode are left out. */
    fun paints(signal: AbortSignal? = null): Promise<dynamic> =
        scope.abortablePromise(signal) {
            val paints = toPlain(ListSerializer(CatalogPaint.serializer()), api.paints())
            js("({ paints: paints })")
        }

    /** Resolves to `{ paintId: string | null }`. Pass `null` to remove the paint. */
    fun setPaint(paintId: String?, signal: AbortSignal? = null): Promise<dynamic> =
        scope.abortablePromise(signal) {
            val selected = api.setPaint(paintId)
            js("({ paintId: selected })")
        }
}
