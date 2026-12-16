package cc.ysocial.shared.api

import cc.ysocial.shared.contract.FeedPage
import cc.ysocial.shared.contract.LikeState
import cc.ysocial.shared.contract.PinState
import cc.ysocial.shared.contract.Post
import cc.ysocial.shared.contract.PostActivityPage
import cc.ysocial.shared.contract.PostActivityType
import cc.ysocial.shared.contract.PostEdits
import cc.ysocial.shared.contract.PostLinkPreviews
import cc.ysocial.shared.contract.PostPoll
import cc.ysocial.shared.contract.PostStates
import cc.ysocial.shared.contract.PostThread
import cc.ysocial.shared.contract.PostTranslation
import cc.ysocial.shared.contract.RepostState
import cc.ysocial.shared.contract.SaveState
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.Serializable

/**
 * What a signed-in, approved account does with posts. Each call returns the post's state after
 * it, so counts can be corrected to the server's. Writes are never retried automatically; liking
 * and reposting are idempotent, so calling again is safe.
 *
 * Common failures: `ApiError(401, "sign_in_required")`, `ApiError(403, "approval_required")` on the
 * waitlist, `ApiError(404, "post_not_found")`, and `429` when rate limited.
 */
class PostsApi(
    private val client: HttpClient,
    /** Where in a feed the viewer last saw a post, see [FeedContext.header]; null when that isn't tracked. */
    private val seenAt: (postId: String) -> String? = { null },
) {
    private fun HttpRequestBuilder.seen(postId: String) {
        seenAt(postId)?.let { header("X-Feed-Context", it) }
    }


    /** `PUT /api/posts/:id/like` */
    suspend fun like(postId: String): LikeState = client.put(path(postId, "like")) { seen(postId) }.decode()

    /** `DELETE /api/posts/:id/like` */
    suspend fun unlike(postId: String): LikeState = client.delete(path(postId, "like")) { seen(postId) }.decode()

    /** `PUT /api/posts/:id/repost`, visible to everyone. */
    suspend fun repost(postId: String): RepostState =
        client.put(path(postId, "repost")) {
            seen(postId)
            contentType(ContentType.Application.Json)
            setBody(RepostRequest(audience = "public"))
        }.decode()

    /** `DELETE /api/posts/:id/repost` */
    suspend fun unrepost(postId: String): RepostState = client.delete(path(postId, "repost")) { seen(postId) }.decode()

    /** `PUT /api/posts/:id/save`: keeps the post in the viewer's [saved] posts. */
    suspend fun save(postId: String): SaveState = client.put(path(postId, "save")) { seen(postId) }.decode()

    /** `DELETE /api/posts/:id/save` */
    suspend fun unsave(postId: String): SaveState = client.delete(path(postId, "save")) { seen(postId) }.decode()

    /**
     * `GET /api/posts/saved`: the viewer's saved posts, last saved first, 20 per page. Pass a page's
     * `nextCursor` to get the one after it.
     */
    suspend fun saved(cursor: String? = null): FeedPage =
        client.get("api/posts/saved") { cursor?.let { parameter("cursor", it) } }.decode()

    /**
     * `PUT /api/posts/:id/pin`: pins one of the viewer's own posts to their profile, in place of the
     * one pinned before. Replies can't be pinned: `ApiError(400, "invalid_pin")`.
     */
    suspend fun pin(postId: String): PinState = client.put(path(postId, "pin")).decode()

    /** `DELETE /api/posts/:id/pin` */
    suspend fun unpin(postId: String): PinState = client.delete(path(postId, "pin")).decode()

    /**
     * `PATCH /api/posts/:id`: changes the text of one of the viewer's own posts and returns the post
     * as it is now. Only possible until [Post.editExpiresAt]; later it fails with
     * `ApiError(409, "edit_window_expired")`. See [cc.ysocial.shared.composer.PostComposer.canSaveEdit].
     */
    suspend fun edit(postId: String, content: String): Post =
        client.patch("api/posts/${postId.encodeURLPathPart()}") {
            contentType(ContentType.Application.Json)
            setBody(EditRequest(content))
        }.decode<SinglePost>().post

    /**
     * `DELETE /api/posts/:id`: permanently deletes one of the viewer's own posts and every reply in
     * its thread.
     */
    suspend fun delete(postId: String) {
        client.delete("api/posts/${postId.encodeURLPathPart()}")
    }

    /**
     * `POST /api/posts` with text only: a new top-level post. [content] is trimmed by the server
     * and may be at most 2000 characters; an empty or invalid one fails with
     * `ApiError(400, "invalid_content")`. Pass the same [clientId] (a UUID) when retrying so the
     * post isn't created twice.
     */
    suspend fun create(content: String, clientId: String? = null): Post =
        client.post("api/posts") {
            contentType(ContentType.Application.Json)
            setBody(TextPostRequest(content, clientId))
        }.decode<CreatedPost>().post

    /**
     * `POST /api/posts` with everything a post can carry: text, at most one of a GIF, voice
     * message, song or poll, up to four images, and a quoted post. Tokens and ids come from the
     * pickers and uploads ([GifItem.token], [VoicesApi], [SongsApi.select], [PostImagesApi]).
     * See [cc.ysocial.shared.composer.PostComposer] for what makes a valid post. Pass the same
     * [PostInput.clientId] (a UUID) when retrying so the post isn't created twice.
     *
     * Fails like [create], and with e.g. `ApiError(400, "invalid_gif_selection")` or
     * `"invalid_voice_selection"` when a token expired. A voice chat can fail with
     * `ApiError(409, "voice_chat_already_live")`, `ApiError(400, "invalid_voice_chat_invitees")` or
     * `ApiError(503, "voice_chats_unavailable")`.
     */
    suspend fun publish(input: PostInput): Post =
        client.post("api/posts") {
            contentType(ContentType.Application.Json)
            setBody(input)
            timeout { requestTimeoutMillis = if (input.voiceToken != null) 15_000 else 20_000 }
        }.decode<CreatedPost>().post

    /**
     * `POST /api/posts/:id/replies` with text only. [content] is trimmed by the server and may be
     * at most 2000 characters; an empty or invalid one fails with `ApiError(400, "invalid_content")`.
     * Pass the same [clientId] (a UUID) when retrying so the reply isn't posted twice.
     */
    suspend fun reply(postId: String, content: String, clientId: String? = null): Post =
        publishReply(postId, PostInput(content = content, clientId = clientId))

    /**
     * `POST /api/posts/:id/replies` with everything a reply can carry: the same as [publish], except
     * a quote, since quotes are always top-level posts. Fails like [publish].
     */
    suspend fun publishReply(postId: String, input: PostInput): Post {
        require(input.quotedPostId == null) { "A reply can't quote a post" }
        return client.post(path(postId, "replies")) {
            seen(postId)
            contentType(ContentType.Application.Json)
            setBody(input)
            timeout { requestTimeoutMillis = if (input.voiceToken != null) 15_000 else 20_000 }
        }.decode<CreatedPost>().post
    }

    /**
     * `GET /api/posts/:id/thread`: the post, the chain above it (root first) and every reply below
     * it, up to 12 levels and 300 replies (then [PostThread.truncated]). Replies come shallowest
     * first, then oldest first; build the tree from their `parentId`.
     * Fails with `ApiError(404, "post_not_found")` when it was deleted or hidden.
     */
    suspend fun thread(postId: String): PostThread = client.get(path(postId, "thread")).decode()

    /**
     * `GET /api/posts/states`: the current version of up to 50 posts, e.g. after a live `change`
     * event. Posts that were hidden or whose author was banned come back in [PostStates.hiddenIds];
     * deleted ones are in neither list.
     */
    suspend fun states(ids: List<String>): PostStates {
        require(ids.size in 1..50) { "states takes 1 to 50 ids" }
        return client.get("api/posts/states") { parameter("ids", ids.joinToString(",")) }.decode()
    }

    /**
     * `GET /api/posts/:id`: one post, e.g. to preview a link to it. Works signed out.
     * Fails with `ApiError(404, "post_not_found")` when it was deleted or hidden.
     */
    suspend fun post(postId: String): Post =
        client.get("api/posts/${postId.encodeURLPathPart()}").decode<SinglePost>().post

    /** `GET /api/posts/:id/edits`: every version of the post's text, the current one first. */
    suspend fun edits(postId: String): PostEdits = client.get(path(postId, "edits")).decode()

    /**
     * `GET /api/posts/:id/link-previews`: titles and a preview card for the website links in the
     * post's text, four links per page from [offset]. Works signed out. Posts without website links
     * get an empty result.
     */
    suspend fun linkPreviews(postId: String, offset: Int = 0): PostLinkPreviews {
        require(offset >= 0) { "offset must not be negative" }
        return client.get(path(postId, "link-previews")) { if (offset > 0) parameter("offset", offset) }.decode()
    }

    /**
     * `PUT /api/posts/:id/poll/vote`: votes for the option at [optionIndex] and returns the poll's
     * new results. Voting again moves the vote; it can't be taken back. Fails with
     * `ApiError(404, "poll_not_found")` or `ApiError(400, "invalid_poll_option")`.
     */
    suspend fun vote(postId: String, optionIndex: Int): PostPoll =
        client.put(path(postId, "poll/vote")) {
            seen(postId)
            contentType(ContentType.Application.Json)
            setBody(VoteRequest(optionIndex))
        }.decode<PollResult>().poll

    /**
     * `GET /api/posts/:id/activity`: who liked, reposted or quoted the post, 50 per page. Pass a
     * page's `nextCursor` to get the one after it. Works signed out.
     */
    suspend fun activity(postId: String, type: PostActivityType, cursor: String? = null): PostActivityPage =
        client.get(path(postId, "activity")) {
            parameter("type", type.path)
            cursor?.let { parameter("cursor", it) }
        }.decode()

    /**
     * `GET /api/posts/:id/poll/voters`: who voted for what, 50 per page; with [options] only those
     * who picked one of them. Anonymous polls don't tell: `ApiError(403, "poll_is_anonymous")`.
     */
    suspend fun voters(postId: String, options: Collection<Int> = emptyList(), cursor: String? = null): PostActivityPage =
        client.get(path(postId, "poll/voters")) {
            options.forEach { parameter("option", it) }
            cursor?.let { parameter("cursor", it) }
        }.decode()

    /**
     * `POST /api/posts/:id/translate`: the post's text in [target], a language code such as `en`.
     * Only where [cc.ysocial.shared.contract.Session.Active.translation] says so. Fails with
     * `ApiError(503, "translate_unavailable")` or `"translate_busy"`, `ApiError(422,
     * "translate_unsupported")` for a language the server can't translate to or from, and
     * `ApiError(429, "translate_limit")`.
     */
    suspend fun translate(postId: String, target: String): PostTranslation =
        client.post(path(postId, "translate")) {
            contentType(ContentType.Application.Json)
            setBody(TranslateRequest(target))
            timeout { requestTimeoutMillis = 30_000 }
        }.decode()

    private fun path(postId: String, action: String) = "api/posts/${postId.encodeURLPathPart()}/$action"
}

/** A poll to attach to a post: a title (1-120 characters) and 2-6 distinct options (1-80 each). */
@Serializable
data class PollInput(
    val title: String,
    val options: List<String>,
    val anonymous: Boolean = false,
)

/** What [PostsApi.publish] sends. Leave out what the post doesn't carry. */
@Serializable
data class PostInput(
    val content: String,
    val clientId: String? = null,
    val gifToken: String? = null,
    val voiceToken: String? = null,
    val songId: Long? = null,
    val attachmentIds: List<String> = emptyList(),
    val poll: PollInput? = null,
    val quotedPostId: String? = null,
    /** Starts a voice chat; [content] is its title. Can't be combined with media, a poll or a quote. */
    val voiceChat: VoiceChatInput? = null,
)

@Serializable
private data class RepostRequest(val audience: String)

@Serializable
private data class TextPostRequest(val content: String, val clientId: String? = null)

@Serializable
private data class VoteRequest(val optionIndex: Int)

@Serializable
private data class TranslateRequest(val target: String)

@Serializable
private data class PollResult(val poll: PostPoll)

@Serializable
private data class EditRequest(val content: String)

@Serializable
private data class CreatedPost(val post: Post)

@Serializable
private data class SinglePost(val post: Post)
