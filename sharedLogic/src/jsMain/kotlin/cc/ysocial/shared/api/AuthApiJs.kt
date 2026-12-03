package cc.ysocial.shared.api

import cc.ysocial.shared.contract.NavigationItem
import cc.ysocial.shared.contract.User
import cc.ysocial.shared.network.HttpClientFactory
import kotlin.js.Promise
import kotlinx.coroutines.MainScope
import kotlinx.serialization.json.JsonPrimitive
import web.abort.AbortSignal

/**
 * JS/TypeScript facade for [AuthApi]. Results are plain objects in the API's JSON shape (see
 * `WebInterop.kt`), so they match the web's existing `Session` and `User` types.
 * Failures reject with an `ApiError`, aborts with `signal.reason`.
 *
 * ```ts
 * const auth = new AuthApiJs(window.location.origin);
 * const session = await auth.session(controller.signal) as Session;
 * if (session.authenticated && !session.needsOnboarding) console.log(session.user.handle);
 * ```
 *
 * Pass `retryReads = false` when the caller already retries (the web's `retryRequest`).
 */
@JsExport
class AuthApiJs(baseUrl: String, retryReads: Boolean = true) {
    private val scope = MainScope()
    private val api = AuthApi(webClient(baseUrl, retryReads))

    /** Resolves to `Session`. */
    fun session(signal: AbortSignal? = null): Promise<dynamic> =
        scope.abortablePromise(signal) { api.session().toPlain() }

    /** Resolves to `Session`; one attempt, at most 5 s. */
    fun sessionOnce(signal: AbortSignal? = null): Promise<dynamic> =
        scope.abortablePromise(signal) { api.sessionOnce().toPlain() }

    /** Resolves to `{ user: User }`, like `POST /auth/profile`. */
    fun onboard(handle: String, pronouns: String, displayName: String): Promise<dynamic> =
        scope.abortablePromise(null) {
            val user = toPlain(User.serializer(), api.onboard(handle, pronouns, displayName))
            js("({ user: user })")
        }

    fun acceptTerms(version: String): Promise<Unit> =
        scope.abortablePromise(null) { api.acceptTerms(version) }

    fun logout(): Promise<Unit> = scope.abortablePromise(null) { api.logout() }

    /** [items] are navigation ids like `"feed"`; `null` restores the default navigation. */
    fun setNavigationItems(userId: String, items: Array<String>?): Promise<Unit> =
        scope.abortablePromise(null) {
            api.setNavigationItems(userId, items?.map(::navigationItem))
        }

    fun setNamePaintsDisabled(userId: String, disabled: Boolean): Promise<Unit> =
        scope.abortablePromise(null) { api.setNamePaintsDisabled(userId, disabled) }

    fun setNamePaintAnimationsDisabled(userId: String, disabled: Boolean): Promise<Unit> =
        scope.abortablePromise(null) { api.setNamePaintAnimationsDisabled(userId, disabled) }
}

private fun navigationItem(id: String): NavigationItem =
    HttpClientFactory.json.decodeFromJsonElement(NavigationItem.serializer(), JsonPrimitive(id))