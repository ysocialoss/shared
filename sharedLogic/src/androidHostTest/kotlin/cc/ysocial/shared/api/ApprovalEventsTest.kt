package cc.ysocial.shared.api

import cc.ysocial.shared.network.ApiError
import cc.ysocial.shared.network.HttpClientFactory
import cc.ysocial.shared.network.ReconnectPolicy
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * `AuthApi.approvalEvents` against a local HTTP server: Ktor's MockEngine can't serve SSE, so
 * these run on the JVM with OkHttp, the engine Android uses.
 */
class ApprovalEventsTest {

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val paths = CopyOnWriteArrayList<String>()

    @AfterTest
    fun stop() = server.stop(0)

    /** Answers the n-th request with the n-th of [responses], the last one from then on. */
    private fun serve(vararg responses: (HttpExchange) -> Unit): AuthApi {
        val count = AtomicInteger()
        server.createContext("/") { exchange ->
            paths += exchange.requestURI.path
            exchange.use { responses[minOf(count.getAndIncrement(), responses.lastIndex)](it) }
        }
        server.start()
        return AuthApi(
            HttpClientFactory.create("http://127.0.0.1:${server.address.port}"),
            reconnect = ReconnectPolicy(baseDelayMs = 1, maxDelayMs = 1),
        )
    }

    private fun error(status: Int, code: String): (HttpExchange) -> Unit = { exchange ->
        val body = """{"error":"$code"}""".toByteArray()
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(status, body.size.toLong())
        exchange.responseBody.write(body)
    }

    /** Sends [frames] as an event stream, then ends it, as when the server restarts. */
    private fun stream(frames: String): (HttpExchange) -> Unit = { exchange ->
        exchange.responseHeaders.add("Content-Type", "text/event-stream")
        exchange.sendResponseHeaders(200, 0)
        exchange.responseBody.write(frames.toByteArray())
    }

    private fun collect(api: AuthApi): Pair<List<LiveEvent>, ApiError> = runBlocking {
        val events = mutableListOf<LiveEvent>()
        val error = assertFailsWith<ApiError> {
            withTimeout(10_000) { api.approvalEvents().collect { events += it } }
        }
        events to error
    }

    private fun LiveEvent.status() = assertIs<LiveEvent.Disconnected>(this).cause?.apiError()?.status

    @Test
    fun deliversApprovalAndReconnectsUntilSignedOut() {
        val api = serve(
            stream("retry: 3000\n\n: ping\n\nevent: approval\ndata: {}\n\nevent: account\ndata: {}\n\n"),
            stream("event: resync\ndata: {}\n\n"),
            error(401, "sign_in_required"),
        )

        val (events, error) = collect(api)

        assertEquals(401, error.status)
        assertEquals(List(3) { "/auth/approval/live" }, paths)
        assertEquals(
            listOf(LiveEvent.Connected, LiveEvent.Approval, LiveEvent.Account),
            events.subList(0, 3),
        )
        assertIs<LiveEvent.Disconnected>(events[3])
        // After a reconnect the stream reports a Resync of its own, then the server's.
        assertEquals(
            listOf(LiveEvent.Connected, LiveEvent.Resync, LiveEvent.Resync),
            events.subList(4, 7),
        )
        assertIs<LiveEvent.Disconnected>(events[7])
        assertEquals(401, events[8].status())
        assertEquals(9, events.size)
    }

    @Test
    fun stopsBeforeOnboarding() {
        val (events, error) = collect(serve(error(403, "onboarding_required")))

        assertEquals(403, error.status)
        assertEquals(listOf(403), events.map { it.status() })
    }

    @Test
    fun reconnectsWhileTheServerIsBusy() {
        val busy = error(503, "live_unavailable")
        val (events, _) = collect(serve(busy, busy, error(401, "sign_in_required")))

        assertEquals(listOf(503, 503, 401), events.map { it.status() })
    }
}
