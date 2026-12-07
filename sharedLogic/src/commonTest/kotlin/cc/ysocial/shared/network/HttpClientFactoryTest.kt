package cc.ysocial.shared.network

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest

class HttpClientFactoryTest {

    @Test
    fun timeoutBecomesRequestTimeout() = runTest {
        val client = HttpClientFactory.create(
            "https://api.example.com",
            MockEngine { awaitCancellation() },
        )

        val error = assertFailsWith<ApiError> {
            client.post("auth/terms") { timeout { requestTimeoutMillis = 50 } }
        }

        assertEquals(408, error.status)
        assertEquals("request_timeout", error.code)
        assertEquals("POST /auth/terms", error.endpoint)
        assertEquals(true, error.isTransient)
    }

    private fun retryCounting(log: MutableList<String>, handler: () -> HttpStatusCode) =
        HttpClientFactory.create(
            "https://api.example.com",
            MockEngine { respond("", handler()) },
            RetryPolicy(maxRetries = 2, baseDelayMs = 0, onRetry = {
                log += "start"
                ({ log += "done" })
            }),
        )

    @Test
    fun retryListenerSeesOneRetryingRequestUntilItSucceeds() = runTest {
        val log = mutableListOf<String>()
        var calls = 0
        val client = retryCounting(log) { if (++calls < 3) HttpStatusCode.ServiceUnavailable else HttpStatusCode.OK }

        client.get("auth/me")

        assertEquals(3, calls)
        assertEquals(listOf("start", "done"), log)
    }

    @Test
    fun retryListenerIsDoneWhenRetriesRunOut() = runTest {
        val log = mutableListOf<String>()
        val client = retryCounting(log) { HttpStatusCode.ServiceUnavailable }

        assertFailsWith<ApiError> { client.get("auth/me") }

        assertEquals(listOf("start", "done"), log)
    }

    @Test
    fun retryListenerIsNotCalledWithoutRetries() = runTest {
        val log = mutableListOf<String>()
        val client = retryCounting(log) { HttpStatusCode.OK }

        client.get("auth/me")

        assertEquals(emptyList(), log)
    }

    @Test
    fun traceCodes() {
        assertEquals("YS-0001", ApiError(0, "network_unavailable").traceCode)
        assertEquals("YS-3007", ApiError(403, "paint_not_owned").traceCode)
        // Same number the web computed before the table moved here.
        assertEquals("YS-9268", ApiError(418, "teapot").traceCode)
        assertEquals("teapot", ApiError(418, "teapot").message)
    }

    @Test
    fun answeredRequestIsUnaffectedByTheTimeoutPlugin() = runTest {
        val client = HttpClientFactory.create(
            "https://api.example.com",
            MockEngine { respond("", HttpStatusCode.NoContent) },
        )

        assertEquals(HttpStatusCode.NoContent, client.post("auth/terms").status)
    }

    @Test
    fun switchingProtocolsIsNotAnError() = runTest {
        // The WebSocket handshake answers 101; the validator must let it through.
        val client = HttpClientFactory.create("https://api.example.com", MockEngine { respond("", HttpStatusCode.SwitchingProtocols) })
        assertEquals(HttpStatusCode.SwitchingProtocols, client.get("api/dms/live").status)
    }
}
