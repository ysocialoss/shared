package cc.ysocial.shared.api

import cc.ysocial.shared.contract.CatalogPaint
import cc.ysocial.shared.contract.PaintCatalogResponse
import cc.ysocial.shared.contract.SelectedPaint
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * API to get paints catalog and sets paints of a user
 */
class PaintsApi(private val client: HttpClient) {

    /** `GET /api/paints`. */
    suspend fun paints(): List<CatalogPaint> =
        client.get("api/paints").decode<PaintCatalogResponse>().paints

    /** `PUT /api/paints/me`. Pass `null` to remove the paint. Returns the selected paint id. */
    suspend fun setPaint(paintId: String?): String? =
        client.put("api/paints/me") {
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("paintId", paintId) })
        }.decode<SelectedPaint>().paintId
}
