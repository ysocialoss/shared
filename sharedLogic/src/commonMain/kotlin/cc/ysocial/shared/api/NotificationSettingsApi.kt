package cc.ysocial.shared.api

import cc.ysocial.shared.contract.serialization.LenientListSerializer
import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The kinds of notification that can be turned off. */
@Serializable
enum class NotificationSetting {
    @SerialName("like")
    Like,

    @SerialName("reply")
    Reply,

    @SerialName("mention")
    Mention,

    @SerialName("repost")
    Repost,

    @SerialName("friends_repost")
    FriendsRepost,

    @SerialName("quote")
    Quote,

    @SerialName("dm_message")
    Message,

    @SerialName("dm_invite")
    MessageInvite,

    @SerialName("voice_chat_invite")
    VoiceChatInvite,

    @SerialName("follow")
    Follow,

    @SerialName("friend")
    Friend,
}

/**
 * What the server knows about push: its VAPID [publicKey] (null when push is off there), whether
 * the asked endpoint is [subscribed], and whether previews are hidden on all devices.
 */
@Serializable
data class PushConfig(
    val publicKey: String? = null,
    val subscribed: Boolean = false,
    val hideContent: Boolean = false,
)

/** Where the server sends this device's Web Push messages, and the keys to encrypt them with. */
@Serializable
data class PushSubscription(val endpoint: String, val keys: PushKeys)

/** Both base64url without padding. */
@Serializable
data class PushKeys(val p256dh: String, val auth: String)

/** Which notifications the viewer gets and how. Needs an approved account. */
class NotificationSettingsApi(private val client: HttpClient) {

    /** `GET /api/notifications/preferences`: the kinds that are turned off. */
    suspend fun muted(): Set<NotificationSetting> =
        client.get("api/notifications/preferences").decode<Preferences>().mutedKinds.toSet()

    /** `PATCH /api/notifications/preferences`. Returns the kinds that are off afterwards. */
    suspend fun setEnabled(kind: NotificationSetting, enabled: Boolean): Set<NotificationSetting> =
        client.patch("api/notifications/preferences") { json(PreferenceChange(kind, enabled)) }
            .decode<Preferences>().mutedKinds.toSet()

    /** `PATCH /api/notifications/previews`: hides what notifications are about, on every device. */
    suspend fun setContentHidden(hidden: Boolean) {
        client.patch("api/notifications/previews") { json(Previews(hidden)) }
    }

    /** `GET /api/notifications/push`, for this device's [endpoint] if it has one. */
    suspend fun pushConfig(endpoint: String? = null): PushConfig =
        client.get("api/notifications/push") { endpoint?.let { parameter("endpoint", it) } }.decode()

    /** `PUT /api/notifications/push`: sends this device's notifications to [subscription]. */
    suspend fun subscribe(subscription: PushSubscription) {
        client.put("api/notifications/push") { json(subscription) }
    }

    /** `DELETE /api/notifications/push`: stops sending to [endpoint]. */
    suspend fun unsubscribe(endpoint: String) {
        client.delete("api/notifications/push") { json(Endpoint(endpoint)) }
    }

    private inline fun <reified T : Any> HttpRequestBuilder.json(body: T) {
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    @Serializable
    private data class Preferences(
        @Serializable(with = NotificationSettingListSerializer::class)
        val mutedKinds: List<NotificationSetting> = emptyList(),
    )

    @Serializable
    private data class PreferenceChange(val kind: NotificationSetting, val enabled: Boolean)

    @Serializable
    private data class Previews(val hideContent: Boolean)

    @Serializable
    private data class Endpoint(val endpoint: String)
}

internal object NotificationSettingListSerializer :
    LenientListSerializer<NotificationSetting>(NotificationSetting.serializer())
