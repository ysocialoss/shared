package cc.ysocial.shared.contract

import cc.ysocial.shared.api.ConnectionProvider
import cc.ysocial.shared.contract.serialization.LenientListSerializer
import cc.ysocial.shared.contract.serialization.OrNullSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** [contributionCount] is how often they contributed to ysocial; null while unknown. */
@Serializable
data class GithubAccount(val login: String = "", val contributionCount: Int? = null)

/** An account elsewhere, linked on a profile. */
@Serializable
data class ProfileConnection(
    val provider: ConnectionProvider,
    val username: String,
    val displayName: String = "",
    val profileUrl: String,
)

/** A badge given to an account. [icon] names a Lucide icon, for [Key.Custom] ones only. */
@Serializable
data class ProfileBadge(
    val id: String,
    val key: Key,
    val label: String,
    val icon: String? = null,
    val tooltip: String = "",
    /** Shown first. */
    val rare: Boolean = false,
) {
    @Serializable
    enum class Key {
        @SerialName("moderator") Moderator,
        @SerialName("developer") Developer,
        @SerialName("og") Og,
        @SerialName("bug-hunter") BugHunter,
        @SerialName("community-contributor") CommunityContributor,
        @SerialName("event-winner") EventWinner,
        @SerialName("custom") Custom,
    }
}

/** A reward behind door [day] of the Advent calendar of [year] that its owner shows on their profile. */
@Serializable
data class AdventCosmetic(val year: Int, val day: Int)

internal object GithubAccountOrNullSerializer : OrNullSerializer<GithubAccount>(GithubAccount.serializer())

internal object ProfileConnectionListSerializer : LenientListSerializer<ProfileConnection>(ProfileConnection.serializer())

internal object ProfileBadgeListSerializer : LenientListSerializer<ProfileBadge>(ProfileBadge.serializer())

internal object AdventCosmeticListSerializer : LenientListSerializer<AdventCosmetic>(AdventCosmetic.serializer())
