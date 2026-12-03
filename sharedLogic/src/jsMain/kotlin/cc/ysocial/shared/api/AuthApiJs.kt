package cc.ysocial.shared.api

import cc.ysocial.shared.contract.Session
import cc.ysocial.shared.contract.User
import cc.ysocial.shared.network.HttpClientFactory
import kotlin.js.Promise
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.promise

/**
 * JS/TypeScript facade for [AuthApi]. Rejected promises carry an `ApiError`.
 *
 * ```ts
 * const auth = new AuthApiJs(window.location.origin);
 * const session = await auth.session();
 * if (session instanceof Session.Active) console.log(session.user.handle);
 * ```
 */
@JsExport
class AuthApiJs(baseUrl: String) {
    private val scope = MainScope()
    private val api = AuthApi(HttpClientFactory.create(baseUrl))

    fun session(): Promise<Session> = scope.promise { api.session() }

    fun onboard(handle: String, pronouns: String, displayName: String): Promise<User> =
        scope.promise { api.onboard(handle, pronouns, displayName) }

    fun acceptTerms(version: String): Promise<Unit> = scope.promise { api.acceptTerms(version) }

    fun logout(): Promise<Unit> = scope.promise { api.logout() }
}
