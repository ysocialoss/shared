package cc.ysocial.shared.network

import cc.ysocial.shared.api.AuthApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.await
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

/** The web's entry points: `AuthApi` statics at the page's origin, with the retry listener. */
class WebEntryPointTest {

    @Test
    fun staticSessionRetriesAndReportsIt() = runTest {
        val originalFetch: dynamic = js("globalThis.fetch")
        var calls = 0
        js("globalThis").fetch = { _: dynamic, _: dynamic ->
            calls++
            val body = if (calls == 1) "{}" else """{"authenticated":false}"""
            val status = if (calls == 1) 503 else 200
            js("Promise.resolve(new Response(body, { status: status, headers: { 'Content-Type': 'application/json' } }))")
        }
        val log = mutableListOf<String>()
        cc.ysocial.shared.api.setConnectionRetryListener {
            log += "start"
            ({ log += "done" })
        }
        try {
            val session = cc.ysocial.shared.api.AuthApiJs.session().await()
            assertEquals(false, session.authenticated)
        } finally {
            js("globalThis").fetch = originalFetch
            cc.ysocial.shared.api.setConnectionRetryListener(null)
        }

        assertEquals(2, calls)
        assertEquals(listOf("start", "done"), log)
    }
}
