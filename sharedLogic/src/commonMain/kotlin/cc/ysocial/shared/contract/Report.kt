package cc.ysocial.shared.contract

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Why something is reported, in the order the clients list them. */
@Serializable
enum class ReportReason {
    @SerialName("spam") Spam,
    @SerialName("harassment") Harassment,
    @SerialName("hate") Hate,
    @SerialName("violence") Violence,
    @SerialName("sexual") Sexual,
    @SerialName("self_harm") SelfHarm,
    @SerialName("misinformation") Misinformation,
    @SerialName("impersonation") Impersonation,
    @SerialName("ai_generated") AiGenerated,
    @SerialName("illegal") Illegal,
    @SerialName("other") Other,
}

/** The law a post breaks, for [ReportReason.Illegal]. */
@Serializable
enum class LegalCategory {
    @SerialName("child_sexual_abuse") ChildSexualAbuse,
    @SerialName("terrorism") Terrorism,
    @SerialName("threats") Threats,
    @SerialName("incitement") Incitement,
    @SerialName("insult_defamation") InsultDefamation,
    @SerialName("unconstitutional_symbols") UnconstitutionalSymbols,
    @SerialName("privacy_violation") PrivacyViolation,
    @SerialName("intellectual_property") IntellectualProperty,
    @SerialName("fraud") Fraud,
    @SerialName("youth_protection") YouthProtection,
    @SerialName("other") Other,
}

/**
 * What the viewer fills in to report something. [details] explain it to the moderators.
 * [legalGround] and [goodFaith] (that the report is accurate and complete) only count for
 * [ReportReason.Illegal]. See [isComplete] for what can be sent.
 */
@Serializable
data class ReportInput(
    val reason: ReportReason,
    val details: String = "",
    val legalGround: LegalCategory? = null,
    val goodFaith: Boolean = false,
) {
    /**
     * Whether it can be sent: "something else" needs details, and illegal content needs at least
     * [ILLEGAL_DETAILS_MIN] characters of them and [goodFaith].
     */
    val isComplete: Boolean
        get() {
            val length = details.trim().length
            return length <= DETAILS_MAX && when (reason) {
                ReportReason.Other -> length > 0
                ReportReason.Illegal -> length >= ILLEGAL_DETAILS_MIN && goodFaith
                else -> true
            }
        }

    companion object {
        const val DETAILS_MAX = 1000
        const val ILLEGAL_DETAILS_MIN = 30
    }
}

/** What became of a report. [reference] identifies a new one; it's null when [alreadyReported]. */
@Serializable
data class ReportResult(val status: String, val reference: String? = null) {
    /** The viewer reported this before; nothing new was filed. */
    val alreadyReported: Boolean get() = status == "already_reported"
}
