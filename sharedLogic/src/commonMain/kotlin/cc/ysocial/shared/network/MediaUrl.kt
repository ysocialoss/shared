package cc.ysocial.shared.network

import io.ktor.http.encodeURLParameter

/**
 * Image URLs from the API, such as `avatarUrl`: uploads are paths on the API (`/api/avatars/…`),
 * sign-in provider pictures are absolute. Resolves both to a URL a client can load, and refuses
 * anything else (other schemes, protocol-relative `//host` URLs, or relative paths).
 */
object MediaUrl {
    fun resolve(baseUrl: String, url: String?): String? {
        val value = url?.trim()
        if (value.isNullOrEmpty()) return null
        return when {
            value.startsWith("https://", ignoreCase = true) || value.startsWith("http://", ignoreCase = true) -> value
            value.startsWith("/") && !value.startsWith("//") -> baseUrl.trimEnd('/') + value
            else -> null
        }
    }

    private val klipyHost = Regex("^static\\d*\\.klipy\\.com$")

    /**
     * A GIF's URL as clients load it: Klipy media goes through the API's proxy
     * (`/api/gifs/media`), so the provider doesn't see who's viewing. Other https URLs are kept.
     */
    fun gif(baseUrl: String, url: String?): String? {
        val value = url?.trim()?.takeIf { it.startsWith("https://", ignoreCase = true) } ?: return null
        val host = value.removePrefix("https://").removePrefix("HTTPS://").substringBefore('/').substringBefore('?').substringBefore('#')
        if (!klipyHost.matches(host.lowercase())) return value
        return baseUrl.trimEnd('/') + "/api/gifs/media?u=" + value.encodeURLParameter()
    }
}
