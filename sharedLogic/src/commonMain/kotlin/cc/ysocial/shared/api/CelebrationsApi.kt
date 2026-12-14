package cc.ysocial.shared.api

import cc.ysocial.shared.contract.Celebrations
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.request.get

/** Seasons and special days. Works signed out. */
class CelebrationsApi(private val client: HttpClient) {

    /** `GET /api/celebrations` */
    suspend fun today(): Celebrations = client.get("api/celebrations").decode<Celebrations>()
}
