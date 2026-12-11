package cc.ysocial.shared.api

import cc.ysocial.shared.contract.BuildChangelog
import cc.ysocial.shared.network.ApiError
import cc.ysocial.shared.network.HttpClientFactory
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.SerializationException

/**
 * Reads a native app's `changelog.json` (see [BuildChangelog]) from its releases repo.
 *
 * Give it a client without the session ([HttpClientFactory.create] with the default `auth`): the
 * file is public and lives off the API, so the session token must not go along.
 */
class BuildChangelogApi(private val client: HttpClient, private val url: String) {

    /**
     * Fetches the file. raw.githubusercontent.com caches for about 5 minutes, so the URL changes
     * every minute ([nowMillis]) to get past it. Each attempt gives up after 10 s. Throws `ApiError` on failure, also
     * `unexpected_response` when the file isn't valid.
     */
    suspend fun fetch(nowMillis: Long): BuildChangelog {
        val separator = if ('?' in url) '&' else '?'
        val response = client.get("$url${separator}t=${nowMillis / 60_000}") {
            header("Cache-Control", "no-cache")
            // The client has no default timeout; a stalled connection must not leave the screen loading forever.
            timeout { requestTimeoutMillis = 10_000 }
        }
        // Served as text/plain, so it is read as text rather than through content negotiation.
        val text = response.bodyAsText()
        return try {
            HttpClientFactory.json.decodeFromString(BuildChangelog.serializer(), text)
        } catch (cause: SerializationException) {
            throw ApiError(502, ApiError.UNEXPECTED_RESPONSE, "GET changelog.json", cause = cause)
        } catch (cause: IllegalArgumentException) {
            throw ApiError(502, ApiError.UNEXPECTED_RESPONSE, "GET changelog.json", cause = cause)
        }
    }
}
