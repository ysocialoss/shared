package cc.ysocial.shared.contract

import kotlinx.serialization.Serializable

/** The doors of [year]'s calendar the viewer has opened. */
@Serializable
data class AdventYear(val year: Int, val opened: List<Int> = emptyList())

/** What the viewer got behind a big door, and whether others see it. */
@Serializable
data class AdventReward(
    val year: Int,
    val day: Int,
    val enabled: Boolean = true,
    /** How many doors were open by Christmas Eve, for that day's star. */
    val doorsOpened: Int? = null,
)

/** The doors of the Advent calendar with something behind them that stays. */
object AdventDay {
    const val SNOW = 1
    const val BADGE = 7
    const val FRAME = 14
    const val EVE = 24
}
