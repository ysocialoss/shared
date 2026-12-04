package cc.ysocial.shared.api

import cc.ysocial.shared.contract.CatalogPaint
import kotlin.js.JsName
import kotlin.js.JsStatic
import kotlin.js.Promise
import kotlinx.coroutines.MainScope
import kotlinx.serialization.builtins.ListSerializer
import web.abort.AbortSignal

/**
 * [PaintsApi] for JS/TypeScript, talking to the API at the page's own origin. Results are plain
 * objects in the API's JSON shape. See `AuthApi` for errors and aborts.
 */
@JsExport
@JsName("PaintsApi")
class PaintsApiJs private constructor() {
    companion object {
        private val scope = MainScope()
        private val api = PaintsApi(webClient())

        /** Resolves to `CatalogPaint[]`. Paints that fail to decode are left out. */
        @JsStatic
        fun paints(signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) { toPlain(ListSerializer(CatalogPaint.serializer()), api.paints()) }

        /** Resolves to the selected paint id, `null` when removed. Pass `null` to remove the paint. */
        @JsStatic
        fun setPaint(paintId: String?, signal: AbortSignal? = null): Promise<String?> =
            scope.abortablePromise(signal) { api.setPaint(paintId) }
    }
}
