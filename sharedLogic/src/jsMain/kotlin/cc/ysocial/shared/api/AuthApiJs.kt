package cc.ysocial.shared.api

import cc.ysocial.shared.contract.NavigationItem
import cc.ysocial.shared.contract.User
import cc.ysocial.shared.network.HttpClientFactory
import kotlin.js.JsName
import kotlin.js.JsStatic
import kotlin.js.Promise
import kotlinx.coroutines.MainScope
import kotlinx.serialization.json.JsonPrimitive
import web.abort.AbortSignal

/**
 * [AuthApi] for JS/TypeScript, talking to the API at the page's own origin. Results are plain
 * objects in the API's JSON shape (see `WebInterop.kt`). Failures reject with an `ApiError`,
 * aborts with `signal.reason`.
 */
@JsExport
@JsName("AuthApi")
class AuthApiJs private constructor() {
    companion object {
        private val scope = MainScope()
        private val api = AuthApi(webClient())

        /** Resolves to `Session`. Retried while the server is unreachable or overloaded. */
        @JsStatic
        fun session(signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) { api.session().toPlain() }

        /** Resolves to `Session`; one attempt, at most 5 s. */
        @JsStatic
        fun sessionOnce(signal: AbortSignal? = null): Promise<dynamic> =
            scope.abortablePromise(signal) { api.sessionOnce().toPlain() }

        /** Resolves to the new `User`. */
        @JsStatic
        fun onboard(handle: String, pronouns: String, displayName: String): Promise<dynamic> =
            scope.abortablePromise(null) { toPlain(User.serializer(), api.onboard(handle, pronouns, displayName)) }

        @JsStatic
        fun acceptTerms(version: String): Promise<Unit> =
            scope.abortablePromise(null) { api.acceptTerms(version) }

        @JsStatic
        fun logout(): Promise<Unit> = scope.abortablePromise(null) { api.logout() }

        /** [items] are navigation ids like `"feed"`; `null` restores the default navigation. */
        @JsStatic
        fun setNavigationItems(userId: String, items: Array<String>?): Promise<Unit> =
            scope.abortablePromise(null) {
                api.setNavigationItems(userId, items?.map(::navigationItem))
            }

        @JsStatic
        fun setNamePaintsDisabled(userId: String, disabled: Boolean): Promise<Unit> =
            scope.abortablePromise(null) { api.setNamePaintsDisabled(userId, disabled) }

        @JsStatic
        fun setNamePaintAnimationsDisabled(userId: String, disabled: Boolean): Promise<Unit> =
            scope.abortablePromise(null) { api.setNamePaintAnimationsDisabled(userId, disabled) }
    }
}

private fun navigationItem(id: String): NavigationItem =
    HttpClientFactory.json.decodeFromJsonElement(NavigationItem.serializer(), JsonPrimitive(id))
