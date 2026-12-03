package cc.ysocial.shared.api

import cc.ysocial.shared.contract.AppTokenResponse
import cc.ysocial.shared.contract.OnboardResponse
import cc.ysocial.shared.contract.Session
import cc.ysocial.shared.contract.User
import cc.ysocial.shared.network.SessionTokenStore
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.Serializable

/**
 * The signed-in session: reading it, finishing onboarding, accepting terms and signing out.
 *
 * In the browser, the session is the httpOnly `session` cookie that `/auth/login` sets; the
 * browser sends it and the `Origin` header on its own.
 *
 * Native apps sign in with [AppLogin] and pass the same [tokenStore] here and to
 * `HttpClientFactory.create(auth = SessionAuth.Token(tokenStore))`: [exchangeLoginCode] saves
 * the token into it and [logout] removes it.
 */
class AuthApi(
    private val client: HttpClient,
    private val tokenStore: SessionTokenStore? = null,
) {

    suspend fun session(): Session = client.get("auth/me").decode<Session>()

    suspend fun onboard(handle: String, pronouns: String, displayName: String): User =
        client.post("auth/profile") {
            contentType(ContentType.Application.Json)
            setBody(OnboardRequest(handle, pronouns, displayName, acceptTerms = true, ageConfirmed = true))
        }.decode<OnboardResponse>().user

    suspend fun acceptTerms(version: String) {
        client.post("auth/terms") {
            contentType(ContentType.Application.Json)
            setBody(AcceptTermsRequest(version, acceptTerms = true, ageConfirmed = true))
        }
    }

    /** `POST /auth/logout`. */
    suspend fun logout() {
        client.post("auth/logout")
        tokenStore?.set(null)
    }

    /**
     * `POST /auth/app/token`: trades the code from [AppLogin.parseRedirect] for a session token
     * and saves it in [tokenStore]. Codes are single use and expire after a minute.
     * Throws `ApiError(400, "invalid_login_code")` when the code is used, expired or doesn't
     * match [verifier]; start a new [AppLogin] then.
     */
    suspend fun exchangeLoginCode(code: String, verifier: String) {
        val tokenStore = checkNotNull(tokenStore) { "exchangeLoginCode needs a tokenStore" }
        val response = client.post("auth/app/token") {
            contentType(ContentType.Application.Json)
            setBody(AppTokenRequest(code, verifier))
        }.decode<AppTokenResponse>()
        tokenStore.set(response.token)
    }
}

@Serializable
private data class OnboardRequest(
    val handle: String,
    val pronouns: String,
    val displayName: String,
    val acceptTerms: Boolean,
    val ageConfirmed: Boolean,
)

@Serializable
private data class AppTokenRequest(val code: String, val codeVerifier: String)

@Serializable
private data class AcceptTermsRequest(
    val version: String,
    val acceptTerms: Boolean,
    val ageConfirmed: Boolean,
)
