package cc.ysocial.shared.network

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

/**
 * Builds the [HttpClient] used by all API classes.
 *
 * The platform engine (OkHttp on Android, Darwin on iOS, Fetch on JS) is picked automatically
 * from the dependencies of each source set. Pass [engine] explicitly to override it, e.g. with a
 * `MockEngine` in tests.
 */
object HttpClientFactory {

    val json: Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    fun create(baseUrl: String, engine: HttpClientEngine? = null): HttpClient {
        val config: HttpClientConfig<*>.() -> Unit = {
            // Non-2xx responses throw a ResponseException instead of failing during deserialization.
            expectSuccess = true

            install(ContentNegotiation) {
                json(json)
            }

            defaultRequest {
                url(baseUrl.trimEnd('/') + "/")
            }
        }
        return if (engine != null) HttpClient(engine, config) else HttpClient(config)
    }
}
