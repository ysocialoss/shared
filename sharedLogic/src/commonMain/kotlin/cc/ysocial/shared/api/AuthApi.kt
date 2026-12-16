package cc.ysocial.shared.api

import cc.ysocial.shared.contract.AppTokenResponse
import cc.ysocial.shared.contract.NavigationItem
import cc.ysocial.shared.contract.OnboardResponse
import cc.ysocial.shared.contract.Session
import cc.ysocial.shared.contract.User
import cc.ysocial.shared.network.ApiError
import cc.ysocial.shared.network.HttpClientFactory
import cc.ysocial.shared.network.ReconnectPolicy
import cc.ysocial.shared.network.SessionTokenStore
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.plugins.retry
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import io.ktor.client.request.delete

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
    private val reconnect: ReconnectPolicy = ReconnectPolicy(),
) {

    /** `GET /auth/me` */
    suspend fun session(): Session = client.get("auth/me").decode<Session>()

    /**
     * `GET /auth/me
     */
    suspend fun sessionOnce(): Session =
        client.get("auth/me") {
            retry { noRetry() }
            timeout { requestTimeoutMillis = SESSION_ONCE_TIMEOUT_MS }
        }.decode<Session>()

    suspend fun onboard(handle: String, pronouns: String, displayName: String): User =
        client.post("auth/profile") {
            contentType(ContentType.Application.Json)
            setBody(OnboardRequest(handle, pronouns, displayName, acceptTerms = true, ageConfirmed = true))
        }.decode<OnboardResponse>().user

    /**
     * `DELETE /auth/me`: deletes a sign-up that wasn't finished, with everything the sign-in
     * brought along. Accounts with a profile are deleted with [AccountApi.deleteAccount].
     */
    suspend fun discardSignup() {
        client.delete("auth/me") { timeout { requestTimeoutMillis = SETTING_TIMEOUT_MS } }
        tokenStore?.set(null)
    }

    suspend fun acceptTerms(version: String) {
        client.post("auth/terms") {
            contentType(ContentType.Application.Json)
            setBody(AcceptTermsRequest(version, acceptTerms = true, ageConfirmed = true))
            timeout { requestTimeoutMillis = SETTING_TIMEOUT_MS }
        }
    }

    /**
     * `PUT /auth/navigation`.
     */
    suspend fun setNavigationItems(userId: String, items: List<NavigationItem>?) {
        client.put("auth/navigation") {
            contentType(ContentType.Application.Json)
            // Built by hand: the client's Json leaves out nulls, but the API needs `"items": null`.
            setBody(buildJsonObject {
                put("userId", userId)
                put("items", HttpClientFactory.json.encodeToJsonElement(navigationItemsSerializer, items))
            })
            timeout { requestTimeoutMillis = SETTING_TIMEOUT_MS }
        }
    }

    /**
     * `PUT /auth/name-paints`
     * [userId] as in [setNavigationItems].
     */
    suspend fun setNamePaintsDisabled(userId: String, disabled: Boolean) {
        client.put("auth/name-paints") {
            contentType(ContentType.Application.Json)
            setBody(NamePaintPreferenceRequest(userId, disabled))
            timeout { requestTimeoutMillis = SETTING_TIMEOUT_MS }
        }
    }

    /**
     * `PUT /auth/name-paint-animations`
     */
    suspend fun setNamePaintAnimationsDisabled(userId: String, disabled: Boolean) {
        client.put("auth/name-paint-animations") {
            contentType(ContentType.Application.Json)
            setBody(NamePaintPreferenceRequest(userId, disabled))
            timeout { requestTimeoutMillis = SETTING_TIMEOUT_MS }
        }
    }

    /**
     * `GET /auth/approval/live` (server-sent events): watches a signed-in account that is still
     * on the waitlist ([Session.Active.pendingApproval]).
     *
     * Sends [LiveEvent.Connected], [LiveEvent.Disconnected], [LiveEvent.Approval] (staff approved
     * the account), [LiveEvent.Account] (e.g. banned) and [LiveEvent.Resync] (events may have been
     * missed). 
     */
    fun approvalEvents(): Flow<LiveEvent> =
        client.liveEvents("auth/approval/live", reconnect) { it.status == 401 || it.status == 403 }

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

private const val SESSION_ONCE_TIMEOUT_MS = 5_000L
private const val SETTING_TIMEOUT_MS = 10_000L

private val navigationItemsSerializer = ListSerializer(NavigationItem.serializer()).nullable

@Serializable
private data class NamePaintPreferenceRequest(val userId: String, val disabled: Boolean)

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
