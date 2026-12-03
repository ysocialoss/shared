package cc.ysocial.shared.network

import cc.ysocial.shared.api.AuthApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest

/** Runs against the browser's real `fetch`, which `MockEngine` can't reproduce. */
class BrowserFetchTest {

    @Test
    fun unreachableServerIsNetworkUnavailable() = runTest {
        // Nothing listens on port 1, so fetch rejects with a TypeError.
        val api = AuthApi(HttpClientFactory.create("http://127.0.0.1:1", retry = RetryPolicy(maxRetries = 0)))

        val error = assertFailsWith<ApiError> { api.session() }

        assertEquals(0, error.status)
        assertEquals("network_unavailable", error.code)
        assertEquals("GET /auth/me", error.endpoint)
    }

    @Test
    fun requestsBypassTheHttpCache() = runTest {
        val originalFetch: dynamic = js("globalThis.fetch")
        var cacheMode: String? = null
        js("globalThis").fetch = { input: dynamic, init: dynamic ->
            cacheMode = init?.cache as String?
            originalFetch(input, init)
        }
        try {
            val api = AuthApi(HttpClientFactory.create("http://127.0.0.1:1", retry = RetryPolicy(maxRetries = 0)))
            assertFailsWith<ApiError> { api.session() }
        } finally {
            js("globalThis").fetch = originalFetch
        }

        assertEquals("no-store", cacheMode)
    }
}
