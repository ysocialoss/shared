package cc.ysocial.shared.api

import cc.ysocial.shared.contract.ChangelogEntry
import cc.ysocial.shared.contract.ChangelogPage
import cc.ysocial.shared.contract.ChangelogRelease
import kotlin.js.JsName
import kotlin.js.JsStatic
import kotlin.js.Promise
import kotlinx.coroutines.MainScope
import web.abort.AbortSignal

/**
 * [ChangelogApi] for JS/TypeScript. Results are plain objects in the API's JSON shape. See
 * `AuthApi` for errors and aborts.
 */
@JsExport
@JsName("ChangelogApi")
class ChangelogApiJs private constructor() {
    companion object {
        private val scope = MainScope()
        private val api = ChangelogApi(webClient())

        /**
         * Resolves to `{ upcoming, releases, nextCursor }`: up to 10 releases, newest first, each
         * `{ id, tag, createdAt, entries, app }`. Pass `nextCursor` as [before] for older ones and
         * add them with `Changelog.plus`. Works signed out.
         */
        @JsStatic
        fun page(before: String? = null, signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) { toPlain(ChangelogPage.serializer(), api.page(before)) }

        /** Resolves to whether a release came out since `markSeen`; `false` signed out. */
        @JsStatic
        fun unseen(signal: AbortSignal? = null): Promise<Boolean> = scope.abortablePromise(signal) { api.unseen() }

        /** The viewer has seen everything released so far. Needs a session. */
        @JsStatic
        fun markSeen(): Promise<Unit> = scope.abortablePromise(null) { api.markSeen() }
    }
}

/**
 * The changelog logic every client shares: grouping, paging and what a "What's new" popup shows.
 * Arguments and results are plain objects; times are epoch milliseconds.
 */
@JsExport
@JsName("Changelog")
class ChangelogJs private constructor() {
    companion object {
        /** The categories in the order to list them: `["new", "improved", "fixed", "removed", "technical"]`. */
        @JsStatic
        fun categories(): Array<String> = cc.ysocial.shared.contract.ChangelogCategory.entries.map { it.id }.toTypedArray()

        /** [page] with [next] (from `ChangelogApi.page(page.nextCursor)`) added, without duplicates. */
        @JsStatic
        fun plus(page: dynamic, next: dynamic): dynamic =
            toPlain(ChangelogPage.serializer(), changelogPage(page).plus(changelogPage(next)))

        /**
         * The releases of [page] a "What's new" popup shows to someone who last confirmed it at
         * [seenAt]: those released after it, or the latest alone when there are none or [seenAt]
         * is `null`.
         */
        @JsStatic
        fun whatsNewSince(page: dynamic, seenAt: Double? = null): Array<dynamic> =
            changelogPage(page).whatsNewSince(seenAt?.toLong())
                .map { toPlain(ChangelogRelease.serializer(), it) }.toTypedArray()

        /** When the newest release of [page] came out, or `null`: what to store once the popup is confirmed. */
        @JsStatic
        fun newestAt(page: dynamic): Double? = changelogPage(page).newestMillis?.toDouble()

        /**
         * [release]'s entries by category, in `categories()` order, empty ones left out:
         * `[{ category, entries }]`.
         */
        @JsStatic
        fun groups(release: dynamic): Array<dynamic> =
            fromPlain(ChangelogRelease.serializer(), release).groups.map { group ->
                plainObject(
                    "category" to group.category.id,
                    "entries" to group.entries.map { toPlain(ChangelogEntry.serializer(), it) }.toTypedArray(),
                )
            }.toTypedArray()

        /** [entry]'s body split into its non-blank lines, e.g. for a bulleted list. */
        @JsStatic
        fun points(entry: dynamic): Array<String> = fromPlain(ChangelogEntry.serializer(), entry).points.toTypedArray()
    }
}

private fun changelogPage(value: dynamic): ChangelogPage = fromPlain(ChangelogPage.serializer(), value)
