package cc.ysocial.shared.contract

import cc.ysocial.shared.contract.serialization.LenientListSerializer
import kotlin.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What kind of change an entry is. The order here is the order clients list them in. */
@Serializable
enum class ChangelogCategory(val id: String) {
    @SerialName("new") New("new"),
    @SerialName("improved") Improved("improved"),
    @SerialName("fixed") Fixed("fixed"),
    @SerialName("removed") Removed("removed"),
    @SerialName("technical") Technical("technical"),
}

/** One change, from `GET /api/changelog`. [body] may hold several lines; see [points]. */
@Serializable
data class ChangelogEntry(
    val id: String,
    val category: ChangelogCategory,
    val title: String,
    val body: String = "",
    /** Which part of ysocial it's about: `"web"`, `"android"`, `"api"`, …. */
    val app: String? = null,
) {
    /** The body's non-blank lines, each one point of its own, e.g. for a bulleted list. */
    val points: List<String> get() = body.lines().map { it.trim() }.filter { it.isNotEmpty() }
}

/** Entries of one category, as [ChangelogRelease.groups] gives them. */
data class ChangelogGroup(val category: ChangelogCategory, val entries: List<ChangelogEntry>)

/** One shipped release with its entries. Releases without entries are not sent. */
@Serializable
data class ChangelogRelease(
    val id: String,
    val tag: String,
    val createdAt: String,
    @Serializable(with = ChangelogEntryListSerializer::class)
    val entries: List<ChangelogEntry> = emptyList(),
    val app: String? = null,
) {
    init {
        require(runCatching { Instant.parse(createdAt) }.isSuccess) { "ChangelogRelease.createdAt must be ISO 8601, was '$createdAt'" }
    }

    val createdAtMillis: Long get() = Instant.parse(createdAt).toEpochMilliseconds()

    /** [entries] by category, in [ChangelogCategory] order, empty categories left out. */
    val groups: List<ChangelogGroup> get() = entries.groupByCategory()
}

/**
 * Response of `GET /api/changelog`: releases newest first, a page at a time. [upcoming] (only on
 * the first page, and only on staging) is what the next release will ship.
 */
@Serializable
data class ChangelogPage(
    @Serializable(with = ChangelogEntryListSerializer::class)
    val upcoming: List<ChangelogEntry> = emptyList(),
    @Serializable(with = ChangelogReleaseListSerializer::class)
    val releases: List<ChangelogRelease> = emptyList(),
    val nextCursor: String? = null,
) {
    /**
     * This page with [next] (the page from [nextCursor]) added after it, leaving out releases
     * already here. Keeps this page's [upcoming].
     */
    fun plus(next: ChangelogPage): ChangelogPage {
        val known = releases.mapTo(HashSet()) { it.id }
        return copy(releases = releases + next.releases.filter { it.id !in known }, nextCursor = next.nextCursor)
    }

    /**
     * What a "What's new" popup shows to someone who last confirmed it at [seenAtMillis]: the
     * releases after that, newest first. With nothing after it, or nothing confirmed yet, the
     * latest release alone, so there is always something to show while there are releases.
     */
    fun whatsNewSince(seenAtMillis: Long?): List<ChangelogRelease> {
        val newer = if (seenAtMillis == null) emptyList() else releases.filter { it.createdAtMillis > seenAtMillis }
        return newer.ifEmpty { releases.take(1) }
    }

    /** When the newest release here came out, or `null` with none: what to store once it is confirmed. */
    val newestMillis: Long? get() = releases.maxOfOrNull { it.createdAtMillis }
}

internal fun List<ChangelogEntry>.groupByCategory(): List<ChangelogGroup> =
    ChangelogCategory.entries.mapNotNull { category ->
        filter { it.category == category }.takeIf { it.isNotEmpty() }?.let { ChangelogGroup(category, it) }
    }

/** An entry of a category this client doesn't know yet is left out rather than failing the page. */
object ChangelogEntryListSerializer : LenientListSerializer<ChangelogEntry>(ChangelogEntry.serializer())

object ChangelogReleaseListSerializer : LenientListSerializer<ChangelogRelease>(ChangelogRelease.serializer())
