package cc.ysocial.shared.contract

import kotlinx.serialization.Serializable

/** What's being celebrated today, by the server's clock. */
@Serializable
data class Celebrations(
    /** The server's time, ISO 8601. Doors open and seasons change by it, not by the phone's clock. */
    val now: String? = null,
    val anniversary: Boolean = false,
    /** December, until Christmas Eve: hats on pictures. */
    val christmasSeason: Boolean = false,
    val christmasEve: Boolean = false,
    /** While the Advent calendar can be opened. */
    val adventSeason: Boolean = false,
    /** While the calendar's gift lies in the feed. */
    val giftSeason: Boolean = false,
    /** Christmas Eve stars are shown from this year on. */
    val eveStarSince: Int = Int.MAX_VALUE,
    /** The awareness day or month the logo is changed for, see the app's brandings. */
    val branding: String? = null,
    /** The side the viewer's party hat sits on, on the anniversary: `left` or `right`. */
    val hatSide: String? = null,
)
