package cc.ysocial.shared.api

import cc.ysocial.shared.contract.Ban
import cc.ysocial.shared.contract.BannerCrop
import cc.ysocial.shared.contract.EveStar
import cc.ysocial.shared.contract.NavigationItem
import cc.ysocial.shared.contract.Session
import cc.ysocial.shared.contract.SessionUser
import cc.ysocial.shared.contract.User
import cc.ysocial.shared.network.ApiError
import cc.ysocial.shared.network.HttpClientFactory
import cc.ysocial.shared.network.RetryPolicy
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

class AuthApiTest {

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    private fun api(handler: MockRequestHandler) = AuthApi(
        HttpClientFactory.create("https://api.example.com", MockEngine(handler), RetryPolicy(baseDelayMs = 0)),
    )

    private fun sessionReturning(json: String) = api { request ->
        assertEquals(HttpMethod.Get, request.method)
        assertEquals("https://api.example.com/auth/me", request.url.toString())
        respond(json, HttpStatusCode.OK, jsonHeaders)
    }

    @Test
    fun anonymousSession() = runTest {
        assertEquals(Session.Anonymous, sessionReturning("""{"authenticated":false}""").session())
    }

    @Test
    fun onboardingSessionFillsDefaults() = runTest {
        val session = sessionReturning(
            """{"authenticated":true,"needsOnboarding":true,"user":null,"avatarUrl":null,"suggestedHandle":"dustin"}""",
        ).session()

        assertEquals(Session.Onboarding(avatarUrl = null, suggestedHandle = "dustin"), session)
    }

    @Test
    fun activeSessionAsTheApiSendsIt() = runTest {
        val session = sessionReturning(
            """
            {"authenticated": true, "needsOnboarding": false, "pendingApproval": false,
             "ban": {"at": "2026-11-01T12:00:00.000Z", "reason": "spam", "by": "mod-1", "byProfileHandle": null},
             "termsCurrent": null, "termsVersion": "2026-10", "feedChoiceNeeded": true,
             "avatarUrl": "https://cdn.example.com/a.png", "suggestedHandle": "dustin",
             "user": {"id": "u1", "handle": "dustin", "displayName": "Dustin", "role": "user",
                      "avatarUrl": "https://cdn.example.com/a.png", "pronouns": "he/him",
                      "paint": {"id": "p", "name": "Broken", "definition": {"kind": "conic", "stops": []}},
                      "eveStar": {"year": 2025, "doors": 24},
                      "bannerUrl": null, "bannerCrop": {"x": 0, "y": 10, "width": 1500, "height": 500},
                      "navigation": ["search", "future-item", "feed", "search"],
                      "feedPersonalize": false}}
            """,
        ).session()

        assertEquals(
            Session.Active(
                user = SessionUser(
                    id = "u1",
                    handle = "dustin",
                    displayName = "Dustin",
                    avatarUrl = "https://cdn.example.com/a.png",
                    paint = null,
                    eveStar = EveStar(2025, 24),
                    pronouns = "he/him",
                    bannerUrl = null,
                    bannerCrop = BannerCrop(0.0, 10.0, 1500.0, 500.0),
                    navigation = listOf(NavigationItem.SEARCH, NavigationItem.FEED),
                    feedPersonalize = false,
                ),
                avatarUrl = "https://cdn.example.com/a.png",
                suggestedHandle = "dustin",
                ban = Ban(at = "2026-11-01T12:00:00.000Z", reason = "spam", by = "mod-1"),
                termsCurrent = null,
                termsVersion = "2026-10",
                feedChoiceNeeded = true,
            ),
            session,
        )
    }

    @Test
    fun activeSessionMissingOptionalFieldsUsesDefaults() = runTest {
        val session = sessionReturning(
            """
            {"authenticated": true, "needsOnboarding": false, "avatarUrl": null, "suggestedHandle": "d",
             "user": {"id": "u1", "handle": "d", "displayName": "D", "avatarUrl": null,
                      "bannerUrl": null, "bannerCrop": null}}
            """,
        ).session()

        val active = assertIs<Session.Active>(session)
        assertEquals(false, active.pendingApproval)
        assertNull(active.ban)
        assertEquals(true, active.termsCurrent)
        assertNull(active.user.navigation)
        assertEquals(true, active.user.feedPersonalize)
        assertEquals("", active.user.pronouns)
    }

    @Test
    fun sessionThatBreaksTheContractBecomesUnexpectedResponse() = runTest {
        val noFlag = sessionReturning("""{"user":null}""")
        assertEquals("unexpected_response", assertFailsWith<ApiError> { noFlag.session() }.code)

        val badBan = sessionReturning(
            """
            {"authenticated": true, "needsOnboarding": false, "avatarUrl": null, "suggestedHandle": "d",
             "ban": {"at": "yesterday", "reason": null, "by": null},
             "user": {"id": "u1", "handle": "d", "displayName": "D", "avatarUrl": null,
                      "bannerUrl": null, "bannerCrop": null}}
            """,
        )
        assertEquals("unexpected_response", assertFailsWith<ApiError> { badBan.session() }.code)
    }

    @Test
    fun onboardSendsConsentAndReturnsTheUser() = runTest {
        val api = api { request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("https://api.example.com/auth/profile", request.url.toString())
            assertEquals(
                """{"handle":"dustin","pronouns":"","displayName":"Dustin","acceptTerms":true,"ageConfirmed":true}""",
                request.body.toByteArray().decodeToString(),
            )
            respond(
                """{"user":{"id":"u1","handle":"dustin","displayName":"Dustin","avatarUrl":null}}""",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }

        assertEquals(User("u1", "dustin", "Dustin", null), api.onboard("dustin", "", "Dustin"))
    }

    @Test
    fun acceptTermsSendsVersionAndConsent() = runTest {
        val api = api { request ->
            assertEquals("https://api.example.com/auth/terms", request.url.toString())
            assertEquals(
                """{"version":"2026-10","acceptTerms":true,"ageConfirmed":true}""",
                request.body.toByteArray().decodeToString(),
            )
            respond("", HttpStatusCode.NoContent)
        }

        api.acceptTerms("2026-10")
    }

    @Test
    fun logoutIsNotRetried() = runTest {
        var calls = 0
        val api = api { request ->
            calls++
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("https://api.example.com/auth/logout", request.url.toString())
            respond("", HttpStatusCode.ServiceUnavailable)
        }

        assertEquals(503, assertFailsWith<ApiError> { api.logout() }.status)
        assertEquals(1, calls)
    }

    @Test
    fun authErrorsBecomeApiErrors() = runTest {
        val api = api { respond("""{"error":"invalid_handle"}""", HttpStatusCode.BadRequest, jsonHeaders) }

        val error = assertFailsWith<ApiError> { api.onboard("x", "", "X") }
        assertEquals(400, error.status)
        assertEquals("invalid_handle", error.code)
        assertEquals("POST /auth/profile", error.endpoint)
    }

    @Test
    fun activeSessionReadsTranslation() = runTest {
        val session = sessionReturning(
            """
            {"authenticated": true, "needsOnboarding": false, "translation": true, "avatarUrl": null,
             "suggestedHandle": "d",
             "user": {"id": "u1", "handle": "d", "displayName": "D", "avatarUrl": null,
                      "bannerUrl": null, "bannerCrop": null}}
            """,
        ).session()

        assertEquals(true, assertIs<Session.Active>(session).translation)
    }

    @Test
    fun sessionOnceIsNotRetried() = runTest {
        var calls = 0
        val api = api { request ->
            calls++
            assertEquals("https://api.example.com/auth/me", request.url.toString())
            respond("", HttpStatusCode.ServiceUnavailable)
        }

        assertEquals(503, assertFailsWith<ApiError> { api.sessionOnce() }.status)
        assertEquals(1, calls)
    }

    @Test
    fun setNavigationItemsSendsItemIds() = runTest {
        val api = api { request ->
            assertEquals(HttpMethod.Put, request.method)
            assertEquals("https://api.example.com/auth/navigation", request.url.toString())
            assertEquals(
                """{"userId":"u1","items":["feed","search"]}""",
                request.body.toByteArray().decodeToString(),
            )
            respond("", HttpStatusCode.NoContent)
        }

        api.setNavigationItems("u1", listOf(NavigationItem.FEED, NavigationItem.SEARCH))
    }

    @Test
    fun setNavigationItemsSendsNullForTheDefault() = runTest {
        val api = api { request ->
            assertEquals("""{"userId":"u1","items":null}""", request.body.toByteArray().decodeToString())
            respond("", HttpStatusCode.NoContent)
        }

        api.setNavigationItems("u1", null)
    }

    @Test
    fun setNamePaintsDisabled() = runTest {
        val api = api { request ->
            assertEquals(HttpMethod.Put, request.method)
            assertEquals("https://api.example.com/auth/name-paints", request.url.toString())
            assertEquals("""{"userId":"u1","disabled":true}""", request.body.toByteArray().decodeToString())
            respond("", HttpStatusCode.NoContent)
        }

        api.setNamePaintsDisabled("u1", disabled = true)
    }

    @Test
    fun setNamePaintAnimationsDisabled() = runTest {
        val api = api { request ->
            assertEquals(HttpMethod.Put, request.method)
            assertEquals("https://api.example.com/auth/name-paint-animations", request.url.toString())
            assertEquals("""{"userId":"u1","disabled":false}""", request.body.toByteArray().decodeToString())
            respond("", HttpStatusCode.NoContent)
        }

        api.setNamePaintAnimationsDisabled("u1", disabled = false)
    }
}
