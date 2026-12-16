package cc.ysocial.shared.api

import cc.ysocial.shared.contract.LikeState
import cc.ysocial.shared.contract.PinState
import cc.ysocial.shared.contract.PostActivityType
import cc.ysocial.shared.contract.PostTranslation
import cc.ysocial.shared.contract.RepostState
import cc.ysocial.shared.contract.SaveState
import cc.ysocial.shared.network.ApiError
import cc.ysocial.shared.network.HttpClientFactory
import cc.ysocial.shared.network.RetryPolicy
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest

class PostsApiTest {

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    private fun api(handler: MockRequestHandler) = PostsApi(
        HttpClientFactory.create("https://api.example.com", MockEngine(handler), RetryPolicy(baseDelayMs = 0)),
    )

    @Test
    fun likeAndRepostUseTheirMethodsAndReturnTheNewState() = runTest {
        val calls = mutableListOf<String>()
        val api = api { request ->
            calls += "${request.method.value} ${request.url.encodedPath} ${request.body.toByteArray().decodeToString()}"
            val body = when (request.url.encodedPath.substringAfterLast('/')) {
                "like" -> """{"likes": ${if (request.method == HttpMethod.Put) 3 else 2}, "liked": ${request.method == HttpMethod.Put}}"""
                else -> """{"reposts": 1, "reposted": true, "repostAudience": "public"}"""
            }
            respond(body, HttpStatusCode.OK, jsonHeaders)
        }

        assertEquals(LikeState(3, true), api.like("p1"))
        assertEquals(LikeState(2, false), api.unlike("p1"))
        assertEquals(RepostState(1, true), api.repost("p1"))
        assertEquals(
            listOf(
                "PUT /api/posts/p1/like ",
                "DELETE /api/posts/p1/like ",
                """PUT /api/posts/p1/repost {"audience":"public"}""",
            ),
            calls,
        )
    }

    @Test
    fun replySendsTextAndReturnsThePost() = runTest {
        val api = api { request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/posts/p1/replies", request.url.encodedPath)
            assertEquals("""{"content":"Hi there","clientId":"c1"}""", request.body.toByteArray().decodeToString())
            respond(
                """{"post": {"id": "r1", "parentId": "p1", "content": "Hi there", "createdAt": "2026-12-07T18:00:00.000Z",
                    "author": {"id": "u1", "handle": "ytest", "displayName": "ytest", "avatarUrl": null}},
                    "serverNow": "2026-12-07T18:00:00.000Z"}""",
                HttpStatusCode.Created,
                jsonHeaders,
            )
        }
        val reply = api.reply("p1", "Hi there", clientId = "c1")
        assertEquals("r1", reply.id)
        assertEquals("p1", reply.parentId)
    }

    @Test
    fun publishReplySendsAttachmentsAndRefusesQuotes() = runTest {
        val api = api { request ->
            assertEquals("/api/posts/p1/replies", request.url.encodedPath)
            assertEquals(
                """{"content":"Look","clientId":"c2","gifToken":"g1","attachmentIds":["i1","i2"],"poll":{"title":"Which?","options":["A","B"]}}""",
                request.body.toByteArray().decodeToString(),
            )
            respond(
                """{"post": {"id": "r2", "parentId": "p1", "content": "Look", "createdAt": "2026-12-07T18:00:00.000Z",
                    "author": {"id": "u1", "handle": "ytest", "displayName": "ytest", "avatarUrl": null}},
                    "serverNow": "2026-12-07T18:00:00.000Z"}""",
                HttpStatusCode.Created,
                jsonHeaders,
            )
        }
        val input = PostInput(
            content = "Look",
            clientId = "c2",
            gifToken = "g1",
            attachmentIds = listOf("i1", "i2"),
            poll = PollInput("Which?", listOf("A", "B")),
        )
        assertEquals("p1", api.publishReply("p1", input).parentId)
        assertFailsWith<IllegalArgumentException> { api.publishReply("p1", input.copy(quotedPostId = "q1")) }
    }

    @Test
    fun createSendsTextAndReturnsThePost() = runTest {
        val api = api { request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/posts", request.url.encodedPath)
            assertEquals("""{"content":"Hello","clientId":"c1"}""", request.body.toByteArray().decodeToString())
            respond(
                """{"post": {"id": "n1", "parentId": null, "content": "Hello", "createdAt": "2026-12-07T18:00:00.000Z",
                    "author": {"id": "u1", "handle": "ytest", "displayName": "ytest", "avatarUrl": null}},
                    "serverNow": "2026-12-07T18:00:00.000Z"}""",
                HttpStatusCode.Created,
                jsonHeaders,
            )
        }
        val post = api.create("Hello", clientId = "c1")
        assertEquals("n1", post.id)
        assertEquals(null, post.parentId)
    }

    @Test
    fun statesAsksForTheIdsAndSplitsHiddenOnes() = runTest {
        val api = api { request ->
            assertEquals("https://api.example.com/api/posts/states?ids=p1%2Cp2", request.url.toString())
            respond(
                """{"viewerId": null, "posts": [{"id": "p1", "content": "Edited", "createdAt": "2026-12-07T18:00:00.000Z", "likes": 5,
                    "author": {"id": "u1", "handle": "ytest", "displayName": "ytest", "avatarUrl": null}}],
                    "hiddenIds": ["p2"]}""",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }
        val states = api.states(listOf("p1", "p2"))
        assertEquals(5, states.posts.single().likes)
        assertEquals(listOf("p2"), states.hiddenIds)
    }

    @Test
    fun threadReadsAncestorsAndReplies() = runTest {
        val author = """"author": {"id": "u1", "handle": "ytest", "displayName": "ytest", "avatarUrl": null}"""
        val api = api { request ->
            assertEquals("https://api.example.com/api/posts/p2/thread", request.url.toString())
            respond(
                """{"post": {"id": "p2", "content": "Middle", "createdAt": "2026-12-07T18:00:00.000Z", "parentId": "p1", $author},
                    "ancestors": [{"id": "p1", "content": "Root", "createdAt": "2026-12-07T17:00:00.000Z", $author}],
                    "replies": [{"id": "p3", "content": "Reply", "createdAt": "2026-12-07T19:00:00.000Z", "parentId": "p2", $author}, {"broken": true}],
                    "truncated": false, "serverNow": "2026-12-07T19:00:00.000Z"}""",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }
        val thread = api.thread("p2")
        assertEquals("p1", thread.ancestors.single().id)
        assertEquals("p2", thread.replies.single().parentId)
    }

    @Test
    fun writesAreNotRetried() = runTest {
        var attempts = 0
        val api = api {
            attempts++
            respond("""{"error": "temporarily_unavailable"}""", HttpStatusCode.ServiceUnavailable, jsonHeaders)
        }
        assertEquals(503, assertFailsWith<ApiError> { api.like("p1") }.status)
        assertEquals(1, attempts)
    }

    @Test
    fun linkPreviewsPageByOffset() = runTest {
        val urls = mutableListOf<String>()
        val api = api { request ->
            urls += request.url.toString()
            respond(
                """{"nextOffset": 4, "links": [{"href": "https://example.com/", "title": "Example", "iconKey": "k1"}, {"title": 1}],
                    "previews": [{"href": "https://example.com/", "title": "Example", "siteName": "Example", "imageKey": "k1", "iconKey": "k1"}]}""",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }
        val first = api.linkPreviews("p1")
        assertEquals("Example", first.links.single().title)
        assertEquals("k1", first.previews.single().imageKey)
        assertEquals(4, first.nextOffset)
        api.linkPreviews("p1", offset = 4)
        assertEquals(
            listOf("https://api.example.com/api/posts/p1/link-previews", "https://api.example.com/api/posts/p1/link-previews?offset=4"),
            urls,
        )
    }

    @Test
    fun saveAndPinUseTheirMethodsAndReturnTheNewState() = runTest {
        val calls = mutableListOf<String>()
        val api = api { request ->
            calls += "${request.method.value} ${request.url.encodedPath}"
            val on = request.method == HttpMethod.Put
            val body = when (request.url.encodedPath.substringAfterLast('/')) {
                "save" -> """{"saved": $on}"""
                else -> """{"pinned": $on, "previousPinnedId": ${if (on) "\"p0\"" else "null"}}"""
            }
            respond(body, HttpStatusCode.OK, jsonHeaders)
        }
        assertEquals(SaveState(true), api.save("p1"))
        assertEquals(SaveState(false), api.unsave("p1"))
        assertEquals(PinState(true, "p0"), api.pin("p1"))
        assertEquals(PinState(false, null), api.unpin("p1"))
        assertEquals(
            listOf("PUT /api/posts/p1/save", "DELETE /api/posts/p1/save", "PUT /api/posts/p1/pin", "DELETE /api/posts/p1/pin"),
            calls,
        )
    }

    @Test
    fun savedPagesWithTheCursor() = runTest {
        val api = api { request ->
            assertEquals("https://api.example.com/api/posts/saved?cursor=abc", request.url.toString())
            respond(
                """{"posts": [{"id": "p1", "content": "Kept", "createdAt": "2026-12-07T18:00:00.000Z", "saved": true, "pinned": true,
                    "author": {"id": "u1", "handle": "ytest", "displayName": "ytest", "avatarUrl": null}}],
                    "repostedBy": {}, "nextCursor": null}""",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }
        val post = api.saved("abc").posts.single()
        assertEquals(true, post.saved)
        assertEquals(true, post.pinned)
    }

    @Test
    fun editSendsTheTextAndReturnsThePost() = runTest {
        val api = api { request ->
            assertEquals(HttpMethod.Patch, request.method)
            assertEquals("/api/posts/p1", request.url.encodedPath)
            assertEquals("""{"content":"Fixed"}""", request.body.toByteArray().decodeToString())
            respond(
                """{"post": {"id": "p1", "content": "Fixed", "createdAt": "2026-12-07T18:00:00.000Z", "editedAt": "2026-12-07T18:05:00.000Z",
                    "editExpiresAt": "2026-12-07T18:15:00.000Z",
                    "author": {"id": "u1", "handle": "ytest", "displayName": "ytest", "avatarUrl": null}},
                    "serverNow": "2026-12-07T18:05:00.000Z"}""",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }
        val post = api.edit("p1", "Fixed")
        assertEquals("Fixed", post.content)
        assertEquals(post.createdAtMillis + 15 * 60_000, post.editExpiresAtMillis)
    }

    @Test
    fun editAfterTheWindowFails() = runTest {
        val api = api { respond("""{"error": "edit_window_expired"}""", HttpStatusCode.Conflict, jsonHeaders) }
        assertEquals("edit_window_expired", assertFailsWith<ApiError> { api.edit("p1", "Late") }.code)
    }

    @Test
    fun deleteAcceptsAnEmptyAnswerAndReportsFailures() = runTest {
        val calls = mutableListOf<String>()
        val api = api { request ->
            calls += "${request.method.value} ${request.url.encodedPath}"
            if (request.url.encodedPath.endsWith("p1")) respond("", HttpStatusCode.NoContent)
            else respond("""{"error": "not_post_author"}""", HttpStatusCode.Forbidden, jsonHeaders)
        }
        api.delete("p1")
        assertEquals("not_post_author", assertFailsWith<ApiError> { api.delete("p2") }.code)
        assertEquals(listOf("DELETE /api/posts/p1", "DELETE /api/posts/p2"), calls)
    }

    @Test
    fun voteSendsTheOptionAndReturnsTheNewResults() = runTest {
        val api = api { request ->
            assertEquals("PUT /api/posts/p1/poll/vote", "${request.method.value} ${request.url.encodedPath}")
            assertEquals("""{"optionIndex":1}""", request.body.toByteArray().decodeToString())
            respond(
                """{"poll": {"title": "Tea?", "options": [{"label": "Yes", "votes": 1}, {"label": "No", "votes": 3}],
                    "anonymous": false, "selectedOption": 1}}""",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }
        val poll = api.vote("p1", 1)
        assertEquals(1, poll.selectedOption)
        assertEquals(4, poll.totalVotes)
    }

    @Test
    fun activityAndVotersListPeople() = runTest {
        val urls = mutableListOf<String>()
        val api = api { request ->
            urls += request.url.encodedPathAndQuery
            val extra = if ("voters" in request.url.encodedPath) """"optionLabel": "Yes"""" else """"quoteId": "q1""""
            respond(
                """{"users": [{"id": "u1", "handle": "kit", "displayName": "Kit", "avatarUrl": null, $extra}, {"id": 4}],
                    "nextCursor": "n"}""",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }
        val quotes = api.activity("p1", PostActivityType.Quotes)
        assertEquals(listOf("q1"), quotes.users.map { it.quoteId })
        assertEquals("n", quotes.nextCursor)
        api.activity("p1", PostActivityType.Likes, "n")
        assertEquals("Yes", api.voters("p1", listOf(0, 2)).users.single().optionLabel)
        assertEquals(
            listOf(
                "/api/posts/p1/activity?type=quotes",
                "/api/posts/p1/activity?type=likes&cursor=n",
                "/api/posts/p1/poll/voters?option=0&option=2",
            ),
            urls,
        )
    }

    @Test
    fun translateSendsTheLanguageAndReturnsTheText() = runTest {
        val api = api { request ->
            assertEquals("POST /api/posts/p1/translate", "${request.method.value} ${request.url.encodedPath}")
            assertEquals("""{"target":"de"}""", request.body.toByteArray().decodeToString())
            respond("""{"text": "Hallo", "source": "en", "target": "de", "translated": true}""", HttpStatusCode.OK, jsonHeaders)
        }
        assertEquals(PostTranslation("Hallo", "en", "de", true), api.translate("p1", "de"))
    }

    @Test
    fun aVoiceChatIsStartedWithItsPost() = runTest {
        val api = api { request ->
            assertEquals(
                """{"content":"Late night","voiceChat":{"audience":"public","inviteeIds":[]}}""",
                request.body.toByteArray().decodeToString(),
            )
            respond("""{"error": "voice_chat_already_live"}""", HttpStatusCode.Conflict, jsonHeaders)
        }
        val failure = assertFailsWith<ApiError> {
            api.publish(PostInput("Late night", voiceChat = VoiceChatInput(VoiceChatAudience.Everyone, emptyList())))
        }
        assertEquals("voice_chat_already_live", failure.code)
    }
}
