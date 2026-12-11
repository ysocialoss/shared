package cc.ysocial.shared.contract

import cc.ysocial.shared.contract.serialization.LenientListSerializer
import kotlin.time.Instant
import kotlinx.serialization.Serializable

/**
 * `changelog.json` in a native app's releases repo (for Android, `ysocialoss/android-testing-releases`):
 * the app's own changelog, kept next to its builds rather than in the API.
 *
 * ```json
 * { "unreleased": [ { "category": "new", "title": "…", "body": "One point\nAnother" } ],
 *   "releases": [ { "versionCode": 32, "versionName": "0.1.32", "date": "2026-12-11T12:00:00Z",
 *                   "entries": [ … ] } ] }
 * ```
 *
 * Entries are written under `unreleased`; the release script moves them into a new release for
 * the build it stages.
 */
@Serializable
data class BuildChangelog(
    @Serializable(with = BuildChangelogEntryListSerializer::class)
    val unreleased: List<BuildChangelogEntry> = emptyList(),
    @Serializable(with = BuildReleaseListSerializer::class)
    val releases: List<BuildRelease> = emptyList(),
) {
    /** The releases up to [installedVersionCode] (all without it), newest first, as the changelog UI shows them. */
    fun toPage(installedVersionCode: Int? = null): ChangelogPage =
        ChangelogPage(releases = upTo(installedVersionCode).map { it.toRelease() })

    /**
     * What a "What's new" popup shows after updating to [installedVersionCode] from
     * [acknowledgedVersionCode] (the last build whose popup was confirmed): the releases of the
     * builds in between, newest first. Builds newer than the installed one are left out. With
     * none in between, or nothing acknowledged yet, the newest release up to the installed build.
     */
    fun whatsNew(acknowledgedVersionCode: Int?, installedVersionCode: Int): List<ChangelogRelease> {
        val installed = upTo(installedVersionCode)
        val since = if (acknowledgedVersionCode == null) emptyList() else installed.filter { it.versionCode > acknowledgedVersionCode }
        return since.ifEmpty { installed.take(1) }.map { it.toRelease() }
    }

    private fun upTo(versionCode: Int?): List<BuildRelease> =
        releases.filter { versionCode == null || it.versionCode <= versionCode }.sortedByDescending { it.versionCode }
}

/** One build's changes. [date] is when it was staged, ISO 8601. */
@Serializable
data class BuildRelease(
    val versionCode: Int,
    val versionName: String,
    val date: String,
    @Serializable(with = BuildChangelogEntryListSerializer::class)
    val entries: List<BuildChangelogEntry> = emptyList(),
) {
    init {
        require(runCatching { Instant.parse(date) }.isSuccess) { "BuildRelease.date must be ISO 8601, was '$date'" }
    }

    /** As a [ChangelogRelease], whose `tag` is the version name. */
    fun toRelease(): ChangelogRelease = ChangelogRelease(
        id = "build-$versionCode",
        tag = versionName,
        createdAt = date,
        entries = entries.mapIndexed { index, entry ->
            ChangelogEntry(id = "build-$versionCode-$index", category = entry.category, title = entry.title, body = entry.body)
        },
    )
}

/** An entry as written in `changelog.json`: no id, its position is enough. */
@Serializable
data class BuildChangelogEntry(val category: ChangelogCategory, val title: String, val body: String = "")

/** An entry of a category this client doesn't know is left out rather than failing the file. */
object BuildChangelogEntryListSerializer : LenientListSerializer<BuildChangelogEntry>(BuildChangelogEntry.serializer())

object BuildReleaseListSerializer : LenientListSerializer<BuildRelease>(BuildRelease.serializer())
