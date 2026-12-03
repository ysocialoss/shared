package cc.ysocial.shared.network

import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode

/** How requests carry the signed-in session. */
sealed interface SessionAuth {

    /**
     * Web: the browser sends the httpOnly `session` cookie and the `Origin` header on its own,
     * so the client adds nothing.
     */
    data object Browser : SessionAuth

    /**
     * Native apps: sends `Authorization: Bearer <token>` with the token from [store] (see
     * [cc.ysocial.shared.api.AppLogin]). A 401 response means the session ended, so the token is
     * removed from [store].
     */
    class Token(val store: SessionTokenStore) : SessionAuth
}

/**
 * Where a native app keeps its session token. Implement it with the Keychain (iOS) or
 * EncryptedSharedPreferences (Android); the token grants full access to the account.
 * Calls happen on every request, so keep them fast (cache in memory if needed).
 */
interface SessionTokenStore {
    fun get(): String?

    /** `null` removes the token. */
    fun set(token: String?)
}

/** Unsafe in-memory store. Only use it in tests. */
class InMemorySessionTokenStore(private var token: String? = null) : SessionTokenStore {
    override fun get(): String? = token

    override fun set(token: String?) {
        this.token = token
    }
}

// Interceptor that adds token to every request
internal fun bearerTokenPlugin(store: SessionTokenStore) = createClientPlugin("BearerSessionToken") {
    onRequest { request, _ ->
        store.get()?.let { request.headers[HttpHeaders.Authorization] = "Bearer $it" }
    }
    onResponse { response ->
        if (response.status != HttpStatusCode.Unauthorized) return@onResponse
        val sent = response.call.request.headers[HttpHeaders.Authorization]?.removePrefix("Bearer ")
        // Only clear the token that was rejected, not one a parallel login stored meanwhile.
        if (sent != null && sent == store.get()) store.set(null)
    }
}
