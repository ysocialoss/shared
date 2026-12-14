package cc.ysocial.shared.dm

import cc.ysocial.shared.network.decode
import io.ktor.client.HttpClient
import io.ktor.client.plugins.onUpload
import io.ktor.client.plugins.timeout
import io.ktor.client.request.headers
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.content.TextContent
import io.ktor.http.encodeURLParameter
import kotlin.time.Clock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * `/api/dms`: the encrypted messages API  Device-scoped calls are signed by a [LocalDevice]
 * (`x-dm-time`, `x-dm-signature` over the method, exact path with
 * query, and a body binding). Encryption and verification are in [DmCrypto]; [DmSession] puts
 * them together.
 *
 * Common failures: `403 dm_device_unverified` (this device isn't approved yet),
 * `403 invalid_dm_device_access` (clock off by more than five minutes),
 * `409 dm_device_roster_changed` (send again with the current devices).
 */
class DmApi(private val client: HttpClient, private val clock: () -> Long = { Clock.System.now().toEpochMilliseconds() }) {

    // ---- Devices ----

    /** The account's devices, including pending ones from the last 15 minutes. */
    suspend fun devices(): List<DirectoryDevice> = call(HttpMethod.Get, "/devices").decode<DeviceList>().devices

    /** Registers this device: the account's first becomes its root, later ones wait for approval. */
    suspend fun register(device: LocalDevice, label: String, kind: String) {
        call(HttpMethod.Post, "/devices", registration(device, label, kind).toString())
    }

    /** Registers a recovery key's device; an active device then approves it ([approve]). */
    suspend fun registerRecovery(device: LocalDevice) {
        val body = buildJsonObject {
            put("id", device.id)
            put("signingKey", device.signingKey)
            put("encryptionKey", device.encryptionKey)
            put("proof", device.proof)
            put("label", "Recovery key")
            put("recovery", true)
        }
        call(HttpMethod.Post, "/devices", body.toString())
    }

    /**
     * Starts a new chat identity with [device] as its root, retiring every earlier device. Only
     * for when every verified device is lost; [previousRootId] is the root being replaced.
     */
    suspend fun reset(device: LocalDevice, label: String, kind: String, previousRootId: String) {
        val body = JsonObject(registration(device, label, kind) + ("previousRootId" to JsonPrimitive(previousRootId)))
        call(HttpMethod.Post, "/devices/reset", body.toString())
    }

    /** Renames or re-types one of the account's devices, signed by [actor]. */
    suspend fun updateDevice(actor: LocalDevice, targetId: String, label: String? = null, kind: String? = null) {
        require(label != null || kind != null)
        signed(HttpMethod.Patch, "/devices/$targetId", actor) {
            label?.let { put("label", it.trim().take(60)) }
            kind?.let { put("kind", it) }
        }
    }

    /** Approves another device of this account, signed by [actor]. */
    suspend fun approve(actor: LocalDevice, target: DeviceKeys) {
        call(HttpMethod.Post, "/devices/${target.id}/approve", deviceAction(actor.id, DmCrypto.signApproval(actor, target)))
    }

    /** Removes one of the account's devices, signed by [actor]. */
    suspend fun revoke(actor: LocalDevice, targetId: String) {
        call(HttpMethod.Post, "/devices/$targetId/revoke", deviceAction(actor.id, DmCrypto.signRevocation(actor, targetId)))
    }

    /** Messages [actor] can open that [targetId] can't yet, 100 at a time, oldest first. */
    suspend fun backfill(actor: LocalDevice, targetId: String, after: String? = null): BackfillPage =
        call(HttpMethod.Get, "/devices/$targetId/backfill?device=${actor.id}" + (after?.let { "&after=$it" } ?: ""), device = actor).decode()

    /** Stores re-wrapped envelopes for [targetId]; returns how many were new. */
    suspend fun uploadEnvelopes(actor: LocalDevice, targetId: String, items: List<EnvelopeItem>): Int {
        return call(HttpMethod.Post, "/devices/$targetId/envelopes", envelopes(actor, items), actor, DmCrypto.envelopeBinding(items))
            .decode<Stored>().stored
    }

    /** Like [backfill], for a group member's device: the group's messages from before they joined. */
    suspend fun groupBackfill(actor: LocalDevice, conversationId: String, targetId: String, after: String? = null): BackfillPage =
        call(
            HttpMethod.Get,
            "/conversations/$conversationId/devices/$targetId/backfill?device=${actor.id}" + (after?.let { "&after=$it" } ?: ""),
            device = actor,
        ).decode()

    /** Like [uploadEnvelopes], for a group member's device. */
    suspend fun uploadGroupEnvelopes(actor: LocalDevice, conversationId: String, targetId: String, items: List<EnvelopeItem>): Int =
        call(
            HttpMethod.Post,
            "/conversations/$conversationId/devices/$targetId/envelopes",
            envelopes(actor, items),
            actor,
            DmCrypto.envelopeBinding(items),
        ).decode<Stored>().stored

    private fun envelopes(actor: LocalDevice, items: List<EnvelopeItem>) = buildJsonObject {
        put("deviceId", actor.id)
        putJsonArray("items") {
            items.forEach { add(buildJsonObject { put("messageId", it.messageId); put("envelope", it.envelope) }) }
        }
    }.toString()

    // ---- Preferences ----

    suspend fun preferences(): DmPreferences = call(HttpMethod.Get, "/preferences").decode()

    /** Read receipts both ways: off hides yours from others and theirs from you. */
    suspend fun setReadReceipts(enabled: Boolean) {
        call(HttpMethod.Put, "/preferences/read-receipts", buildJsonObject { put("enabled", enabled) }.toString())
    }

    /** Turns Messages on or off for the account. Off, nobody can message it. */
    suspend fun setMessaging(device: LocalDevice, enabled: Boolean) {
        val body = buildJsonObject { put("deviceId", device.id); put("enabled", enabled) }
        call(HttpMethod.Put, "/preferences", body.toString(), device, if (enabled) "on" else "off")
    }

    // ---- Conversations ----

    suspend fun conversations(device: LocalDevice): List<Conversation> =
        call(HttpMethod.Get, "/conversations?device=${device.id}", device = device).decode<ConversationList>().conversations

    suspend fun unread(): DmUnread = call(HttpMethod.Get, "/unread").decode()

    /** The messages of a conversation that haven't been read yet, by id. */
    suspend fun unreadMessages(conversationId: String): List<String> =
        call(HttpMethod.Get, "/conversations/$conversationId/unread-messages").decode<Ids>().ids

    /** Marks everything read, in the chats the viewer is in. Requests stay. Sends no receipts. */
    suspend fun readAll(device: LocalDevice) {
        signed(HttpMethod.Put, "/read", device) {}
    }

    /** The conversations the viewer muted, by id. */
    suspend fun muted(): List<String> = call(HttpMethod.Get, "/muted").decode<Ids>().ids

    /** Muted, a conversation sends no notifications and doesn't ring. */
    suspend fun setMuted(conversationId: String, muted: Boolean) {
        call(HttpMethod.Put, "/conversations/$conversationId/mute", buildJsonObject { put("muted", muted) }.toString())
    }

    /** Opens (or finds) the direct chat with [handle]; returns its id and the peer's user id. */
    suspend fun open(handle: String, device: LocalDevice): Pair<String, String?> {
        val normalized = normalizeHandle(handle)
        val body = buildJsonObject { put("handle", normalized); put("deviceId", device.id) }
        val opened = call(HttpMethod.Post, "/conversations", body.toString(), device, binding = normalized).decode<OpenedConversation>()
        return opened.id to opened.peerId
    }

    /** Starts a group with up to 9 others (they're invited); returns its id. */
    suspend fun createGroup(handles: List<String>, name: String?, device: LocalDevice): String =
        signed(HttpMethod.Post, "/conversations", device) {
            putJsonArray("handles") { handles.map(::normalizeHandle).distinct().forEach { add(JsonPrimitive(it)) } }
            put("name", name?.trim()?.takeIf { it.isNotEmpty() }?.let(::JsonPrimitive) ?: JsonNull)
        }.decode<OpenedConversation>().id

    suspend fun context(conversationId: String, device: LocalDevice): ConversationContextResponse =
        call(HttpMethod.Get, "/conversations/$conversationId?device=${device.id}", device = device).decode()

    /** Accepts or declines a message request or group invite. Declining a direct chat blocks it. */
    suspend fun respondToInvite(conversationId: String, device: LocalDevice, accept: Boolean) {
        val response = if (accept) "accepted" else "declined"
        val body = buildJsonObject { put("deviceId", device.id); put("response", response) }
        call(HttpMethod.Post, "/conversations/$conversationId/invite", body.toString(), device, binding = response)
    }

    /** Hides a conversation from the list until a new message arrives. */
    suspend fun close(conversationId: String, device: LocalDevice) {
        call(HttpMethod.Post, "/conversations/$conversationId/close", deviceOnly(device), device, binding = "close")
    }

    /** Undoes declining a direct chat (only the person who declined can). */
    suspend fun unblock(conversationId: String, device: LocalDevice) {
        call(HttpMethod.Post, "/conversations/$conversationId/unblock", deviceOnly(device), device, binding = "unblock")
    }

    // ---- Groups (owners) ----

    suspend fun rename(conversationId: String, name: String?, device: LocalDevice) {
        signed(HttpMethod.Put, "/conversations/$conversationId", device) {
            put("name", name?.trim()?.takeIf { it.isNotEmpty() }?.let(::JsonPrimitive) ?: JsonNull)
        }
    }

    suspend fun addMembers(conversationId: String, handles: List<String>, device: LocalDevice) {
        signed(HttpMethod.Post, "/conversations/$conversationId/members", device) {
            putJsonArray("handles") { handles.map(::normalizeHandle).distinct().forEach { add(JsonPrimitive(it)) } }
        }
    }

    suspend fun removeMember(conversationId: String, userId: String, device: LocalDevice) {
        signed(HttpMethod.Delete, "/conversations/$conversationId/members/$userId", device) {}
    }

    /** Makes [userId] an owner too. Groups can have several owners; this can't be undone by another owner. */
    suspend fun makeOwner(conversationId: String, userId: String, device: LocalDevice) {
        signed(HttpMethod.Put, "/conversations/$conversationId/members/$userId/role", device) { put("role", "owner") }
    }

    suspend fun leave(conversationId: String, device: LocalDevice) {
        signed(HttpMethod.Post, "/conversations/$conversationId/leave", device) {}
    }

    // ---- Messages ----

    /** The newest page, or the page [before] / [after] a sequence number. Oldest first. */
    suspend fun messages(conversationId: String, device: LocalDevice, before: String? = null, after: String? = null): MessagePage {
        val cursor = when {
            before != null -> "&before=$before"
            after != null -> "&after=$after"
            else -> ""
        }
        return call(HttpMethod.Get, "/conversations/$conversationId/messages?device=${device.id}$cursor", device = device).decode()
    }

    suspend fun message(conversationId: String, messageId: String, device: LocalDevice): WireMessage =
        call(HttpMethod.Get, "/conversations/$conversationId/messages/$messageId?device=${device.id}", device = device)
            .decode<SingleMessage>().message

    /** Marks up to 40 messages read (clears notifications, sends receipts). */
    suspend fun read(conversationId: String, device: LocalDevice, messageIds: List<String>) {
        if (messageIds.isEmpty()) return
        val ids = messageIds.takeLast(40)
        val body = buildJsonObject {
            put("deviceId", device.id)
            putJsonArray("messageIds") { ids.forEach { add(JsonPrimitive(it)) } }
        }
        call(HttpMethod.Put, "/conversations/$conversationId/read", body.toString(), device, Json.encodeToString(ListSerializer(String.serializer()), ids))
    }

    /** Sends an encrypted message; the signature inside authenticates it. Retrying the same message is safe. */
    suspend fun send(conversationId: String, message: EncryptedMessage) {
        call(HttpMethod.Post, "/conversations/$conversationId/messages", bodyJson.encodeToString(EncryptedMessage.serializer(), message))
    }

    /** Replaces one of the viewer's messages with a new encryption under the same id. */
    suspend fun edit(conversationId: String, message: EncryptedMessage) {
        val body = bodyJson.encodeToString(EncryptedMessage.serializer(), message.copy(attachmentId = null))
        call(HttpMethod.Put, "/conversations/$conversationId/messages/${message.id}", body)
    }

    /** Deletes a message for everyone (the sender's own; group owners can delete any). */
    suspend fun remove(conversationId: String, messageId: String) {
        call(HttpMethod.Delete, "/conversations/$conversationId/messages/$messageId")
    }

    /** Sets the viewer's reaction (one emoji), or removes it with null. */
    suspend fun react(conversationId: String, messageId: String, emoji: String?) {
        val body = buildJsonObject { put("emoji", emoji?.let(::JsonPrimitive) ?: JsonNull) }
        call(HttpMethod.Put, "/conversations/$conversationId/messages/$messageId/reaction", body.toString())
    }

    /** Votes for a poll option (0-based), or removes the vote with null. */
    suspend fun vote(conversationId: String, messageId: String, option: Int?) {
        val body = buildJsonObject { put("option", option?.let(::JsonPrimitive) ?: JsonNull) }
        call(HttpMethod.Put, "/conversations/$conversationId/messages/$messageId/vote", body.toString())
    }

    // ---- Attachments ----

    /**
     * Uploads an encrypted attachment ([DmCrypto.encryptFile]) under [attachmentId]; send the
     * message with that id within 50 minutes. [onProgress] gets 0..1.
     */
    suspend fun upload(
        conversationId: String,
        device: LocalDevice,
        attachmentId: String,
        data: ByteArray,
        onProgress: (Float) -> Unit = {},
    ): String {
        val path = "/conversations/$conversationId/attachments?device=${device.id}"
        val signature = DmCrypto.deviceAccess(device, "POST", "/api/dms$path", attachmentId, clock())
        client.request("api/dms$path") {
            method = HttpMethod.Post
            headers {
                signature.forEach { (name, value) -> append(name, value) }
                append("X-DM-Attachment-Id", attachmentId)
            }
            setBody(ByteArrayContent(data, ContentType.Application.OctetStream))
            timeout { requestTimeoutMillis = TRANSFER_TIMEOUT_MS }
            onUpload { sent, total -> if (total != null && total > 0) onProgress(sent.toFloat() / total) }
        }
        return attachmentId
    }

    /** The encrypted bytes of an attachment; open them with [DmCrypto.decryptFile]. */
    suspend fun download(conversationId: String, attachmentId: String): ByteArray =
        client.request("api/dms/conversations/$conversationId/attachments/$attachmentId") {
            method = HttpMethod.Get
            timeout { requestTimeoutMillis = TRANSFER_TIMEOUT_MS }
        }.readRawBytes()

    // ---- Link previews ----

    /** A preview card for an https link, or null when the site has none. */
    suspend fun linkPreview(url: String): LinkPreview? =
        call(HttpMethod.Get, "/link-preview?url=${url.encodeURLParameter()}").decode<LinkPreviewList>().previews.firstOrNull()

    /** The API path of a preview's image or icon (needs the session, like the other calls). */
    fun linkPreviewAssetPath(kind: String, url: String, key: String): String {
        require(kind == "image" || kind == "icon")
        return "/api/dms/link-preview-$kind?url=${url.encodeURLParameter()}&key=${key.encodeURLParameter()}"
    }

    /** A preview's image or icon bytes (the request carries the session). */
    suspend fun linkPreviewAsset(kind: String, url: String, key: String): ByteArray =
        client.request(linkPreviewAssetPath(kind, url, key).removePrefix("/")) { method = HttpMethod.Get }.readRawBytes()

    // ---- Notifications ----

    /** The message a `dm_message` notification is about, or null if it can't be previewed. */
    suspend fun notificationPreview(notificationId: String, device: LocalDevice): NotificationPreview? {
        val response = call(HttpMethod.Get, "/notification-previews/$notificationId?device=${device.id}", device = device)
        return if (response.status == HttpStatusCode.NoContent) null else response.decode()
    }

    // ---- Helpers ----

    private fun normalizeHandle(handle: String) = handle.trim().removePrefix("@").lowercase()

    private fun registration(device: LocalDevice, label: String, kind: String) = buildJsonObject {
        put("id", device.id)
        put("label", label.trim().take(60).ifEmpty { "Phone" })
        put("kind", kind)
        put("encryptionKey", device.encryptionKey)
        put("signingKey", device.signingKey)
        put("proof", device.proof)
    }

    private fun deviceAction(actorId: String, signature: String) =
        buildJsonObject { put("actorId", actorId); put("signature", signature) }.toString()

    private fun deviceOnly(device: LocalDevice) = buildJsonObject { put("deviceId", device.id) }.toString()

    /** Group and device management: the exact JSON body sent is also what's signed. */
    private suspend fun signed(
        method: HttpMethod,
        path: String,
        device: LocalDevice,
        fields: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit,
    ): HttpResponse {
        val body = buildJsonObject {
            fields()
            put("deviceId", device.id)
        }.toString()
        return call(method, path, body, device, binding = body)
    }

    private suspend fun call(
        method: HttpMethod,
        path: String,
        body: String? = null,
        device: LocalDevice? = null,
        binding: String = "",
    ): HttpResponse {
        val signed = device?.let { DmCrypto.deviceAccess(it, method.value, "/api/dms$path", binding, clock()) }
        return client.request("api/dms$path") {
            this.method = method
            signed?.let { headers { it.forEach { (name, value) -> append(name, value) } } }
            if (body != null) setBody(TextContent(body, ContentType.Application.Json))
        }
    }

    @Serializable
    private data class Stored(val stored: Int)

    @Serializable
    private data class Ids(val ids: List<String> = emptyList())

    private companion object {
        const val TRANSFER_TIMEOUT_MS = 5 * 60_000L
        // The server's schema has no nulls for optional fields such as attachmentId.
        val bodyJson = Json { explicitNulls = false }
    }
}
