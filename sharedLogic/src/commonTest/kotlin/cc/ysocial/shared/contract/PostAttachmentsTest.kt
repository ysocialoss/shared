package cc.ysocial.shared.contract

import cc.ysocial.shared.network.HttpClientFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PostAttachmentsTest {

    private val author = """"author": {"id": "u1", "handle": "ytest", "displayName": "ytest", "avatarUrl": null}"""

    private fun post(fields: String): Post =
        HttpClientFactory.json.decodeFromString(Post.serializer(), """{"id": "p1", "createdAt": "2026-12-07T18:00:00.000Z", $author, $fields}""")

    @Test
    fun textOnlyPostsHaveNoAttachments() {
        val post = post(""""content": "Hi", "gif": null, "voice": null, "song": null, "poll": null, "quote": null,
            "voiceChat": null, "imageIds": [], "images": []""")
        assertEquals(emptyList(), post.images)
        assertNull(post.gif)
        assertNull(post.voice)
        assertNull(post.song)
        assertNull(post.poll)
        assertNull(post.quote)
        assertNull(post.voiceChat)
        assertNull(post.editedAtMillis)
    }

    @Test
    fun imagesKeepTheirOrderAndFillInMissingDetails() {
        val post = post(""""content": "", "imageIds": ["a", "b", "c"],
            "images": [{"id": "c", "width": 400, "height": 200, "blurhash": "LEHV6nWB2yk8"}, {"id": "a", "width": null, "height": null, "blurhash": null}, {"bad": 1}]""")
        assertEquals(listOf("a", "b", "c"), post.images.map { it.id })
        assertEquals(PostImage("b"), post.images[1])
        assertEquals(2f, post.images[2].aspectRatio)
        assertNull(post.images[0].aspectRatio)
    }

    @Test
    fun gifVoiceAndSongDecode() {
        val post = post(""""content": "", "gif": {"url": "https://static.klipy.com/a.gif", "title": "Cat"},
            "voice": {"key": "voices/x.ogg", "url": "/api/voices/x.ogg", "durationMs": 12000, "bytes": 3000,
              "waveform": [1, 2, 3], "kind": "audio", "name": "song.mp3", "bitrate": 96},
            "song": {"id": 3135556, "title": "Harder", "artist": "Daft Punk", "album": null, "coverMd5": "abc", "duration": 224,
              "explicit": false, "hasPreview": true, "deezerUrl": "https://www.deezer.com/track/3135556",
              "links": {"deezer": "https://www.deezer.com/track/3135556"}, "linksResolved": false, "linksPending": true}""")
        assertEquals(PostGif("https://static.klipy.com/a.gif", "Cat"), post.gif)
        val voice = assertNotNull(post.voice)
        assertTrue(voice.isAudioFile)
        assertEquals(12000, voice.durationMs)
        assertEquals(listOf(1, 2, 3), voice.waveform)
        val song = assertNotNull(post.song)
        assertEquals(3135556L, song.id)
        assertEquals(224, song.duration)
        assertTrue(song.linksPending)
        assertEquals(listOf(SongLink(SongService.Deezer, "https://www.deezer.com/track/3135556")), song.services)
    }

    @Test
    fun songServicesAreOrderedAndFiltered() {
        val song = PostSong(
            id = 1, title = "t", artist = "a", deezerUrl = "https://www.deezer.com/track/1",
            links = mapOf("deezer" to "https://d.example", "spotify" to "https://s.example", "mystery" to "https://m.example", "tidal" to "javascript:x"),
        )
        assertEquals(listOf(SongService.Spotify, SongService.Deezer), song.services.map { it.service })
    }

    @Test
    fun pollCountsVotes() {
        val poll = assertNotNull(post(""""content": "", "poll": {"title": "Tea?", "anonymous": true, "allowRevote": true, "selectedOption": 1,
            "options": [{"label": "Yes", "votes": 3}, {"label": "No", "votes": 1}]}""").poll)
        assertEquals(4, poll.totalVotes)
        assertEquals(0.75f, poll.share(poll.options[0]))
        assertEquals(1, poll.selectedOption)
        assertTrue(poll.anonymous)
    }

    @Test
    fun quotesAreAvailableOrNot() {
        val available = assertNotNull(post(""""content": "Look", "quote": {"state": "available", "post": {"id": "q1", "content": "Original",
            "gif": null, "song": null, "imageIds": ["i1"], "images": [], "createdAt": "2026-12-06T18:00:00.000Z", "editedAt": null,
            "parentId": null, "pollTitle": "Tea?", "isQuote": false, "mentions": [], $author}}""").quote)
        val quoted = assertNotNull(available.post)
        assertEquals("q1", quoted.id)
        assertEquals("Tea?", quoted.pollTitle)
        assertEquals(listOf(PostImage("i1")), quoted.images)

        val gone = assertNotNull(post(""""content": "Look", "quote": {"state": "unavailable"}""").quote)
        assertNull(gone.post)
    }

    @Test
    fun replyContextVoiceChatAndEdits() {
        val post = post(""""content": "Late night chat", "parentId": "p0", "editedAt": "2026-12-07T18:05:00.000Z",
            "replyTo": {"id": "p0", "handle": "moth", "displayName": "moh", "paint": null},
            "voiceChat": {"audience": "public", "hostId": "u1", "participantCount": 3, "startedAt": "2026-12-07T18:00:00.000Z", "endedAt": null},
            "mentions": [{"id": "u2", "handle": "moth", "username": "moth"}]""")
        assertEquals(ReplyTo("p0", "moth", "moh"), post.replyTo)
        assertTrue(assertNotNull(post.voiceChat).isLive)
        assertEquals(1796666700000L, post.editedAtMillis)
        assertEquals("moth", post.mentions.single().handle)
    }

    @Test
    fun aBrokenAttachmentIsDroppedNotThePost() {
        val post = post(""""content": "Still here", "gif": {"title": 5}, "voice": {"url": "/x"}, "poll": {"title": "No options"},
            "quote": {"state": "available", "post": {"id": "q1"}}, "replyTo": "p0", "mentions": [{"id": 1}]""")
        assertEquals("Still here", post.content)
        assertNull(post.gif)
        assertNull(post.voice)
        assertNull(post.poll)
        assertNull(assertNotNull(post.quote).post)
        assertNull(post.replyTo)
        assertFalse(post.mentions.isNotEmpty())
    }
}
