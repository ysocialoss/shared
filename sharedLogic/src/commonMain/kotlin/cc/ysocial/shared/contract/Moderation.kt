package cc.ysocial.shared.contract

import kotlinx.serialization.json.Json
import kotlinx.serialization.Serializable

/** Response of `GET /api/moderation/notices`. [unseen] counts what's new since they were last looked at. */
@Serializable
data class ModerationNotices(
    val decisions: List<ModerationDecision> = emptyList(),
    val reportUpdates: List<ReportUpdate> = emptyList(),
    val unseen: Int = 0,
)

/** Something the moderators did to the viewer's account or content. Times are ISO 8601. */
@Serializable
data class ModerationDecision(
    val id: String,
    /** What was done, e.g. `remove_post` or `ban`. New kinds can appear. */
    val action: String,
    /** The beginning of what it was about. */
    val excerpt: String = "",
    /** `terms`, with the section in [groundRef], or `illegal`, with a legal category there. */
    val groundType: String,
    val groundRef: String,
    val facts: String,
    val automatedDetection: Boolean = false,
    val automatedDecision: Boolean = false,
    val fromReport: Boolean = false,
    val reversedAt: String? = null,
    val createdAt: String,
    val appeal: ModerationAppeal? = null,
    val appealDeadline: String,
    val canAppeal: Boolean = false,
) {
    /** The law it's about, if that's the reason and the category is a known one. */
    val legalCategory: LegalCategory? get() = if (groundType == "illegal") named(groundRef) else null

    /** Whether the viewer can ask for it to be looked at again. */
    val appealable: Boolean get() = canAppeal && appeal == null && reversedAt == null

    companion object {
        /** An appeal's length, trimmed. */
        val APPEAL_LENGTH = 10..2000
    }
}

@Serializable
data class ModerationAppeal(
    /** `open`, `upheld` (the decision stands) or `reversed`. */
    val status: String,
    val staffNote: String? = null,
)

/** What became of a report the viewer sent. */
@Serializable
data class ReportUpdate(
    val id: String,
    /** `post`, `user` or `message`. */
    val targetType: String,
    val targetHandle: String,
    val reason: String,
    /** `resolved` or `dismissed`. */
    val status: String,
    val actionTaken: Boolean = false,
) {
    val reportReason: ReportReason? get() = named(reason)
}

/** The value the API calls [name], or null for one that's newer than this app. */
private inline fun <reified T> named(name: String): T? = runCatching { Json.decodeFromString<T>("\"$name\"") }.getOrNull()
