package cc.ysocial.shared.dm

import cc.ysocial.shared.network.HttpClientFactory
import cc.ysocial.shared.share.ShareLinks
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

class DmShareTest {
    private class MemoryStore : DmStore {
        val values = mutableMapOf<String, String>()
        override suspend fun get(key: String) = values[key]
        override suspend fun put(key: String, value: String) { values[key] = value }
        override suspend fun remove(key: String) { values.remove(key) }
    }

    private val me = "11111111-1111-4111-8111-111111111111"

    private fun peer(id: String) = """{"id":"$id","handle":"$id","displayName":"$id","avatarUrl":null}"""

    @Test
    fun recentContactsKeepsDirectChatsTheViewerCanWriteTo() = runTest {
        val conversations = listOf(
            """{"id":"c1","kind":"direct","peer":${peer("accepted")},"inviteStatus":"accepted"}""",
            """{"id":"c2","kind":"group","peer":${peer("group")},"inviteStatus":"accepted"}""",
            """{"id":"c3","kind":"direct","peer":${peer("asked")},"inviteStatus":"pending","invitedBy":"$me","requestSent":2}""",
            """{"id":"c4","kind":"direct","peer":${peer("full")},"inviteStatus":"pending","invitedBy":"$me","requestSent":3}""",
            """{"id":"c5","kind":"direct","peer":${peer("asksMe")},"inviteStatus":"pending","invitedBy":"other"}""",
            """{"id":"c6","kind":"direct","peer":${peer("declined")},"inviteStatus":"declined"}""",
            """{"id":"c7","kind":"direct","peer":${peer("second")},"inviteStatus":"accepted"}""",
        )
        val engine = MockEngine {
            respond("""{"conversations":[${conversations.joinToString(",")}]}""", HttpStatusCode.OK, headersOf("Content-Type", "application/json"))
        }
        val session = DmSession(DmApi(HttpClientFactory.create("https://api.example.com", engine)), DmTrust(MemoryStore()), me)
        val device = DmCrypto.generateDevice(me)

        assertEquals(listOf("accepted", "asked", "second"), session.recentContacts(device).map { it.handle })
        assertEquals(listOf("accepted", "asked"), session.recentContacts(device, limit = 2).map { it.handle })
        val loaded = session.conversations(device)
        assertEquals(listOf("accepted", "asked", "second"), DmSession.recentContacts(loaded, me).map { it.handle })
    }

    @Test
    fun shareLinksPointAtThePostAndProfilePages() {
        assertEquals("https://ysocial.cc/posts/p1", ShareLinks.post("https://ysocial.cc/", "p1"))
        assertEquals("https://ysocial.cc/@whz", ShareLinks.profile("https://ysocial.cc", "@whz"))
    }

    @Test
    fun recentGroupsKeepsTheOnesJoined() {
        val conversations = listOf(
            Conversation("g1", kind = "group", name = "Pals"),
            Conversation("c1"),
            Conversation("g2", kind = "group", inviteStatus = InviteStatus.Pending),
            Conversation("g3", kind = "group"),
        )
        assertEquals(listOf("g1", "g3"), DmSession.recentGroups(conversations).map { it.id })
        assertEquals(listOf("g1"), DmSession.recentGroups(conversations, limit = 1).map { it.id })
    }

    @Test
    fun aNoteGoesAboveTheSharedLink() {
        assertEquals("https://ysocial.cc/@whz", DmSession.shareText("https://ysocial.cc/@whz", "  "))
        assertEquals("Look\nhttps://ysocial.cc/@whz", DmSession.shareText("https://ysocial.cc/@whz", " Look "))
    }
}
