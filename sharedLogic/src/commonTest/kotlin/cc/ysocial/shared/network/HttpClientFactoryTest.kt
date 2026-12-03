package cc.ysocial.shared.network

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.timeout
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

    @Test
    fun answeredRequestIsUnaffectedByTheTimeoutPlugin() = runTest {
        val client = HttpClientFactory.create(
            "https://api.example.com",
            MockEngine { respond("", HttpStatusCode.NoContent) },
        )

        assertEquals(HttpStatusCode.NoContent, client.post("auth/terms").status)
    }
}
