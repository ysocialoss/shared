package cc.ysocial.shared.api

import cc.ysocial.shared.contract.FeedPage
import kotlin.js.JsName
import kotlin.js.JsStatic
import kotlin.js.Promise
import kotlinx.coroutines.MainScope
import web.abort.AbortSignal

/**
 * [FeedApi] for JS/TypeScript: the home feeds, 20 posts per page. Results are plain objects in
 * the API's JSON shape. See `AuthApi` for errors and aborts.
 */
@JsExport
@JsName("FeedApi")
class FeedApiJs private constructor() {
    companion object {
        private val scope = MainScope()
        private val api = FeedApi(webClient())

        /** Resolves to `FeedPage` (`{ posts, repostedBy, nextCursor, serverNow }`). Works signed out. */
        @JsStatic
        fun latest(cursor: String? = null, signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) { toPlain(FeedPage.serializer(), api.latest(cursor)) }

        /**
         * Resolves to `FeedPage`. Needs an approved account. Pass [anchor], a post id, to continue at
         * that post (`feed_anchor_not_found` when it's gone).
         */
        @JsStatic
        fun following(cursor: String? = null, signal: AbortSignal? = null, anchor: String? = null): Promise<dynamic> =
            scope.abortablePromise(signal) { toPlain(FeedPage.serializer(), api.following(cursor, anchor)) }

        /** Resolves to `FeedPreferences` (`{ personalize, chosen }`). */
        @JsStatic
        fun preferences(signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) { toPlain(FeedPreferences.serializer(), api.preferences()) }

        /** Resolves to `{ personalize, chosen: true, cleared }`, `cleared` counting deleted events. */
        @JsStatic
        fun updatePreferences(personalize: Boolean): Promise<dynamic> =
            scope.abortablePromise(null) { toPlain(FeedPreferences.serializer(), api.updatePreferences(personalize)) }

        /** Deletes the recorded activity; resolves to how many records it held. */
        @JsStatic
        fun clearActivity(): Promise<Int> = scope.abortablePromise(null) { api.clearActivity() }

        /** Posts and replies using [topic] (without `#`), newest first. Resolves to `FeedPage`. Works signed out. */
        @JsStatic
        fun topic(topic: String, cursor: String? = null, signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) { toPlain(FeedPage.serializer(), api.topic(topic, cursor)) }

        /** Resolves to how many posts and replies use [topic]. */
        @JsStatic
        fun topicPostCount(topic: String, signal: AbortSignal? = null): Promise<Int> =
            scope.abortablePromise(signal) { api.topicPostCount(topic) }
    }
}

/**
 * [LiveFeed] for JS/TypeScript: the feed stream, `GET /api/live`. Events carry ids only; load the
 * posts through `PostsApi`.
 */
@JsExport
@JsName("LiveFeed")
class LiveFeedJs private constructor() {
    companion object {
        private val scope = MainScope()
        private val feed = LiveFeed(webClient())

        /**
         * Connects, reconnecting with backoff, until the returned function is called (e.g. when the
         * page is hidden). [onEvent] gets one of:
         *
         * - `{ type: "connected" }`, `{ type: "disconnected" }`
         * - `{ type: "post", id, parentId, authorId, reposted }`
         * - `{ type: "change", ids }`: load these posts again (`PostsApi.states`)
         * - `{ type: "resync" }`: events may have been missed; reload the head of the feed
         * - `{ type: "account" }`: read the session again
         * - `{ type: "approval" }`, `{ type: "waitlist" }`
         */
        @JsStatic
        fun watch(onEvent: (dynamic) -> Unit, onError: ((Throwable) -> Unit)? = null): () -> Unit =
            scope.watch(feed.events(), onEvent, onError, ::liveEventToPlain)
    }
}

internal fun liveEventToPlain(event: LiveEvent): dynamic = when (event) {
    LiveEvent.Connected -> plainObject("type" to "connected")
    is LiveEvent.Disconnected -> plainObject("type" to "disconnected")
    is LiveEvent.NewPost -> plainObject(
        "type" to "post",
        "id" to event.id,
        "parentId" to event.parentId,
        "authorId" to event.authorId,
        "reposted" to event.reposted,
    )
    is LiveEvent.Changed -> plainObject("type" to "change", "ids" to event.ids.toTypedArray())
    LiveEvent.Resync -> plainObject("type" to "resync")
    LiveEvent.Account -> plainObject("type" to "account")
    LiveEvent.Approval -> plainObject("type" to "approval")
    LiveEvent.Waitlist -> plainObject("type" to "waitlist")
}
