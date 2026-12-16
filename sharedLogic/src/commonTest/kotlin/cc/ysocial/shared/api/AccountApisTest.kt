package cc.ysocial.shared.api

import cc.ysocial.shared.contract.BannerCrop
import cc.ysocial.shared.network.ApiError
import cc.ysocial.shared.network.HttpClientFactory
import cc.ysocial.shared.network.RetryPolicy
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** Search, profile editing, settings and voice chats: what's sent and how answers are read. */
class AccountApisTest {

    private val requests = mutableListOf<String>()
    private val bodies = mutableListOf<String>()
    private val types = mutableListOf<String?>()

    private fun client(answer: String = "", status: HttpStatusCode = HttpStatusCode.OK, vararg headers: Pair<String, String>): HttpClient =
        HttpClientFactory.create(
            "https://api.example.com",
            MockEngine { request ->
                requests += "${request.method.value} ${request.url.encodedPathAndQuery}"
                bodies += request.body.toByteArray().decodeToString()
                types += request.body.contentType?.toString()
                val all = mapOf(HttpHeaders.ContentType to "application/json") + headers
                respond(answer, status, headersOf(*all.map { it.key to listOf(it.value) }.toTypedArray()))
            },
            RetryPolicy(baseDelayMs = 0),
        )

    @Test
    fun searchesPeopleTopicsAndPosts() = runTest {
        val api = SearchApi(
            client(
                """{"users": [{"id": "u1", "handle": "kit", "displayName": "Kit", "avatarUrl": null, "paint": null, "bio": "Hi", "followerCount": 3}],
                   "topics": [{"name": "cats", "count": 4}], "moreUsers": true, "moreTopics": false, "nextCursor": "n", "posts": []}""",
            ),
        )
        val found = api.overview("kit")
        assertEquals(3, found.users.single().followerCount)
        assertEquals(TopicCount("cats", 4), found.topics.single())
        assertTrue(found.moreUsers)
        assertEquals("n", api.users("kit", "c").nextCursor)
        api.topics("cats")
        api.posts("a b", PostSearchFilters(from = "2026-12-01T00:00:00Z", user = "kit", oldestFirst = true), "c")
        api.posts(null, PostSearchFilters(to = "2026-12-02T00:00:00Z"))
        assertEquals(
            listOf(
                "GET /api/search?q=kit",
                "GET /api/search?type=users&q=kit&cursor=c",
                "GET /api/search?type=topics&q=cats",
                "GET /api/posts?q=a+b&from=2026-12-01T00%3A00%3A00Z&user=kit&sort=oldest&cursor=c",
                "GET /api/posts?to=2026-12-02T00%3A00%3A00Z",
            ),
            requests,
        )
    }

    @Test
    fun knowsWhatCanBeSearched() {
        assertTrue(SearchApi.isSearchable("@ab"))
        assertTrue(SearchApi.isSearchable("  #c_"))
        assertFalse(SearchApi.isSearchable("@a"))
        assertFalse(SearchApi.isSearchable("!!"))
        assertEquals("two words", SearchApi.term(" #two   words "))
    }

    @Test
    fun sendsOnlyChangedProfileFields() = runTest {
        val before = ProfileDetails("kit", "Kit", "Hi", "they/them")
        val saved = AccountApi(client("""{"handle": "kit", "displayName": "Kit", "bio": "", "pronouns": "they/them"}"""))
            .updateProfile(before, before.copy(bio = ""))
        assertEquals("", saved.bio)
        assertEquals("""{"bio":""}""", bodies.single())
        assertEquals("PATCH /api/profiles/me", requests.single())
    }

    @Test
    fun uploadsPictures() = runTest {
        val api = AccountApi(client("""{"avatarUrl": "/api/avatars/a.png", "bannerUrl": "/api/banners/b.png"}"""))
        assertEquals("/api/avatars/a.png", api.uploadAvatar(byteArrayOf(1)))
        assertEquals("/api/banners/b.png", api.uploadBanner(byteArrayOf(1), "image/gif", BannerCrop(0.0, 0.25, 1.0, 0.5)))
        assertEquals(listOf<String?>("image/png", "image/gif"), types)
        assertEquals("PUT /api/avatars/me", requests.first())
        assertTrue(requests.last().startsWith("PUT /api/banners/me?crop=%7B%22x%22%3A0"), requests.last())
        api.setBannerGif("token", BannerCrop(0.0, 0.0, 1.0, 1.0))
        assertTrue(bodies.last().startsWith("""{"token":"token","crop":{"""))
    }

    @Test
    fun suggestsPronouns() {
        val suggestions = PronounSuggestions(mapOf("de" to listOf("sie/ihr"), "en" to listOf("she/her", "they/them")), listOf("any"))
        assertEquals(listOf("sie/ihr", "any"), suggestions.matching("", "de"))
        assertEquals(listOf("they/them"), suggestions.matching("TH", "de"))
    }

    @Test
    fun exportsAndDeletes() = runTest {
        val file = AccountApi(client("zip", HttpStatusCode.OK, HttpHeaders.ContentDisposition to "attachment; filename=\"kit.zip\"")).exportData()
        assertEquals("kit.zip", file.fileName)
        assertEquals("zip", file.bytes.decodeToString())
        AccountApi(client("", HttpStatusCode.NoContent)).deleteAccount("kit")
        assertEquals("""{"handle":"kit"}""", bodies.last())
        val limited = AccountApi(client("""{"error": "export_rate_limited"}""", HttpStatusCode.TooManyRequests))
        assertEquals("export_rate_limited", assertFailsWith<ApiError> { limited.exportData() }.code)
    }

    @Test
    fun readsInvites() = runTest {
        val list = InvitesApi(
            client(
                """{"allowance": 5, "used": 2, "remaining": 3, "invites": [{"id": "i1", "code": "abc", "createdAt": "2026-12-01T00:00:00.000Z",
                   "expiresAt": "2026-12-31T00:00:00.000Z", "redeemedAt": null, "status": "open", "redeemedBy": null}]}""",
            ),
        ).list()
        assertEquals(3, list.remaining)
        assertTrue(list.invites.single().isOpen)
        assertNull(list.invites.single().redeemedAtMillis)
    }

    @Test
    fun linksAccountsAndDomains() = runTest {
        val providers = LinkedAccountsApi(
            client(
                """{"providers": [{"provider": "discord", "configured": true, "connection": {"provider": "discord", "username": "kit",
                   "displayName": "Kit", "profileUrl": "https://discord.com/users/1", "displayOnProfile": false}},
                   {"provider": "myspace", "configured": true, "connection": null}]}""",
            ),
        ).providers()
        assertEquals(ConnectionProvider.Discord, providers.single().provider)
        assertEquals(false, providers.single().connection?.displayOnProfile)

        val api = LinkedAccountsApi(client("""{"url": "https://example.com/login"}"""))
        assertEquals("https://example.com/login", api.connect(ConnectionProvider.AppleMusic))
        assertEquals("POST /api/connections/apple_music/connect", requests.last())
        assertEquals("""{"returnTo":"settings"}""", bodies.last())
        assertFailsWith<ApiError> { LinkedAccountsApi(client("""{"url": "javascript:1"}""")).connectGithub() }

        val domain = """{"id": "d1", "domain": "kit.dev", "verified": false, "displayOnProfile": true,
            "record": {"type": "TXT", "host": "_y", "name": "_y.kit.dev", "value": "v"}}"""
        assertEquals("_y", LinkedAccountsApi(client("""{"domain": $domain}""")).addDomain("kit.dev").record?.host)
    }

    @Test
    fun changesNotificationSettings() = runTest {
        val api = NotificationSettingsApi(client("""{"mutedKinds": ["friends_repost", "dm_message", "new_kind"]}"""))
        assertEquals(setOf(NotificationSetting.FriendsRepost, NotificationSetting.Message), api.setEnabled(NotificationSetting.Message, false))
        assertEquals("""{"kind":"dm_message","enabled":false}""", bodies.last())
        NotificationSettingsApi(client("", HttpStatusCode.NoContent)).run {
            setContentHidden(true)
            subscribe(PushSubscription("https://push.example.com/1", PushKeys("p", "a")))
            unsubscribe("https://push.example.com/1")
        }
        assertEquals("""{"hideContent":true}""", bodies[1])
        assertEquals("""{"endpoint":"https://push.example.com/1","keys":{"p256dh":"p","auth":"a"}}""", bodies[2])
        assertEquals("DELETE /api/notifications/push", requests.last())
    }

    @Test
    fun joinsVoiceChats() = runTest {
        val api = VoiceChatsApi(client("""{"url": "wss://live.example.com", "token": "t", "expiresAt": "x", "votes": 1, "needed": 2, "kicked": false}"""))
        assertEquals(VoiceChatTicket("wss://live.example.com", "t"), api.join("p1"))
        assertEquals("{}", bodies.last())
        assertEquals(2, api.voteToKick("p1", "u1", true).needed)
        assertEquals(listOf("POST /api/voice-chats/p1/token", "POST /api/voice-chats/p1/kick-vote/u1"), requests)
    }

    @Test
    fun changesFeedPreferences() = runTest {
        val api = FeedApi(client("""{"personalize": false, "chosen": true, "cleared": 12}"""))
        assertFalse(api.setPersonalized(false))
        assertEquals("""{"personalize":false}""", bodies.single())
        assertEquals(12, api.clearActivity())
    }

    @Test
    fun continuesFollowingFromAPostAndListsTrendingTopics() = runTest {
        val page = FeedApi(
            client(
                """{"posts": [{"id": "p1", "createdAt": "2026-12-01T00:00:00Z", "author": {"id": "u", "handle": "kit", "displayName": "Kit", "avatarUrl": null},
                   "selfReply": {"id": "p2", "createdAt": "2026-12-01T00:01:00Z", "author": {"id": "u", "handle": "kit", "displayName": "Kit", "avatarUrl": null}}}]}""",
            ),
        ).following(anchor = "p1")
        assertEquals("p2", page.posts.single().selfReply?.id)
        val trending = FeedApi(client("""{"topics": [{"name": "cats", "count": 4}], "windowHours": 24}""")).trendingTopics()
        assertEquals(listOf(TopicCount("cats", 4)), trending)
        assertEquals(listOf("GET /api/feed/following?anchor=p1", "GET /api/topics"), requests)
    }

    @Test
    fun sendsWhatWasSeen() = runTest {
        FeedApi(client()).sendEvents(
            "s",
            listOf(FeedEvent(FeedEventType.Dwell, "p1", FeedSurface.Latest, 2, 7, 900, at = "2026-12-01T00:00:00Z")),
        )
        assertEquals(
            """{"sessionId":"s","client":"mobile","events":[{"type":"dwell","postId":"p1","surface":"latest","position":2,"seq":7,"value":900,"at":"2026-12-01T00:00:00Z"}]}""",
            bodies.single(),
        )
        assertEquals("following 3 -", FeedContext(FeedSurface.Following, 3).header)
        assertEquals("thread - -", FeedContext(FeedSurface.Thread).header)
    }
}
