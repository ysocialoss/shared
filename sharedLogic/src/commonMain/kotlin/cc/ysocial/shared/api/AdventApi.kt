package cc.ysocial.shared.api

import cc.ysocial.shared.contract.AdventReward
import cc.ysocial.shared.contract.AdventYear
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.Serializable

/** The Advent calendar. Needs an approved account. */
class AdventApi(private val client: HttpClient) {

    /** `GET /api/advent/:year` */
    suspend fun year(year: Int): AdventYear = client.get("api/advent/$year").decode<AdventYear>()

    /**
     * `POST /api/advent/:year/:day` opens a door, on its own day only; fails with
     * `ApiError(409, "advent_door_closed")` otherwise. Opening it again is fine.
     */
    suspend fun open(year: Int, day: Int): AdventYear = client.post("api/advent/$year/$day").decode<AdventYear>()

    /** `GET /api/advent/rewards`, of all years. */
    suspend fun rewards(): List<AdventReward> = client.get("api/advent/rewards").decode<Rewards>().rewards

    /** `PUT /api/advent/rewards/:year/:day`: whether others see it. */
    suspend fun show(reward: AdventReward, enabled: Boolean): List<AdventReward> =
        client.put("api/advent/rewards/${reward.year}/${reward.day}") {
            contentType(ContentType.Application.Json)
            setBody(Enabled(enabled))
        }.decode<Rewards>().rewards

    @Serializable
    private data class Rewards(val rewards: List<AdventReward> = emptyList())

    @Serializable
    private data class Enabled(val enabled: Boolean)
}
