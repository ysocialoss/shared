package cc.ysocial.shared.api

import cc.ysocial.shared.contract.serialization.LenientListSerializer
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Services whose account can be shown on a profile, besides GitHub. */
@Serializable
enum class ConnectionProvider(val id: String) {
    @SerialName("discord")
    Discord("discord"),

    @SerialName("twitch")
    Twitch("twitch"),

    @SerialName("steam")
    Steam("steam"),

    @SerialName("spotify")
    Spotify("spotify"),

    @SerialName("apple_music")
    AppleMusic("apple_music");

    /** Connected by pasting a profile link ([LinkedAccountsApi.link]) instead of signing in. */
    val byLink: Boolean get() = this == Spotify || this == AppleMusic
}

@Serializable
data class LinkedAccount(
    val provider: ConnectionProvider,
    val username: String,
    val displayName: String = "",
    val profileUrl: String,
    val displayOnProfile: Boolean = true,
)

/** Whether the server offers [provider], and the viewer's account there. */
@Serializable
data class ProviderState(
    val provider: ConnectionProvider,
    val configured: Boolean = false,
    val connection: LinkedAccount? = null,
)

/** [contributionCount] is null until it has been counted the first time. */
@Serializable
data class GithubAccount(val login: String, val contributionCount: Int? = null, val displayOnProfile: Boolean = true)

@Serializable
data class GithubState(val configured: Boolean = false, val github: GithubAccount? = null)

/** The DNS record that proves a domain is the viewer's. */
@Serializable
data class DomainRecord(val type: String, val host: String, val name: String, val value: String)

/** [record] is what to add to the domain's DNS while it isn't [verified]. */
@Serializable
data class OwnedDomain(
    val id: String,
    val domain: String,
    val verified: Boolean,
    val displayOnProfile: Boolean = true,
    val record: DomainRecord? = null,
)

@Serializable
data class OwnedDomains(val domains: List<OwnedDomain> = emptyList(), val max: Int = 10)

/**
 * Accounts and domains linked to the viewer's profile. Needs an approved account.
 *
 * [connect] and [connectGithub] return a page to sign in on. The server links the account when
 * that page sends the browser back to it, and only for the session that asked: the browser has to
 * send this session's token in its `session` cookie.
 */
class LinkedAccountsApi(private val client: HttpClient) {

    /** `GET /api/connections`. Providers this version doesn't know are left out. */
    suspend fun providers(): List<ProviderState> = client.get("api/connections").decode<Providers>().providers

    /** `POST /api/connections/:provider/connect`: where to sign in to [provider]. */
    suspend fun connect(provider: ConnectionProvider): String =
        client.post("${path(provider)}/connect") { json(ReturnTo("settings")) }.decode<SignInPage>().url

    /**
     * `POST /api/connections/:provider/link`, for [ConnectionProvider.byLink]. Fails with
     * `ApiError(400, "invalid_profile_link")` when [url] isn't a profile there.
     */
    suspend fun link(provider: ConnectionProvider, url: String): LinkedAccount =
        client.post("${path(provider)}/link") { json(ProfileLink(url)) }.decode<Connection>().connection

    /** `PATCH /api/connections/:provider`. */
    suspend fun setVisible(provider: ConnectionProvider, visible: Boolean): LinkedAccount =
        client.patch(path(provider)) { json(Visibility(visible)) }.decode<Connection>().connection

    /** `DELETE /api/connections/:provider`. */
    suspend fun disconnect(provider: ConnectionProvider) {
        client.delete(path(provider))
    }

    /** `GET /api/github`. */
    suspend fun github(): GithubState = client.get("api/github").decode()

    /** `POST /api/github/connect`: where to sign in to GitHub. */
    suspend fun connectGithub(): String =
        client.post("api/github/connect") { json(ReturnTo("settings")) }.decode<SignInPage>().url

    /** `PATCH /api/github`. */
    suspend fun setGithubVisible(visible: Boolean): GithubAccount? =
        client.patch("api/github") { json(Visibility(visible)) }.decode<GithubOnly>().github

    /** `DELETE /api/github`. */
    suspend fun disconnectGithub() {
        client.delete("api/github")
    }

    /** `GET /api/domains`. */
    suspend fun domains(): OwnedDomains = client.get("api/domains").decode()

    /**
     * `POST /api/domains`: adds a domain, to be verified with its [OwnedDomain.record]. Fails with
     * `invalid_domain`, `domain_taken`, `domain_exists` or `domain_limit`.
     */
    suspend fun addDomain(domain: String): OwnedDomain =
        client.post("api/domains") { json(NewDomain(domain)) }.decode<DomainOnly>().domain

    /** `POST /api/domains/:id/verify`. Fails with `domain_record_missing` until the record is found. */
    suspend fun verifyDomain(id: String): OwnedDomain =
        client.post("${domainPath(id)}/verify") { timeout { requestTimeoutMillis = 20_000 } }.decode<DomainOnly>().domain

    /**
     * `POST /api/domains/:id/domain-connect`: a page at the DNS provider that adds the record.
     * Fails with `domain_connect_unsupported` when the provider has none.
     */
    suspend fun domainConnect(id: String): String =
        client.post("${domainPath(id)}/domain-connect") { timeout { requestTimeoutMillis = 20_000 } }.decode<SignInPage>().url

    /** `PATCH /api/domains/:id`. */
    suspend fun setDomainVisible(id: String, visible: Boolean): OwnedDomain =
        client.patch(domainPath(id)) { json(Visibility(visible)) }.decode<DomainOnly>().domain

    /** `DELETE /api/domains/:id`. */
    suspend fun removeDomain(id: String) {
        client.delete(domainPath(id))
    }

    private fun path(provider: ConnectionProvider) = "api/connections/${provider.id}"

    private fun domainPath(id: String) = "api/domains/${id.encodeURLPathPart()}"

    private inline fun <reified T : Any> HttpRequestBuilder.json(body: T) {
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    @Serializable
    private data class Providers(
        @Serializable(with = ProviderStateListSerializer::class)
        val providers: List<ProviderState> = emptyList(),
    )

    @Serializable
    private data class ReturnTo(val returnTo: String)

    @Serializable
    private data class SignInPage(val url: String) {
        init {
            require(url.startsWith("https://")) { "Sign-in page must be https, was '$url'" }
        }
    }

    @Serializable
    private data class ProfileLink(val url: String)

    @Serializable
    private data class Visibility(val displayOnProfile: Boolean)

    @Serializable
    private data class Connection(val connection: LinkedAccount)

    @Serializable
    private data class GithubOnly(val github: GithubAccount? = null)

    @Serializable
    private data class NewDomain(val domain: String)

    @Serializable
    private data class DomainOnly(val domain: OwnedDomain)
}

internal object ProviderStateListSerializer : LenientListSerializer<ProviderState>(ProviderState.serializer())
