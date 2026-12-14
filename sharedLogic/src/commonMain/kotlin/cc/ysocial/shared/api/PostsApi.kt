package cc.ysocial.shared.api

import cc.ysocial.shared.contract.FeedPage
import cc.ysocial.shared.contract.LikeState
import cc.ysocial.shared.contract.PinState
import cc.ysocial.shared.contract.Post
import cc.ysocial.shared.contract.PostEdits
import cc.ysocial.shared.contract.PostLinkPreviews
import cc.ysocial.shared.contract.PostStates
import cc.ysocial.shared.contract.PostThread
import cc.ysocial.shared.contract.RepostState
import cc.ysocial.shared.contract.SaveState
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.plugins.timeout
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
class PostsApi(private val client: HttpClient) {

    /** `PUT /api/posts/:id/like` */
    suspend fun like(postId: String): LikeState = client.put(path(postId, "like")).decode()

    /** `DELETE /api/posts/:id/like` */
    suspend fun unlike(postId: String): LikeState = client.delete(path(postId, "like")).decode()

    /** `PUT /api/posts/:id/repost`, visible to everyone. */
    suspend fun repost(postId: String): RepostState =
        client.put(path(postId, "repost")) {
            contentType(ContentType.Application.Json)
            setBody(RepostRequest(audience = "public"))
        }.decode()

    /** `DELETE /api/posts/:id/repost` */
    suspend fun unrepost(postId: String): RepostState = client.delete(path(postId, "repost")).decode()

    /** `PUT /api/posts/:id/save`: keeps the post in the viewer's [saved] posts. */
    suspend fun save(postId: String): SaveState = client.put(path(postId, "save")).decode()

    /** `DELETE /api/posts/:id/save` */
    suspend fun unsave(postId: String): SaveState = client.delete(path(postId, "save")).decode()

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
     * `"invalid_voice_selection"` when a token expired.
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
)

@Serializable
private data class RepostRequest(val audience: String)

@Serializable
private data class TextPostRequest(val content: String, val clientId: String? = null)

@Serializable
private data class EditRequest(val content: String)

@Serializable
private data class CreatedPost(val post: Post)

@Serializable
private data class SinglePost(val post: Post)
