package cc.ysocial.shared.api

import cc.ysocial.shared.contract.ConnectionList
import cc.ysocial.shared.contract.ConnectionsPage
import cc.ysocial.shared.contract.FollowState
import cc.ysocial.shared.contract.ProfileCard
import cc.ysocial.shared.contract.ProfilePage
import cc.ysocial.shared.contract.ProfileTimelinePage
import cc.ysocial.shared.contract.ProfileTimelineTab
import kotlin.js.JsName
import kotlin.js.JsStatic
import kotlin.js.Promise
import kotlinx.coroutines.MainScope
import web.abort.AbortSignal

/**
 * [ProfilesApi] for JS/TypeScript. Results are plain objects in the API's JSON shape. See
 * `AuthApi` for errors and aborts.
 */
@JsExport
@JsName("ProfilesApi")
class ProfilesApiJs private constructor() {
    companion object {
        private val scope = MainScope()
        private val api = ProfilesApi(webClient())

        /**
         * Resolves to `ProfilePage`: the profile, follow and block state, and the first page of
         * each tab with `nextCursors`. Works signed out.
         */
        @JsStatic
        fun profile(handle: String, signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) { toPlain(ProfilePage.serializer(), api.profile(handle)) }

        /**
         * Resolves to `{ profile, isFollowing, isFollowedBy, isSelf, signedIn }`: the profile
         * without its tabs, e.g. for a link to it.
         */
        @JsStatic
        fun card(handle: String, signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) { toPlain(ProfileCard.serializer(), api.card(handle)) }

        /**
         * One page of up to 50 people; [list] is `"followers"` or `"following"`. Resolves to
         * `{ users, nextCursor }`.
         */
        @JsStatic
        fun connections(handle: String, list: String, cursor: String? = null, signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) {
                toPlain(ConnectionsPage.serializer(), api.connections(handle, connectionList(list), cursor))
            }

        /**
         * The next page of [tab] (`"posts"`, `"replies"` or `"reposts"`) from its cursor in
         * `nextCursors`. Resolves to `{ posts, replies, reposts, repostedBy, nextCursor }`; add it
         * with `Profiles.plus`.
         */
        @JsStatic
        fun timeline(handle: String, tab: String, cursor: String, signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) {
                toPlain(ProfileTimelinePage.serializer(), api.timeline(handle, timelineTab(tab), cursor))
            }

        /** Resolves to `{ isFollowing, isFollowedBy, followerCount }`. */
        @JsStatic
        fun follow(handle: String): Promise<dynamic> =
            scope.abortablePromise(null) { toPlain(FollowState.serializer(), api.follow(handle)) }

        /** Resolves to `{ isFollowing, isFollowedBy, followerCount }`. */
        @JsStatic
        fun unfollow(handle: String): Promise<dynamic> =
            scope.abortablePromise(null) { toPlain(FollowState.serializer(), api.unfollow(handle)) }
    }
}

/** Paging a `ProfilePage` the same way on every client. Arguments and results are plain objects. */
@JsExport
@JsName("Profiles")
class ProfilesJs private constructor() {
    companion object {
        /**
         * [page] with the profile and follow state of [fresh], keeping the tabs as loaded: for
         * when only the counts changed, e.g. after following someone.
         */
        @JsStatic
        fun withHeaderOf(page: dynamic, fresh: dynamic): dynamic =
            toPlain(ProfilePage.serializer(), profilePage(page).withHeaderOf(profilePage(fresh)))

        /** Where [tab]'s next page starts, or `null` at its end. */
        @JsStatic
        fun nextCursor(page: dynamic, tab: String): String? = profilePage(page).nextCursor(timelineTab(tab))

        /**
         * [page] with [next] (from `ProfilesApi.timeline`) of [tab] added after what's loaded,
         * leaving out posts already there, and the tab's cursor moved on.
         */
        @JsStatic
        fun plus(page: dynamic, tab: String, next: dynamic): dynamic =
            toPlain(
                ProfilePage.serializer(),
                profilePage(page).plus(timelineTab(tab), fromPlain(ProfileTimelinePage.serializer(), next)),
            )
    }
}

private fun profilePage(value: dynamic): ProfilePage = fromPlain(ProfilePage.serializer(), value)

private fun timelineTab(tab: String): ProfileTimelineTab =
    ProfileTimelineTab.entries.firstOrNull { it.path == tab } ?: throw IllegalArgumentException("Unknown profile tab: $tab")

private fun connectionList(list: String): ConnectionList =
    ConnectionList.entries.firstOrNull { it.path == list } ?: throw IllegalArgumentException("Unknown connection list: $list")
