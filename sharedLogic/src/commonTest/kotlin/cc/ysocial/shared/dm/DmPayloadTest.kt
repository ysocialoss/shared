package cc.ysocial.shared.dm

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DmPayloadTest {
    private val id = "44444444-4444-4444-8444-444444444444"

    @Test
    fun plainTextIsKept() = assertEquals(DmPayload("hi"), DmPayload.decode("hi"))

    @Test
    fun plainTextEncodesWithoutTheMarker() = assertEquals("hi", DmPayload("hi").encode())

    @Test
    fun repliesRoundTrip() = assertEquals(DmPayload("yes", id), DmPayload.decode(DmPayload("yes", id).encode()))

    @Test
    fun everyPartRoundTrips() {
        val payload = DmPayload(
            text = "look",
            replyTo = id,
            gif = MessageGif("https://static.klipy.com/a.gif", "https://static.klipy.com/a.webp", "Cat", 200, 100),
            poll = MessagePoll("Lunch?", listOf("Pizza", "Sushi")),
            voice = MessageVoice(id, "k", "i", "audio/mp4", 4.5, listOf(0.1, 0.9)),
            file = MessageFile(id, "k", "i", "image/webp", "cat.webp", 1234, 640, 480, "LEHV6nWB2yk8"),
        )
        assertEquals(payload, DmPayload.decode(payload.encode()))
    }

    @Test
    fun readsWhatTheWebWrites() {
        val raw = "\u0001{\"t\":\"\",\"p\":{\"title\":\"Lunch?\",\"options\":[\"Pizza\",\"Sushi\"]}}"
        assertEquals(MessagePoll("Lunch?", listOf("Pizza", "Sushi")), DmPayload.decode(raw).poll)
    }

    @Test
    fun invalidPartsAreDropped() {
        // One poll option, an http GIF, a file name with a path, a file too big.
        val payload = DmPayload.decode(
            "\u0001{\"t\":\"x\",\"p\":{\"title\":\"a\",\"options\":[\"b\"]},\"g\":{\"url\":\"http://a\",\"title\":\"t\"}," +
                "\"f\":{\"id\":\"$id\",\"key\":\"k\",\"iv\":\"i\",\"mime\":\"text/plain\",\"name\":\"../../etc/passwd\",\"size\":5}}",
        )
        assertEquals("x", payload.text)
        assertNull(payload.poll)
        assertNull(payload.gif)
        assertEquals("passwd", payload.file?.name)
        assertNull(DmPayload.decode("\u0001{\"f\":{\"id\":\"$id\",\"key\":\"k\",\"iv\":\"i\",\"mime\":\"a/b\",\"name\":\"n\",\"size\":99999999999}}").file)
    }

    @Test
    fun brokenMarkedTextShowsAsText() = assertEquals(DmPayload("{oops"), DmPayload.decode("\u0001{oops"))
}
