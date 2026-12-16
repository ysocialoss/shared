package cc.ysocial.shared.api

import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.appendPathSegments
import kotlin.io.encoding.Base64
import org.kotlincrypto.hash.sha2.SHA256
import org.kotlincrypto.random.CryptoRand

/**
 * Login for native apps. The app can't receive the web's session cookie, so it signs in with
 * a one-time code instead:
 *
 * 1. `val login = AppLogin.start(baseUrl, "ysocial://auth/callback")`; keep [verifier] until step 3.
 * 2. Open [url] in `ASWebAuthenticationSession` (iOS) or a Custom Tab (Android). After signing in,
 *    the API redirects to the redirect URI with a code.
 * 3. `AppLogin.parseRedirect(redirectUrl)`, then on [AppLoginResult.Success] call
 *    [AuthApi.exchangeLoginCode] with the code and [verifier]. That stores the session token.
 *
 * The redirect URI must be listed in the API's `APP_REDIRECT_URIS`. The verifier is PKCE
 * (RFC 7636): only this app instance can redeem the code, even if another app intercepts it.
 */
class AppLogin private constructor(
    val url: String,
    val verifier: String,
) {
    companion object {
        private val base64Url = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

        /** [invite] is the code of an invite link, which lets a new account in without waiting. */
        fun start(baseUrl: String, redirectUri: String, invite: String? = null): AppLogin {
            val verifier = base64Url.encode(CryptoRand.Default.nextBytes(ByteArray(32)))
            val url = URLBuilder(baseUrl).apply {
                appendPathSegments("auth", "login")
                parameters.append("app_redirect", redirectUri)
                parameters.append("code_challenge", challengeFor(verifier))
                if (invite != null) parameters.append("invite", invite)
            }.buildString()
            return AppLogin(url, verifier)
        }

        fun parseRedirect(redirectUrl: String): AppLoginResult {
            val parameters = Url(redirectUrl).parameters
            parameters["code"]?.let { return AppLoginResult.Success(it, parameters["onboarding"] == "1") }
            return AppLoginResult.Failure(parameters["error"] ?: "login_failed")
        }

        internal fun challengeFor(verifier: String): String =
            base64Url.encode(SHA256().digest(verifier.encodeToByteArray()))
    }
}

sealed class AppLoginResult {
    data class Success(val code: String, val needsOnboarding: Boolean) : AppLoginResult()

    data class Failure(val error: String) : AppLoginResult()
}
