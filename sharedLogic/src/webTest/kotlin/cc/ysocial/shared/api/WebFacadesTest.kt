package cc.ysocial.shared.api

import cc.ysocial.shared.composer.PostComposerJs
import cc.ysocial.shared.dm.DmClientJs
import cc.ysocial.shared.dm.DmPayload
import cc.ysocial.shared.dm.MessageFile
import cc.ysocial.shared.dm.MessagePoll
import cc.ysocial.shared.dm.payloadFromPlain
import cc.ysocial.shared.dm.payloadToPlain
import cc.ysocial.shared.media.BlurhashJs
import cc.ysocial.shared.media.MediaUrlJs
import cc.ysocial.shared.text.PostTextJs
import kotlin.js.Promise
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.await
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest

/** The facades for the feed, posts, profiles, composer, text, media and DMs hand out the documented plain shapes. */
class WebFacadesTest {

    private fun json(text: String): dynamic = JSON.parse(text)

    private fun post(id: String, extra: String = "") =
        """{"id":"$id","author":{"id":"u1","handle":"ytest","displayName":"Y","avatarUrl":null},
            "content":"","createdAt":"2026-12-07T13:42:38.408Z"$extra}"""

    @Test
    fun liveEventsAreTaggedObjects() {
        val post = liveEventToPlain(LiveEvent.NewPost("p1", null, "u1", reposted = true))
        assertEquals("post", post.type)
        assertEquals("p1", post.id)
        assertNull(post.parentId)
        assertEquals(true, post.reposted)
        assertEquals("a,b", liveEventToPlain(LiveEvent.Changed(listOf("a", "b"))).ids.join(",") as String)
        assertEquals("""{"type":"resync"}""", JSON.stringify(liveEventToPlain(LiveEvent.Resync)))
        assertEquals("disconnected", liveEventToPlain(LiveEvent.Disconnected(RuntimeException())).type)
    }

    @Test
    fun watchDeliversItemsAndReportsFailures() = runTest {
        val seen = mutableListOf<String>()
        val done = CompletableDeferred<Unit>()
        val failure = CompletableDeferred<Throwable>()
        MainScope().watch(flowOf("a", "skip", "b"), { seen += it as String; if (it == "b") done.complete(Unit) }, null) {
            if (it == "skip") null else it
        }
        MainScope().watch(flow<String> { throw IllegalStateException("boom") }, {}, { failure.complete(it) }) { it }
        done.await()
        assertEquals(listOf("a", "b"), seen)
        assertEquals("boom", failure.await().message)
    }

    @Test
    fun stoppingAWatchCancelsItsCollection() = runTest {
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val stop = MainScope().watch(
            flow<String> {
                started.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    stopped.complete(Unit)
                }
            },
            {},
            { error("not a failure") },
        ) { it }
        started.await()
        stop()
        stopped.await()
    }

    @Test
    fun postTextIsATaggedTree() {
        val blocks = PostTextJs.parse(
            "**hi** @ytest #Kotlin see example.com/x",
            json("""[{"id":"u1","handle":"ytest","username":"ytest"}]"""),
            arrayOf("kotlin"),
            arrayOf("ysocial.cc"),
        )
        assertEquals(1, blocks.size)
        val inlines = blocks[0].inlines
        assertEquals("paragraph", blocks[0].type)
        assertEquals("strong", inlines[0].type)
        assertEquals("hi", inlines[0].children[0].text)
        val types = (0 until (inlines.length as Int)).map { inlines[it].type as String }
        assertEquals(listOf("strong", "text", "mention", "text", "topic", "text", "link"), types)
        assertEquals("ytest", inlines[2].handle)
        assertEquals("kotlin", inlines[4].topic)
        assertEquals("https://example.com/x", inlines[6].href)
        assertEquals("external", inlines[6].target.type)
    }

    @Test
    fun ownLinksAndEmbeds() {
        val postId = "0f8fad5b-d9cb-469f-a165-70867728950e"
        val embed = PostTextJs.firstEmbed("look https://ysocial.cc/posts/$postId", arrayOf("ysocial.cc"))
        assertEquals("post", embed.target.type)
        assertEquals(postId, embed.target.postId)
        assertNull(PostTextJs.firstEmbed("no links", arrayOf("ysocial.cc")))
        assertEquals(true, PostTextJs.hasWebsiteLinks("example.com", arrayOf("ysocial.cc")))
    }

    @Test
    fun composerRulesTakePlainState() {
        assertEquals(true, PostComposerJs.canPublish(json("""{"text":"hello"}""")))
        assertEquals(false, PostComposerJs.canPublish(json("""{"text":"  "}""")))
        assertEquals(true, PostComposerJs.canPublish(json("""{"text":"","imageCount":1}""")))
        assertEquals(false, PostComposerJs.canPublish(json("""{"text":"hi","imagesBusy":true}""")))
        assertEquals(false, PostComposerJs.canSaveDraft(json("""{"text":"hi","hasVoice":true}""")))
        assertEquals(false, PostComposerJs.canPublish(json("""{"text":"","poll":{"title":"","options":["",""]}}""")))

        assertNull(PostComposerJs.pollInput(PostComposerJs.emptyPoll()))
        val poll = PostComposerJs.pollInput(json("""{"title":" Q ","options":["a ","b"]}"""))
        assertEquals("""{"title":"Q","options":["a","b"],"anonymous":false}""", JSON.stringify(poll))
        assertEquals(listOf(2), PostComposerJs.duplicateOptions(arrayOf("a", "b", "A ")).toList())
        assertEquals(2, PostComposerJs.textLength(" 😀a "))
    }

    @Test
    fun composerCompletesTopicsAndMentions() {
        val text = "about #kot"
        val topic = PostComposerJs.topicAt(text, text.length)
        assertEquals("kot", topic.prefix)
        val done = PostComposerJs.completeTopic(text, topic, "kotlin")
        assertEquals("about #kotlin ", done.text)
        assertEquals(14, done.caret)

        val mention = PostComposerJs.mentionAt("hi @yt", 6)
        assertEquals("yt", mention.query)
        assertEquals("hi @ytest ", PostComposerJs.completeMention("hi @yt", mention, "ytest").text)
        assertNull(PostComposerJs.mentionAt("mail@x", 6))

        val limited = PostComposerJs.limitBlankLines("a\n\n\n\nb", null)
        assertEquals("a\n\n\nb", limited.text)
        assertEquals(5, limited.caret)
    }

    @Test
    fun profilePagesGrowByTab() {
        val page = json(
            """{"profile":{"id":"u1","handle":"ytest","displayName":"Y","createdAt":"2026-11-01T10:00:00.000Z","followerCount":1},
                "posts":[${post("p1")}],"nextCursors":{"posts":"c1","replies":null,"reposts":null}}""",
        )
        assertEquals("c1", ProfilesJs.nextCursor(page, "posts"))
        val grown = ProfilesJs.plus(page, "posts", json("""{"posts":[${post("p1")},${post("p2")}],"nextCursor":null}"""))
        assertEquals(2, grown.posts.length)
        assertEquals("p2", grown.posts[1].id)
        assertNull(ProfilesJs.nextCursor(grown, "posts"))

        val fresh = json(JSON.stringify(page).replace("\"followerCount\":1", "\"followerCount\":2"))
        fresh.posts = js("[]")
        val header = ProfilesJs.withHeaderOf(grown, fresh)
        assertEquals(2, header.profile.followerCount)
        assertEquals(2, header.posts.length)
        assertFailsWith<IllegalArgumentException> { ProfilesJs.nextCursor(page, "likes") }
    }

    @Test
    fun postImagesAndSongServices() {
        val images = PostsJs.images(json(post("p", ""","imageIds":["a","b"],"images":[{"id":"b","width":4,"height":2,"blurhash":null}]""")))
        assertEquals("a", images[0].id)
        assertNull(images[0].width)
        assertEquals(4, images[1].width)

        val services = PostsJs.songServices(
            json(
                """{"id":1,"title":"T","artist":"A","deezerUrl":"https://deezer.com/1",
                    "links":{"deezer":"https://deezer.com/1","spotify":"https://open.spotify.com/x","unknown":"https://u","tidal":"http://t"}}""",
            ),
        )
        assertEquals(listOf("spotify", "deezer"), services.map { it.id as String })
        assertEquals("Spotify", services[0].name)
    }

    @Test
    fun draftExpiry() {
        val draft = json("""{"id":"d","createdAt":"2026-12-01T00:00:00Z","updatedAt":"2026-12-01T00:00:00Z","expiresAt":"2026-12-11T00:00:00Z"}""")
        val now = js("Date.parse('2026-12-09T12:00:00Z')") as Double
        assertEquals(2, DraftsApiJs.daysLeft(draft, now))
        assertEquals(true, DraftsApiJs.expiresSoon(draft, now))
    }

    @Test
    fun blurhashIsRgbaForImageData() {
        val pixels = BlurhashJs.decode("LEHV6nWB2yk8pyo0adR*.7kCMdnj", 4, 3)
        assertEquals("Uint8ClampedArray", pixels.constructor.name)
        assertEquals(48, pixels.length)
        assertEquals(255, pixels[3])
        assertNull(BlurhashJs.decode("nope", 4, 3))
    }

    @Test
    fun mediaUrlsAreRootRelative() {
        assertEquals("/api/post-images/a%20b", MediaUrlJs.postImage("a b"))
        assertEquals("/api/songs/covers/abc?size=120", MediaUrlJs.songCover("abc", 100))
        assertEquals("/api/songs/7/preview", MediaUrlJs.songPreview(7.0))
        assertEquals("/api/avatars/x", MediaUrlJs.resolve("/api/avatars/x"))
        assertNull(MediaUrlJs.resolve("javascript:alert(1)"))
        assertTrue((MediaUrlJs.gif("https://static.klipy.com/a.gif") as String).startsWith("/api/gifs/media?u="))
    }

    @Test
    fun bytesFromTypedArraysAndBlobs() = runTest {
        val view: dynamic = js("new Uint8Array([9, 1, 2, 3, 9]).subarray(1, 4)")
        assertEquals(listOf<Byte>(1, 2, 3), bytesOf(view).toList())
        val blob: dynamic = js("new Blob([new Uint8Array([200, 7])])")
        assertEquals(listOf<Byte>(-56, 7), bytesOf(blob).toList())
        assertEquals("200,7", uint8Array(bytesOf(blob)).join(",") as String)
        assertFailsWith<IllegalArgumentException> { bytesOf("text") }
    }

    @Test
    fun dmPayloadsRoundTrip() {
        val payload = DmPayload(
            text = "",
            poll = MessagePoll("Lunch?", listOf("Yes", "No")),
            file = MessageFile("0f8fad5b-d9cb-469f-a165-70867728950e", "k", "iv", "image/png", "a.png", 12, 4, 3, null),
        )
        val plain = payloadToPlain(payload)
        assertEquals("Lunch?", plain.poll.title)
        assertNull(plain.gif)
        assertEquals(12, plain.file.size)
        assertEquals(payload, payloadFromPlain(plain))
        assertEquals("Photo", DmClientJs.summary(plain))
        assertEquals(false, DmClientJs.hasContent(json("""{"text":" "}""")))
    }

    @Test
    fun dmClientNeedsItsDeviceFirst() = runTest {
        val store: dynamic = js("({ get: function() { return null }, put: function() {}, remove: function() {} })")
        val client = DmClientJs.create("u1", store)
        val failure = runCatching { client.conversations().unsafeCast<Promise<dynamic>>().await() }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
    }

    @Test
    fun aDisposedDmClientRejectsAndStopsWatching() = runTest {
        val store: dynamic = js("({ get: function() { return null }, put: function() {}, remove: function() {} })")
        val client = DmClientJs.create("u1", store)
        client.dispose()
        val failure = runCatching { client.devices().unsafeCast<Promise<dynamic>>().await() }.exceptionOrNull()
        assertEquals("This DmClient is closed", failure?.message)
        client.watch({ error("no events after close") })()
    }

    @Test
    fun missingPlainObjectsFailClearly() {
        assertFailsWith<IllegalArgumentException> { DmClientJs.summary(js("undefined")) }
        assertFailsWith<IllegalArgumentException> { PostsJs.images(null) }
    }
    @Test
    fun changelogHelpersUsePlainObjects() {
        val entry = { id: String, category: String, body: String ->
            """{"id":"$id","category":"$category","title":"T $id","body":"$body","app":"web"}"""
        }
        val page = json(
            """{"upcoming":[],"nextCursor":"2026-11-01T00:00:00.000Z","releases":[
                {"id":"r2","tag":"b","createdAt":"2026-12-05T00:00:00.000Z",
                 "entries":[${entry("e1", "fixed", "")},${entry("e2", "new", "One\\nTwo")}]},
                {"id":"r1","tag":"a","createdAt":"2026-11-27T00:00:00.000Z","entries":[${entry("e3", "improved", "")}]}]}""",
        )
        assertEquals("new,improved,fixed,removed,technical", ChangelogJs.categories().joinToString(","))
        assertEquals(listOf("r2"), ChangelogJs.whatsNewSince(page, null).map { it.id as String })
        val r1: Double = js("Date.parse('2026-11-27T00:00:00.000Z')")
        assertEquals(listOf("r2", "r1"), ChangelogJs.whatsNewSince(page, r1 - 1).map { it.id as String })
        assertEquals(js("Date.parse('2026-12-05T00:00:00.000Z')") as Double, ChangelogJs.newestAt(page))
        val groups = ChangelogJs.groups(page.releases[0])
        assertEquals(listOf("new", "fixed"), groups.map { it.category as String })
        assertEquals("One,Two", ChangelogJs.points(groups[0].entries[0]).joinToString(","))
        val older = json("""{"releases":[${JSON.stringify(page.releases[1])}],"nextCursor":null}""")
        val merged = ChangelogJs.plus(page, older)
        assertEquals(2, merged.releases.length as Int)
        assertNull(merged.nextCursor)
    }
}
