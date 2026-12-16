package cc.ysocial.shared.api

import cc.ysocial.shared.contract.BannerCrop
import cc.ysocial.shared.network.HttpClientFactory
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.plugins.retry
import io.ktor.client.plugins.timeout
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.Serializable

/** The editable text of the viewer's profile. */
@Serializable
data class ProfileDetails(
    val handle: String,
    val displayName: String,
    val bio: String = "",
    val pronouns: String = "",
)

/** A profile picture used before. [id] picks or deletes it. */
@Serializable
data class RecentAvatar(val id: String, val avatarUrl: String)

/** Pronouns to suggest, by language code, with ones for everybody in [general]. */
@Serializable
data class PronounSuggestions(
    val languages: Map<String, List<String>> = emptyMap(),
    val general: List<String> = emptyList(),
    val maxLength: Int = 80,
) {
    /**
     * Up to 12 suggestions for what's typed: the viewer's [language] first when nothing is typed,
     * every language's once something is.
     */
    fun matching(typed: String, language: String): List<String> {
        val query = typed.trim().lowercase()
        val preferred = languages[language].orEmpty() + general
        if (query.isEmpty()) return preferred.distinct().take(MAX_SHOWN)
        return (preferred + languages.values.flatten()).distinct().filter { query in it.lowercase() }.take(MAX_SHOWN)
    }

    private companion object {
        const val MAX_SHOWN = 12
    }
}

/** A file with the name the server gave it. */
class DataExport(val fileName: String, val bytes: ByteArray)

/**
 * The viewer's own account: editing the profile, its pictures, the data export and deleting it.
 * Also open to accounts waiting for approval.
 */
class AccountApi(private val client: HttpClient) {

    /**
     * `PATCH /api/profiles/me`. Only fields that differ from [before] are sent. Fails with
     * `ApiError(409, "handle_taken")` or `ApiError(400, "invalid_profile")`.
     */
    suspend fun updateProfile(before: ProfileDetails, after: ProfileDetails): ProfileDetails =
        client.patch("api/profiles/me") {
            contentType(ContentType.Application.Json)
            setBody(
                ProfileChanges(
                    handle = after.handle.takeIf { it != before.handle },
                    displayName = after.displayName.takeIf { it != before.displayName },
                    bio = after.bio.takeIf { it != before.bio },
                    pronouns = after.pronouns.takeIf { it != before.pronouns },
                ),
            )
            timeout { requestTimeoutMillis = WRITE_TIMEOUT_MS }
        }.decode()

    /** `GET /api/profiles/:handle/availability`: whether nobody uses [handle] yet. */
    suspend fun handleAvailable(handle: String): Boolean =
        client.get("api/profiles/${handle.encodeURLPathPart()}/availability").decode<Availability>().available

    /** `GET /api/profiles/pronouns/recommendations`. */
    suspend fun pronounSuggestions(): PronounSuggestions =
        client.get("api/profiles/pronouns/recommendations").decode()

    /** `PUT /api/avatars/me`: the new profile picture, as a square PNG of up to 512 pixels. Returns its URL. */
    suspend fun uploadAvatar(png: ByteArray): String =
        client.put("api/avatars/me") {
            setBody(ByteArrayContent(png, ContentType.Image.PNG))
            timeout { requestTimeoutMillis = UPLOAD_TIMEOUT_MS }
        }.decode<AvatarResponse>().avatarUrl

    /** `GET /api/avatars/recent`: earlier profile pictures, newest first. */
    suspend fun recentAvatars(): List<RecentAvatar> = client.get("api/avatars/recent").decode<RecentAvatars>().avatars

    /** `POST /api/avatars/recent/:id`: uses an earlier picture again. Returns its URL. */
    suspend fun useRecentAvatar(id: String): String =
        client.post("api/avatars/recent/${id.encodeURLPathPart()}").decode<AvatarResponse>().avatarUrl

    /** `DELETE /api/avatars/recent/:id`. */
    suspend fun deleteRecentAvatar(id: String) {
        client.delete("api/avatars/recent/${id.encodeURLPathPart()}")
    }

    /**
     * `PUT /api/banners/me`: an image or GIF of at most [MAX_BANNER_BYTES], and the part of it to
     * show, as fractions of its size. Returns the banner's URL.
     */
    suspend fun uploadBanner(image: ByteArray, mimeType: String, crop: BannerCrop): String =
        client.put("api/banners/me") {
            parameter("crop", HttpClientFactory.json.encodeToString(BannerCrop.serializer(), crop))
            setBody(ByteArrayContent(image, ContentType.parse(mimeType)))
            timeout { requestTimeoutMillis = UPLOAD_TIMEOUT_MS }
        }.decode<BannerResponse>().bannerUrl

    /** `POST /api/banners/gifs`: uses a GIF found with [GifsApi], by its token. Returns the banner's URL. */
    suspend fun setBannerGif(token: String, crop: BannerCrop): String =
        client.post("api/banners/gifs") {
            contentType(ContentType.Application.Json)
            setBody(BannerGif(token, crop))
            timeout { requestTimeoutMillis = WRITE_TIMEOUT_MS }
        }.decode<BannerResponse>().bannerUrl

    /** `DELETE /api/banners/me`. */
    suspend fun removeBanner() {
        client.delete("api/banners/me")
    }

    /**
     * `GET /api/me/export`: everything the server has about the account, as a ZIP. Fails with
     * `ApiError(429, "export_rate_limited")` when asked again within 15 minutes.
     */
    suspend fun exportData(): DataExport {
        val response = client.get("api/me/export") {
            // Each try counts against the limit.
            retry { noRetry() }
            timeout { requestTimeoutMillis = EXPORT_TIMEOUT_MS }
        }
        val name = Regex("filename=\"([^\"/\\\\]+)\"").find(response.headers[HttpHeaders.ContentDisposition].orEmpty())
        return DataExport(name?.groupValues?.get(1) ?: "ysocial-export.zip", response.bodyAsBytes())
    }

    /**
     * `DELETE /api/profiles/me`: deletes the account for good. [handle] must be the account's own,
     * as a confirmation: `ApiError(400, "invalid_confirmation")` otherwise.
     */
    suspend fun deleteAccount(handle: String) {
        client.delete("api/profiles/me") {
            contentType(ContentType.Application.Json)
            setBody(DeleteRequest(handle))
            timeout { requestTimeoutMillis = UPLOAD_TIMEOUT_MS }
        }
    }

    @Serializable
    private data class ProfileChanges(
        val handle: String?,
        val displayName: String?,
        val bio: String?,
        val pronouns: String?,
    )

    @Serializable
    private data class Availability(val available: Boolean)

    @Serializable
    private data class AvatarResponse(val avatarUrl: String)

    @Serializable
    private data class RecentAvatars(val avatars: List<RecentAvatar> = emptyList())

    @Serializable
    private data class BannerResponse(val bannerUrl: String)

    @Serializable
    private data class BannerGif(val token: String, val crop: BannerCrop)

    @Serializable
    private data class DeleteRequest(val handle: String)

    companion object {
        const val MAX_BANNER_BYTES = 10 * 1024 * 1024
        const val MAX_BIO = 160
        const val MAX_DISPLAY_NAME = 32
        private const val WRITE_TIMEOUT_MS = 20_000L
        private const val UPLOAD_TIMEOUT_MS = 60_000L
        private const val EXPORT_TIMEOUT_MS = 120_000L
        private val handlePattern = Regex("^[a-z0-9_]{3,32}$")

        fun isHandle(value: String): Boolean = handlePattern.matches(value)
    }
}
