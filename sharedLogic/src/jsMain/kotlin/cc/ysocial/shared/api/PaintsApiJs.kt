package cc.ysocial.shared.api

import cc.ysocial.shared.contract.CatalogPaint
import cc.ysocial.shared.network.HttpClientFactory
import kotlin.js.Promise
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.promise

@JsExport
class PaintsApiJs(baseUrl: String) {
    private val scope = MainScope()
    private val api = PaintsApi(HttpClientFactory.create(baseUrl))

    fun paints(): Promise<Array<CatalogPaint>> = scope.promise { api.paints().toTypedArray() }

    fun setPaint(paintId: String?): Promise<String?> = scope.promise { api.setPaint(paintId) }
}
