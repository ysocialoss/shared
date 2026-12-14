package cc.ysocial.shared.api

import cc.ysocial.shared.network.ApiError
import cc.ysocial.shared.network.HttpClientFactory
import cc.ysocial.shared.network.RetryPolicy
import io.ktor.client.HttpClient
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
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class ComposerApisTest {

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    private fun client(handler: MockRequestHandler): HttpClient =
        HttpClientFactory.create("https://api.example.com", MockEngine(handler), RetryPolicy(baseDelayMs = 0))

    private val postJson = """
        {"post": {"id": "p9", "author": {"id": "u1", "handle": "ann", "displayName": "Ann", "avatarUrl": null},
         "content": "Hi", "createdAt": "2026-01-01T00:00:00.000Z", "likes": 0, "liked": false,
         "replies": 0, "reposts": 0, "reposted": false, "editedAt": null, "parentId": null}}
    """.trimIndent()

    @Test
    fun publishSendsOnlyWhatThePostCarries() = runTest {
        var body = ""
        val api = PostsApi(client { request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/posts", request.url.encodedPath)
            body = request.body.toByteArray().decodeToString()
            respond(postJson, HttpStatusCode.Created, jsonHeaders)
        })

        val post = api.publish(
            PostInput(
                content = "Hi",
                clientId = "c1",
                gifToken = "g",
                songId = 7,
                attachmentIds = listOf("i1"),
                poll = PollInput("Q", listOf("a", "b")),
                quotedPostId = "q1",
            ),
        )

        assertEquals("p9", post.id)
        assertEquals(
            """{"content":"Hi","clientId":"c1","gifToken":"g","songId":7,"attachmentIds":["i1"],""" +
                """"poll":{"title":"Q","options":["a","b"]},"quotedPostId":"q1"}""",
            body,
        )
        api.publish(PostInput(content = "Hi"))
        assertEquals("""{"content":"Hi"}""", body)
    }

    @Test
    fun imageUploadsSendTheBytesAndName() = runTest {
        val calls = mutableListOf<String>()
        val api = PostImagesApi(client { request ->
            calls += "${request.method.value} ${request.url.encodedPath} ${request.headers["X-Post-Image-Name"]}"
            if (request.method == HttpMethod.Post) {
                assertEquals(listOf<Byte>(1, 2, 3), request.body.toByteArray().toList())
                respond("""{"id": "i1", "width": 10, "height": 20, "blurhash": null}""", HttpStatusCode.Created, jsonHeaders)
            } else {
                respond("", HttpStatusCode.NoContent)
            }
        })

        assertEquals(UploadedImage("i1", 10, 20, null), api.upload(byteArrayOf(1, 2, 3), "my cat.jpg"))
        api.discard("i1")
        assertEquals(listOf("POST /api/post-images my%20cat.jpg", "DELETE /api/post-images/i1 null"), calls)
    }

    @Test
    fun voiceUploadsWaitForProcessing() = runTest {
        val calls = mutableListOf<String>()
        var polls = 0
        val api = VoicesApi(
            client { request ->
                calls += "${request.method.value} ${request.url.encodedPath} ${request.headers["Idempotency-Key"]}"
                val body = if (request.method == HttpMethod.Get && ++polls == 2) {
                    """{"token": "t", "url": "/api/voices/v.ogg", "durationMs": 3000, "bytes": 5, "kind": "voice"}"""
                } else {
                    """{"pending": true}"""
                }
                respond(body, HttpStatusCode.OK, jsonHeaders)
            },
            pollMs = 0,
        )

        val voice = api.uploadVoice(byteArrayOf(1), "audio/mp4", "job1")

        assertEquals(VoiceDraft("t", "/api/voices/v.ogg", 3000, 5, kind = "voice"), voice)
        assertEquals(
            listOf("POST /api/voices job1", "GET /api/voices/jobs/job1 null", "GET /api/voices/jobs/job1 null"),
            calls,
        )
    }

    @Test
    fun audioUploadsAreRecognizedByNameOrType() {
        assertTrue(VoicesApi.isAudioUpload("Song.MP3", null))
        assertTrue(VoicesApi.isAudioUpload(null, "audio/x-m4a"))
        assertTrue(!VoicesApi.isAudioUpload("photo.jpg", "image/jpeg"))
    }

    @Test
    fun voiceFailuresSurface() = runTest {
        val api = VoicesApi(client { respond("""{"error": "voice_too_short"}""", HttpStatusCode.BadRequest, jsonHeaders) })
        val failure = assertFailsWith<ApiError> { api.uploadVoice(byteArrayOf(1), "audio/mp4", "job1") }
        assertEquals("voice_too_short", failure.code)
    }

    @Test
    fun draftsAreSavedWithoutTheGifTokenAndReplacedById() = runTest {
        val calls = mutableListOf<String>()
        val draftJson = """
            {"id": "d1", "content": "Hi", "gif": {"url": "https://u", "previewUrl": "https://p", "title": "G", "token": "tok"},
             "poll": null, "song": null, "imageIds": [], "createdAt": "2026-01-01T00:00:00.000Z",
             "updatedAt": "2026-01-02T00:00:00.000Z", "expiresAt": "2026-03-01T00:00:00.000Z"}
        """.trimIndent()
        val api = DraftsApi(client { request ->
            calls += "${request.method.value} ${request.url.encodedPath} ${request.body.toByteArray().decodeToString()}"
            when (request.method) {
                HttpMethod.Get -> respond("""{"drafts": [$draftJson]}""", HttpStatusCode.OK, jsonHeaders)
                HttpMethod.Delete -> respond("", HttpStatusCode.NoContent)
                else -> respond(draftJson, HttpStatusCode.OK, jsonHeaders)
            }
        })

        val input = PostDraftInput("Hi", gif = DraftGif("https://u", "https://p", "G", token = "tok"))
        val saved = api.save(input)
        api.save(input.copy(content = "Hey", gif = null), id = "d1")
        val listed = api.list()
        api.delete("d1")

        assertEquals("tok", saved.gif?.token)
        assertEquals(listOf(saved), listed)
        assertEquals(
            listOf(
                """POST /api/drafts {"content":"Hi","gif":{"url":"https://u","previewUrl":"https://p","title":"G"}}""",
                """PUT /api/drafts/d1 {"content":"Hey"}""",
                "GET /api/drafts ",
                "DELETE /api/drafts/d1 ",
            ),
            calls,
        )
    }

    @Test
    fun draftsCountTheirDaysLeft() {
        val draft = PostDraft(
            id = "d1",
            createdAt = "2026-01-01T00:00:00Z",
            updatedAt = "2026-01-01T00:00:00Z",
            expiresAt = "2026-01-11T00:00:00Z",
        )
        val start = 1767225600000L // 2026-01-01T00:00:00Z
        assertEquals(10, draft.daysLeft(start))
        assertEquals(1, draft.daysLeft(start + 9 * 86_400_000L + 1))
        assertEquals(0, draft.daysLeft(start + 11 * 86_400_000L))
        assertTrue(draft.expiresSoon(start))
    }

    @Test
    fun songsAreSearchedAndSelected() = runTest {
        val calls = mutableListOf<String>()
        val api = SongsApi(client { request ->
            calls += "${request.method.value} ${request.url.encodedPath}?${request.url.encodedQuery}"
            val body = if (request.method == HttpMethod.Get) {
                """{"items": [{"id": 3, "title": "T", "artist": "A", "coverMd5": null, "hasPreview": true}], "nextIndex": 25}"""
            } else {
                """{"song": {"id": 3, "title": "T", "artist": "A", "deezerUrl": "https://deezer.com/track/3"}}"""
            }
            respond(body, HttpStatusCode.OK, jsonHeaders)
        })

        val page = api.search(" daft punk ", 0)
        val song = api.select(3)

        assertEquals(SongSearchPage(listOf(SongSearchItem(3, "T", "A", hasPreview = true)), 25), page)
        assertEquals(3, song.id)
        assertEquals(listOf("GET /api/songs/search?q=daft+punk&index=0", "POST /api/songs/3/select?"), calls)
    }

    @Test
    fun suggestionsAskForTopicsAndMentions() = runTest {
        val api = SuggestionsApi(client { request ->
            val body = when (request.url.encodedPath) {
                "/api/topics" -> {
                    assertEquals("kot", request.url.parameters["prefix"])
                    """{"topics": [{"name": "kotlin", "count": 12}]}"""
                }
                else -> {
                    assertEquals("an", request.url.parameters["q"])
                    """{"users": [{"id": "u1", "handle": "anna", "displayName": "Anna", "avatarUrl": null}]}"""
                }
            }
            respond(body, HttpStatusCode.OK, jsonHeaders)
        })

        assertEquals(listOf(TopicCount("kotlin", 12)), api.topics("kot"))
        assertEquals("anna", api.mentions("an").single().handle)
    }

    @Test
    fun gifItemsKeepTheirToken() {
        val item = HttpClientFactory.json.decodeFromString(
            GifPage.serializer(),
            """{"items": [{"id": "1", "title": "G", "previewUrl": "p", "url": "u", "token": "tok"}], "hasNext": false}""",
        ).items.single()
        assertEquals("tok", item.token)
        assertNull(item.width)
    }

    @Test
    fun peopleAreFoundThroughSearch() = runTest {
        val api = SuggestionsApi(client { request ->
            assertEquals("/api/search?type=users&q=An+na", request.url.encodedPathAndQuery.replace("%20", "+"))
            respond(
                """{"users": [{"id": "u1", "handle": "anna", "displayName": "Anna", "avatarUrl": null, "bio": "Hi", "followerCount": 2}],
                    "nextCursor": null}""",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        })
        assertEquals(listOf(FoundUser("u1", "anna", "Anna", bio = "Hi")), api.people("An na"))
    }

    @Test
    fun voiceChatsTellWhetherTheyAreOn() = runTest {
        val api = VoiceChatsApi(client { request ->
            assertEquals("/api/voice-chats", request.url.encodedPath)
            respond("""{"available": true}""", HttpStatusCode.OK, jsonHeaders)
        })
        assertEquals(true, api.available())
    }
}
