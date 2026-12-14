package cc.ysocial.shared.api

import cc.ysocial.shared.contract.FeedPage
import cc.ysocial.shared.contract.LikeState
import cc.ysocial.shared.contract.PinState
import cc.ysocial.shared.contract.Post
import cc.ysocial.shared.contract.PostActivityPage
import cc.ysocial.shared.contract.PostActivityType
import cc.ysocial.shared.contract.PostEdits
import cc.ysocial.shared.contract.PostImage
import cc.ysocial.shared.contract.PostImageListSerializer
import cc.ysocial.shared.contract.PostLinkPreviews
import cc.ysocial.shared.contract.PostPoll
import cc.ysocial.shared.contract.PostSong
import cc.ysocial.shared.contract.PostStates
import cc.ysocial.shared.contract.PostThread
import cc.ysocial.shared.contract.PostTranslation
import cc.ysocial.shared.contract.RepostState
import cc.ysocial.shared.contract.SaveState
import cc.ysocial.shared.contract.attachedImages
import kotlin.js.JsName
import kotlin.js.JsStatic
import kotlin.js.Promise
import kotlinx.coroutines.MainScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import web.abort.AbortSignal

/**
 * [PostsApi] for JS/TypeScript. Results are plain objects in the API's JSON shape. Writes are
 * never retried automatically. See `AuthApi` for errors and aborts.
 */
@JsExport
@JsName("PostsApi")
class PostsApiJs private constructor() {
    companion object {
        private val scope = MainScope()
        private val api = PostsApi(webClient())

        /** Resolves to `{ likes, liked }`. */
        @JsStatic
        fun like(postId: String): Promise<dynamic> =
            scope.abortablePromise(null) { toPlain(LikeState.serializer(), api.like(postId)) }

        /** Resolves to `{ likes, liked }`. */
        @JsStatic
        fun unlike(postId: String): Promise<dynamic> =
            scope.abortablePromise(null) { toPlain(LikeState.serializer(), api.unlike(postId)) }

        /** Reposts to everyone. Resolves to `{ reposts, reposted }`. */
        @JsStatic
        fun repost(postId: String): Promise<dynamic> =
            scope.abortablePromise(null) { toPlain(RepostState.serializer(), api.repost(postId)) }

        /** Resolves to `{ reposts, reposted }`. */
        @JsStatic
        fun unrepost(postId: String): Promise<dynamic> =
            scope.abortablePromise(null) { toPlain(RepostState.serializer(), api.unrepost(postId)) }

        /** Resolves to `{ saved }`. */
        @JsStatic
        fun save(postId: String): Promise<dynamic> =
            scope.abortablePromise(null) { toPlain(SaveState.serializer(), api.save(postId)) }

        /** Resolves to `{ saved }`. */
        @JsStatic
        fun unsave(postId: String): Promise<dynamic> =
            scope.abortablePromise(null) { toPlain(SaveState.serializer(), api.unsave(postId)) }

        /** The viewer's saved posts, last saved first. Resolves to `FeedPage`. */
        @JsStatic
        fun saved(cursor: String? = null, signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) { toPlain(FeedPage.serializer(), api.saved(cursor)) }

        /** Pins one of the viewer's own posts. Resolves to `{ pinned, previousPinnedId }`. */
        @JsStatic
        fun pin(postId: String): Promise<dynamic> =
            scope.abortablePromise(null) { toPlain(PinState.serializer(), api.pin(postId)) }

        /** Resolves to `{ pinned, previousPinnedId }`. */
        @JsStatic
        fun unpin(postId: String): Promise<dynamic> =
            scope.abortablePromise(null) { toPlain(PinState.serializer(), api.unpin(postId)) }

        /** Votes for the option at [optionIndex], or moves the vote there. Resolves to the `Poll` with its new results. */
        @JsStatic
        fun vote(postId: String, optionIndex: Int): Promise<dynamic> =
            scope.abortablePromise(null) { toPlain(PostPoll.serializer(), api.vote(postId, optionIndex)) }

        /**
         * Who acted on a post; [type] is `"likes"`, `"reposts"` or `"quotes"`. Resolves to
         * `{ users, nextCursor }`; in the quotes, users carry the `quoteId` of their post.
         */
        @JsStatic
        fun activity(postId: String, type: String, cursor: String? = null, signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) {
                val activity = requireNotNull(PostActivityType.entries.find { it.path == type }) { "Unknown activity: $type" }
                toPlain(PostActivityPage.serializer(), api.activity(postId, activity, cursor))
            }

        /**
         * Who voted for what in a public poll, or only for [options] (indices). Resolves to
         * `{ users, nextCursor }`; users carry their `optionLabel`.
         */
        @JsStatic
        fun voters(
            postId: String,
            options: Array<Int> = emptyArray(),
            cursor: String? = null,
            signal: AbortSignal? = null,
        ): Promise<dynamic> =
            scope.abortablePromise(signal) { toPlain(PostActivityPage.serializer(), api.voters(postId, options.toList(), cursor)) }

        /**
         * The post's text in [target], a language code such as `"en"`. Only when the session's
         * `translation` is set. Resolves to `{ text, source, target, translated }`.
         */
        @JsStatic
        fun translate(postId: String, target: String, signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) { toPlain(PostTranslation.serializer(), api.translate(postId, target)) }

        /** Changes the text of one of the viewer's own posts, until its `editExpiresAt`. Resolves to the `Post`. */
        @JsStatic
        fun edit(postId: String, content: String): Promise<dynamic> =
            scope.abortablePromise(null) { toPlain(Post.serializer(), api.edit(postId, content)) }

        /** Permanently deletes one of the viewer's own posts and the replies in its thread. */
        @JsStatic
        fun remove(postId: String): Promise<dynamic> =
            scope.abortablePromise(null) {
                api.delete(postId)
                undefined
            }

        /**
         * A text-only top-level post. Resolves to the new `Post`. Pass the same [clientId] (a UUID)
         * when retrying so it isn't posted twice.
         */
        @JsStatic
        fun create(content: String, clientId: String? = null): Promise<dynamic> =
            scope.abortablePromise(null) { toPlain(Post.serializer(), api.create(content, clientId)) }

        /**
         * A post with everything it can carry. [input] is a `PostInput`: `{ content, clientId?,
         * gifToken?, voiceToken?, songId?, attachmentIds?, poll?: { title, options, anonymous? },
         * quotedPostId?, voiceChat? }`; `PostComposer.voiceChatPost` makes one with a voice chat, `PostComposer.pollInput` makes the poll. Resolves to the new `Post`.
         */
        @JsStatic
        fun publish(input: dynamic): Promise<dynamic> =
            scope.abortablePromise(null) {
                toPlain(Post.serializer(), api.publish(fromPlain(PostInput.serializer(), input)))
            }

        /** A text-only reply to [postId]. Resolves to the new `Post`. */
        @JsStatic
        fun reply(postId: String, content: String, clientId: String? = null): Promise<dynamic> =
            scope.abortablePromise(null) { toPlain(Post.serializer(), api.reply(postId, content, clientId)) }

        /**
         * A reply to [postId] with everything a reply can carry: [input] is shaped like `publish`'s,
         * without `quotedPostId`. Resolves to the new `Post`.
         */
        @JsStatic
        fun publishReply(postId: String, input: dynamic): Promise<dynamic> =
            scope.abortablePromise(null) {
                toPlain(Post.serializer(), api.publishReply(postId, fromPlain(PostInput.serializer(), input)))
            }

        /** Resolves to `{ post, ancestors, replies, truncated }`. */
        @JsStatic
        fun thread(postId: String, signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) { toPlain(PostThread.serializer(), api.thread(postId)) }

        /** The current version of 1 to 50 posts. Resolves to `{ posts, hiddenIds }`. */
        @JsStatic
        fun states(ids: Array<String>, signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) { toPlain(PostStates.serializer(), api.states(ids.toList())) }

        /** One post. Resolves to `Post`. Works signed out. */
        @JsStatic
        fun post(postId: String, signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) { toPlain(Post.serializer(), api.post(postId)) }

        /** Every version of the post's text, newest first. Resolves to `{ versions: { content, at }[] }`. */
        @JsStatic
        fun edits(postId: String, signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) { toPlain(PostEdits.serializer(), api.edits(postId)) }

        /**
         * Titles and a preview card for the website links in the post, four per page from
         * [offset]. Resolves to `{ links, previews, nextOffset }`. Works signed out.
         */
        @JsStatic
        fun linkPreviews(postId: String, offset: Int = 0, signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) { toPlain(PostLinkPreviews.serializer(), api.linkPreviews(postId, offset)) }
    }
}

/** What clients work out from a post the same way everywhere. Arguments are plain objects from the API. */
@JsExport
@JsName("Posts")
class PostsJs private constructor() {
    companion object {
        /**
         * The images of a `Post` or quoted post in order, from its `imageIds`, each with its
         * `width`, `height` and `blurhash` where the server sent them (else `null`).
         */
        @JsStatic
        fun images(post: dynamic): dynamic {
            val parsed = fromPlain(ImageFields.serializer(), post)
            return toPlain(ListSerializer(PostImage.serializer()), attachedImages(parsed.imageIds, parsed.images))
        }

        /**
         * The services a `Song` (`post.song`) can be opened on, most popular first:
         * `{ id, name, url }[]`. Unknown services and links that aren't https are left out.
         */
        @JsStatic
        fun songServices(song: dynamic): Array<dynamic> =
            fromPlain(PostSong.serializer(), song).services
                .map { plainObject("id" to it.service.id, "name" to it.service.displayName, "url" to it.url) }
                .toTypedArray()
    }
}

/** The image fields of a post or quoted post. */
@Serializable
private class ImageFields(
    val imageIds: List<String> = emptyList(),
    @Serializable(with = PostImageListSerializer::class)
    val images: List<PostImage> = emptyList(),
)
