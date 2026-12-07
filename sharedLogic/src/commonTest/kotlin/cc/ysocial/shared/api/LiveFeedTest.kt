package cc.ysocial.shared.api

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.serialization.json.jsonPrimitive

/** The streams themselves are checked against the API: Ktor's MockEngine can't serve SSE or WebSockets. */
class LiveFeedTest {

    @Test
    fun parsesTheServersEvents() {
        assertEquals(
            LiveEvent.NewPost("p1", null, "u1", reposted = false),
            parseLiveEvent("post", """{"id":"p1","parentId":null,"authorId":"u1","topics":[]}"""),
        )
        assertEquals(
            LiveEvent.NewPost("p2", "p1", "u2", reposted = true),
            parseLiveEvent("post", """{"id":"p2","parentId":"p1","authorId":"u2","topics":["x"],"reposted":true}"""),
        )
        assertEquals(LiveEvent.Changed(listOf("a", "b")), parseLiveEvent("change", """{"ids":["a","b"]}"""))
        assertEquals(LiveEvent.Resync, parseLiveEvent("resync", "{}"))
        assertEquals(LiveEvent.Account, parseLiveEvent("account", "{}"))
        assertEquals(LiveEvent.Approval, parseLiveEvent("approval", "{}"))
        assertNull(parseLiveEvent("post", "not json"))
        assertNull(parseLiveEvent("future", "{}"))
    }

    @Test
    fun parsesDmFrames() {
        assertEquals(DmEvent.Ready, parseDmFrame("""{"type":"ready"}"""))
        val event = parseDmFrame("""{"type":"typing","id":"c1","userId":"u1"}""") as DmEvent.Event
        assertEquals("typing", event.type)
        assertEquals("u1", event.payload.getValue("userId").jsonPrimitive.content)
        assertNull(parseDmFrame("not json"))
        assertNull(parseDmFrame("""{"id":"c1"}"""))
        assertNull(parseDmFrame("""["ready"]"""))
    }
}
