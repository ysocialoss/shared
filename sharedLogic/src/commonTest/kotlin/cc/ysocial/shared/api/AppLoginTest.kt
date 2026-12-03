package cc.ysocial.shared.api

import cc.ysocial.shared.network.ApiError
import cc.ysocial.shared.network.HttpClientFactory
import cc.ysocial.shared.network.InMemorySessionTokenStore
import cc.ysocial.shared.network.RetryPolicy
import cc.ysocial.shared.network.SessionAuth
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

class AppLoginTest {

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    private fun app(store: InMemorySessionTokenStore, handler: MockRequestHandler) = AuthApi(
        HttpClientFactory.create(
            "https://api.example.com",
            MockEngine(handler),
            RetryPolicy(baseDelayMs = 0),
            SessionAuth.Token(store),
        ),
        store,
    )

    @Test
    fun challengeMatchesTheRfc7636Example() {
        assertEquals(
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            AppLogin.challengeFor("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"),
        )
    }

    @Test
    fun startBuildsTheLoginUrlWithAFreshVerifier() {
        val login = AppLogin.start("https://api.example.com/", "ysocial://auth/callback")
        val url = Url(login.url)

        assertEquals("https://api.example.com/auth/login", "${url.protocol.name}://${url.host}${url.encodedPath}")
        assertEquals("ysocial://auth/callback", url.parameters["app_redirect"])
        assertEquals(AppLogin.challengeFor(login.verifier), url.parameters["code_challenge"])
        assertEquals(43, login.verifier.length)
        assertNotEquals(login.verifier, AppLogin.start("https://api.example.com", "ysocial://auth/callback").verifier)
    }

    @Test
    fun parseRedirectReadsCodeOrError() {
        assertEquals(
            AppLoginResult.Success("abc", needsOnboarding = true),
            AppLogin.parseRedirect("ysocial://auth/callback?code=abc&onboarding=1"),
        )
        assertEquals(
            AppLoginResult.Success("abc", needsOnboarding = false),
            AppLogin.parseRedirect("ysocial://auth/callback?code=abc&onboarding=0"),
        )
        assertEquals(
            AppLoginResult.Failure("invalid_login_state"),
            AppLogin.parseRedirect("ysocial://auth/callback?error=invalid_login_state"),
        )
        assertEquals(AppLoginResult.Failure("login_failed"), AppLogin.parseRedirect("ysocial://auth/callback"))
    }

    @Test
    fun exchangeStoresTheTokenAndLaterRequestsSendIt() = runTest {
        val store = InMemorySessionTokenStore()
        val api = app(store) { request ->
            when (request.url.encodedPath) {
                "/auth/app/token" -> {
                    assertNull(request.headers[HttpHeaders.Authorization])
                    assertEquals(
                        """{"code":"abc","codeVerifier":"verifier"}""",
                        request.body.toByteArray().decodeToString(),
                    )
                    respond("""{"token":"t0k3n","expiresAt":"2026-12-29T00:00:00.000Z"}""", HttpStatusCode.OK, jsonHeaders)
                }
                "/auth/me" -> {
                    assertEquals("Bearer t0k3n", request.headers[HttpHeaders.Authorization])
                    respond("""{"authenticated":false}""", HttpStatusCode.OK, jsonHeaders)
                }
                else -> error("unexpected ${request.url}")
            }
        }

        api.exchangeLoginCode("abc", "verifier")
        assertEquals("t0k3n", store.get())
        api.session()
    }

    @Test
    fun rejectedCodeKeepsTheStoreEmpty() = runTest {
        val store = InMemorySessionTokenStore()
        val api = app(store) { respond("""{"error":"invalid_login_code"}""", HttpStatusCode.BadRequest, jsonHeaders) }

        assertEquals("invalid_login_code", assertFailsWith<ApiError> { api.exchangeLoginCode("used", "v") }.code)
        assertNull(store.get())
    }

    @Test
    fun unauthorizedClearsTheToken() = runTest {
        val store = InMemorySessionTokenStore("expired")
        val api = app(store) { respond("""{"error":"sign_in_required"}""", HttpStatusCode.Unauthorized, jsonHeaders) }

        assertEquals(401, assertFailsWith<ApiError> { api.acceptTerms("v") }.status)
        assertNull(store.get())
    }

    @Test
    fun otherErrorsKeepTheToken() = runTest {
        val store = InMemorySessionTokenStore("valid")
        val api = app(store) { respond("""{"error":"approval_required"}""", HttpStatusCode.Forbidden, jsonHeaders) }

        assertFailsWith<ApiError> { api.acceptTerms("v") }
        assertEquals("valid", store.get())
    }

    @Test
    fun logoutRemovesTheTokenOnlyAfterTheServerEndedTheSession() = runTest {
        val store = InMemorySessionTokenStore("valid")
        var status = HttpStatusCode.ServiceUnavailable
        val api = app(store) { request ->
            assertEquals("Bearer valid", request.headers[HttpHeaders.Authorization])
            respond("", status)
        }

        assertFailsWith<ApiError> { api.logout() }
        assertEquals("valid", store.get())

        status = HttpStatusCode.NoContent
        api.logout()
        assertNull(store.get())
    }

    @Test
    fun browserModeSendsNoAuthorizationHeader() = runTest {
        val api = AuthApi(
            HttpClientFactory.create(
                "https://api.example.com",
                MockEngine { request ->
                    assertNull(request.headers[HttpHeaders.Authorization])
                    respond("""{"authenticated":false}""", HttpStatusCode.OK, jsonHeaders)
                },
            ),
        )

        api.session()
    }
}
