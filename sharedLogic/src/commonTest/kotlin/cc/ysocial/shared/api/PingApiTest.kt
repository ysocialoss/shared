package cc.ysocial.shared.api

import cc.ysocial.shared.network.ApiError
import cc.ysocial.shared.network.HttpClientFactory
import cc.ysocial.shared.network.RetryPolicy
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest

class PingApiTest {

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun pingSendsGetToPingAndParsesResponse() = runTest {
        val engine = MockEngine { request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("https://api.example.com/ping", request.url.toString())
            respond("""{"message":"pong"}""", HttpStatusCode.OK, jsonHeaders)
        }
        val api = PingApi(HttpClientFactory.create("https://api.example.com", engine))

        assertEquals(PingResponse(message = "pong"), api.ping())
    }

    @Test
    fun pingThrowsOnServerError() = runTest {
        val engine = MockEngine { respond("", HttpStatusCode.ServiceUnavailable) }
        val api = PingApi(HttpClientFactory.create("https://api.example.com", engine, RetryPolicy(maxRetries = 0)))

        assertFailsWith<ApiError> { api.ping() }
    }
}
