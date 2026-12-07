package cc.ysocial.shared.dm

import cc.ysocial.shared.network.HttpClientFactory
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class DmApiTest {
    @Test
    fun signsTheExactPathQueryAndBindingTheServerChecks() = runTest {
        val device = DmCrypto.generateDevice("55555555-5555-4555-8555-555555555555")
        val seen = mutableListOf<Pair<String, Boolean>>()
        val engine = MockEngine { request ->
            val path = request.url.encodedPathAndQuery
            val binding = when {
                path.endsWith("/read") -> "[\"m1\",\"m2\"]"
                request.method.value == "POST" && path == "/api/dms/conversations" -> "ytest"
                else -> ""
            }
            val transcript = DmCrypto.transcript(
                "ysocial.dm.access", 1, device.userId, device.id, request.method.value, path, binding, request.headers["x-dm-time"]!!,
            )
            seen += path to DmCrypto.verify(device, transcript, request.headers["x-dm-signature"]!!)
            if (path == "/api/dms/conversations") assertEquals("""{"handle":"ytest","deviceId":"${device.id}"}""", (request.body as TextContent).text)
            val body = when {
                path.startsWith("/api/dms/conversations?") -> """{"conversations":[]}"""
                path == "/api/dms/conversations" -> """{"id":"c1","peerId":"p1"}"""
                else -> ""
            }
            respond(body, if (body.isEmpty()) HttpStatusCode.NoContent else HttpStatusCode.OK, headersOf("Content-Type", "application/json"))
        }
        val api = DmApi(HttpClientFactory.create("https://api.example.com", engine), clock = { 1_800_000_000_000 })
        api.conversations(device)
        assertEquals("c1" to "p1", api.open("@YTest ", device))
        api.read("c1", device, listOf("m1", "m2"))
        assertEquals(
            listOf("/api/dms/conversations?device=${device.id}", "/api/dms/conversations", "/api/dms/conversations/c1/read"),
            seen.map { it.first },
        )
        assertTrue(seen.all { it.second })
    }
}
