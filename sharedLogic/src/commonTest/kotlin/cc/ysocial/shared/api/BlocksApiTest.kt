package cc.ysocial.shared.api

import cc.ysocial.shared.network.HttpClientFactory
import cc.ysocial.shared.network.RetryPolicy
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class BlocksApiTest {

    private val requests = mutableListOf<String>()

    private fun api(answer: String) = BlocksApi(
        HttpClientFactory.create(
            "https://api.example.com",
            MockEngine { request ->
                requests += "${request.method.value} ${request.url.encodedPath}"
                respond(answer, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            },
            RetryPolicy(baseDelayMs = 0),
        ),
    )

    @Test
    fun blocksAndUnblocks() = runTest {
        assertTrue(api("""{"blocking": true}""").block("kit").blocking)
        assertFalse(api("""{"blocking": false}""").unblock("kit").blocking)
        assertEquals(listOf("PUT /api/blocks/kit", "DELETE /api/blocks/kit"), requests)
    }

    @Test
    fun listsBlockedPeopleAndSkipsUnreadableOnes() = runTest {
        val users = api(
            """{"users": [
                {"id": "u1", "handle": "kit", "displayName": "Kit", "avatarUrl": null, "paint": null, "blockedAt": "2026-12-14T09:00:00.000Z"},
                {"id": "u2"}
            ]}""",
        ).blocked().users
        assertEquals(listOf("kit"), users.map { it.handle })
        assertEquals(listOf("GET /api/blocks"), requests)
    }
}
