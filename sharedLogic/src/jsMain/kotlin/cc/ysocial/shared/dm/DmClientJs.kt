@file:OptIn(ExperimentalUuidApi::class)

package cc.ysocial.shared.dm

import cc.ysocial.shared.api.DmEvent
import cc.ysocial.shared.api.DmSocket
import cc.ysocial.shared.api.abortablePromise
import cc.ysocial.shared.api.bytesOf
import cc.ysocial.shared.api.fromPlain
import cc.ysocial.shared.api.plainObject
import cc.ysocial.shared.api.toPlain
import cc.ysocial.shared.api.uint8Array
import cc.ysocial.shared.api.watch
import cc.ysocial.shared.api.webClient
import cc.ysocial.shared.contract.User
import kotlin.js.JsName
import kotlin.js.JsStatic
import kotlin.js.Promise
import kotlinx.browser.window
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.await
import kotlinx.serialization.builtins.ListSerializer
import web.abort.AbortSignal

/**
 * End-to-end encrypted messages for JS/TypeScript, for one signed-in account: [DmSession],
 * [DmApi] and [DmSocket] behind one object. Create it with `DmClient.create(userId, store)`, then
 * call `deviceState()` first: it sets up this browser's device, which every other call uses.
 *
 * `store` keeps this device's private keys and the security codes it trusts. It is
 * `{ get(key), put(key, value), remove(key) }` over strings; each may return a value or a
 * promise. Keep it private and persistent (e.g. IndexedDB); losing it loses the device.
 *
 * Results are plain objects: devices, conversations and members in the API's JSON shape, the rest
 * as described on each call. A message `payload` is `{ text, replyTo, gif, poll, voice, file }`
 * with `null` for missing parts. Failures reject with an `ApiError`, a `DeviceTrustException` when
 * something fails verification, or a `RecoveryFileException` with a sentence for the user. A call
 * made before `deviceState()` or after `dispose()` rejects with an `IllegalStateException`; an
 * empty or too long message with an `IllegalArgumentException`; a plain object of the wrong shape
 * with a `SerializationException`.
 */
@JsExport
@JsName("DmClient")
class DmClientJs private constructor(val userId: String, store: dynamic) {
    private val scope = MainScope()
    private val client = webClient()
    private val api = DmApi(client)
    private val session = DmSession(api, DmTrust(JsDmStore(store)), userId)
    private val socket = DmSocket(client, window.location.origin)

    private var state: DeviceState? = null
    private var label: String? = null
    private var kind: String? = null
    private var recoveryKey: RecoveryKey? = null
    private val contexts = mutableMapOf<String, ConversationContext>()

    /**
     * Per conversation, sender devices still without keys right after a reload, e.g. those of
     * a peer whose identity changed. Their messages stay unreadable; reloading again for them
     * would only cost another round trip on every page.
     */
    private val unreadable = mutableMapOf<String, MutableSet<String>>()

    private val device: LocalDevice
        get() = state?.device() ?: throw notSetUp()

    private fun notSetUp() = IllegalStateException("Call DmClient.deviceState() first")

    // ---- This device ----

    /**
     * Finds or creates this browser's device and registers it. Resolves to `{ state, deviceId, ... }`:
     *
     * - `"pending"`: waiting for another device to approve it; both show `requestCode`. `root` is the account's root device.
     * - `"confirm"`: approved; the user compares `code` with another device, then `confirmOwnIdentity()`.
     *   `expected` is the code it replaces, if one was trusted before.
     * - `"revoked"`: this device was removed; `forgetDevice()` and start again.
     * - `"deviceLimit"`: the account has 8 devices; remove one, or `resetIdentity` from `root`.
     * - `"ready"`: `devices`, `requests` (`{ device, code }[]` waiting for this one's approval),
     *   `recoveryRequired` (save a recovery key first), `recovery`, `verified`, `backfillTargets`
     *   and `ownCode`, the account's security code.
     */
    fun deviceState(label: String, kind: String): Promise<dynamic> = promise {
        this.label = label
        this.kind = kind
        refreshState(label, kind)
    }

    /** The user checked that the codes match on both devices (state `"confirm"`). */
    fun confirmOwnIdentity(): Promise<Unit> = promise {
        val confirm = state as? DeviceState.Confirm ?: throw IllegalStateException("The device state is not \"confirm\"")
        session.confirmOwnIdentity(confirm)
    }

    /** Approves another device after the user compared its code; [request] is one of `requests`. */
    fun approve(request: dynamic): Promise<Unit> = promise {
        session.approve(device, ApprovalRequest(directoryDevice(request.device), request.code as String))
    }

    /** Drops this device's keys after it was removed, so `deviceState()` sets up a new one. */
    fun forgetDevice(): Promise<Unit> = promise {
        session.forgetDevice(device)
        state = null
        recoveryKey = null
        clearContexts()
    }

    /** The account's devices, pending ones included. Resolves to `DirectoryDevice[]`. */
    fun devices(signal: AbortSignal? = null): Promise<dynamic> =
        promise(signal) { toPlain(ListSerializer(DirectoryDevice.serializer()), api.devices()) }

    fun renameDevice(targetId: String, label: String): Promise<Unit> = promise { session.renameDevice(device, targetId, label) }

    /** Removes another device (or an old recovery key) from the account. */
    fun revokeDevice(targetId: String): Promise<Unit> = promise { session.revokeDevice(device, targetId) }

    // ---- Recovery and reset ----

    /**
     * Makes a new recovery key. Resolves to `{ file, fileName }`: have the user save `file`, then
     * call `activateRecovery`. Nothing is sent before that.
     */
    fun prepareRecovery(): Promise<dynamic> = promise {
        val key = session.prepareRecovery()
        recoveryKey = key
        plainObject("file" to key.file, "fileName" to RecoveryKey.FILE_NAME)
    }

    /** Registers the key from `prepareRecovery`; [replacing] (the previous `recovery` device) is removed. */
    fun activateRecovery(replacing: dynamic = null): Promise<Unit> = promise {
        val key = recoveryKey ?: throw IllegalStateException("Call DmClient.prepareRecovery() first")
        session.activateRecovery(device, key, if (replacing == null) null else directoryDevice(replacing))
        recoveryKey = null
    }

    /**
     * Approves this pending device with a recovery key file's text and copies the history to it.
     * Resolves to the device's new state, as `deviceState()` does.
     */
    fun restoreFromRecovery(fileText: String): Promise<dynamic> = promise {
        session.restoreFromRecovery(device, fileText)
        refreshState(label ?: throw notSetUp(), kind ?: throw notSetUp())
    }

    /**
     * Starts a new chat identity from this device when every verified device is lost; [previousRoot]
     * is the `root` device being replaced. Earlier history stops working. Resolves to the device's
     * new state, as `deviceState()` does.
     */
    fun resetIdentity(label: String, kind: String, previousRoot: dynamic): Promise<dynamic> = promise {
        session.resetIdentity(device, label, kind, directoryDevice(previousRoot))
        clearContexts()
        this.label = label
        this.kind = kind
        refreshState(label, kind)
    }

    /**
     * Shares the history this device can read with [target] (one of `backfillTargets`).
     * [onShared] gets the running count. Resolves to how many messages were shared.
     */
    fun backfill(target: dynamic, onShared: ((Int) -> Unit)? = null): Promise<Int> = promise {
        session.backfill(device, directoryDevice(target)) { onShared?.invoke(it) }
    }

    // ---- Preferences ----

    /** Resolves to `{ enabled, readReceipts }`. */
    fun preferences(signal: AbortSignal? = null): Promise<dynamic> =
        promise(signal) { toPlain(DmPreferences.serializer(), api.preferences()) }

    /** Read receipts both ways: off hides yours from others and theirs from you. */
    fun setReadReceipts(enabled: Boolean): Promise<Unit> = promise { api.setReadReceipts(enabled) }

    /** Turns Messages on or off for the account. */
    fun setMessaging(enabled: Boolean): Promise<Unit> = promise { api.setMessaging(device, enabled) }

    /** Resolves to `{ unread, requests }`. Doesn't need `deviceState()`. */
    fun unread(signal: AbortSignal? = null): Promise<dynamic> = promise(signal) { toPlain(DmUnread.serializer(), api.unread()) }

    // ---- Conversations ----

    /** Resolves to `Conversation[]`. */
    fun conversations(signal: AbortSignal? = null): Promise<dynamic> =
        promise(signal) { toPlain(ListSerializer(Conversation.serializer()), session.conversations(device)) }

    /** Opens (or finds) the direct chat with [handle]. Resolves to its id. */
    fun open(handle: String): Promise<String> = promise { session.open(device, handle) }

    /**
     * People to share with: peers of direct chats the viewer can write to now, most recent first.
     * Resolves to `User[]`.
     */
    fun recentContacts(limit: Int = 6, signal: AbortSignal? = null): Promise<dynamic> =
        promise(signal) { toPlain(ListSerializer(User.serializer()), session.recentContacts(device, limit)) }

    /** Opens the direct chat with [handle] and sends it [text], e.g. a shared link. Resolves to the chat's id. */
    fun sendText(handle: String, text: String): Promise<String> = promise { session.sendText(device, handle, text) }

    /** Starts a group with up to 9 others, who are invited. Resolves to its id. */
    fun createGroup(handles: Array<String>, name: String? = null): Promise<String> =
        promise { api.createGroup(handles.toList(), name, device) }

    /**
     * Loads and verifies a conversation's members and devices; call it again after a socket
     * `conversation` event with `roster: true`. Resolves to `{ id, isGroup, name, self, members,
     * former, people, unreachable, inviteStatus, invitedBy, requestSent, selfOptedOut,
     * peerOptedOut, peer, peerCode, awaitingAnswer }`. Each of `people` is `{ member, trusted,
     * securityCode, devices, changedIdentity }`; `changedIdentity` (`{ code, known }`) is set when a
     * code went back to one replaced before, and sending to them fails.
     */
    fun context(conversationId: String, signal: AbortSignal? = null): Promise<dynamic> =
        promise(signal) { contextToPlain(loadContext(conversationId)) }

    /** Accepts or declines a message request or group invite. Declining a direct chat blocks it. */
    fun respondToInvite(conversationId: String, accept: Boolean): Promise<Unit> =
        promise { api.respondToInvite(conversationId, device, accept) }

    /** Hides a conversation until a new message arrives. */
    fun close(conversationId: String): Promise<Unit> = promise { api.close(conversationId, device) }

    /** Undoes declining a direct chat. */
    fun unblock(conversationId: String): Promise<Unit> = promise { api.unblock(conversationId, device) }

    fun rename(conversationId: String, name: String?): Promise<Unit> = promise { api.rename(conversationId, name, device) }

    fun addMembers(conversationId: String, handles: Array<String>): Promise<Unit> =
        promise { api.addMembers(conversationId, handles.toList(), device) }

    fun removeMember(conversationId: String, userId: String): Promise<Unit> =
        promise { api.removeMember(conversationId, userId, device) }

    /** Makes [userId] an owner too; it can't be undone by another owner. */
    fun makeOwner(conversationId: String, userId: String): Promise<Unit> =
        promise { api.makeOwner(conversationId, userId, device) }

    fun leave(conversationId: String): Promise<Unit> = promise {
        api.leave(conversationId, device)
        contexts.remove(conversationId)
        unreadable.remove(conversationId)
    }

    // ---- Messages ----

    /**
     * The newest page of messages, or the page [before] / [after] a `sequence`, oldest first.
     * Resolves to `{ messages, more }`. Each message is `{ id, senderId, sequence, createdAt,
     * editedAt, reactions, votes, readBy, system, payload }`; `payload` is `null` when this device
     * can't read it or it's a system event.
     */
    fun messages(conversationId: String, before: String? = null, after: String? = null, signal: AbortSignal? = null): Promise<dynamic> =
        promise(signal) {
            val page = api.messages(conversationId, device, before, after)
            val context = contextFor(conversationId, page.messages)
            plainObject(
                "messages" to session.decrypt(context, device, page.messages).map(::messageToPlain).toTypedArray(),
                "more" to page.more,
            )
        }

    /** Loads one message again, e.g. after an edit, reaction or vote. */
    fun message(conversationId: String, messageId: String, signal: AbortSignal? = null): Promise<dynamic> =
        promise(signal) {
            val wire = api.message(conversationId, messageId, device)
            messageToPlain(session.decrypt(contextFor(conversationId, listOf(wire)), device, listOf(wire)).single())
        }

    /**
     * Encrypts [payload] for every current device in the conversation and sends it. Pass the same
     * [messageId] (a UUID) when retrying. Resolves to `{ id, context }`, the context it was sent with.
     */
    fun send(conversationId: String, payload: dynamic, messageId: String? = null): Promise<dynamic> = promise {
        val id = messageId ?: Uuid.random().toString()
        val context = session.send(conversationId, device, payloadFromPlain(payload), id)
        contexts[conversationId] = context
        plainObject("id" to id, "context" to contextToPlain(context))
    }

    /** Replaces one of the viewer's messages with [payload]. */
    fun edit(conversationId: String, messageId: String, payload: dynamic): Promise<Unit> =
        promise { session.edit(conversationId, device, messageId, payloadFromPlain(payload).encode()) }

    /** Deletes a message for everyone (the sender's own; group owners can delete any). */
    fun remove(conversationId: String, messageId: String): Promise<Unit> = promise { api.remove(conversationId, messageId) }

    /** Sets the viewer's reaction (one emoji), or removes it with `null`. */
    fun react(conversationId: String, messageId: String, emoji: String?): Promise<Unit> =
        promise { api.react(conversationId, messageId, emoji) }

    /** Votes for a poll option (0-based), or removes the vote with `null`. */
    fun vote(conversationId: String, messageId: String, option: Int?): Promise<Unit> =
        promise { api.vote(conversationId, messageId, option) }

    /** Marks messages read (the last 40 of [messageIds]): clears notifications, sends receipts. */
    fun read(conversationId: String, messageIds: Array<String>): Promise<Unit> =
        promise { api.read(conversationId, device, messageIds.toList()) }

    // ---- Attachments ----

    /**
     * Encrypts and uploads a file (`File`, `Blob`, `ArrayBuffer` or `Uint8Array`, up to 25 MB).
     * [name] and [mime] default to the `File`'s. [onProgress] gets 0 to 1. Resolves to the
     * payload's `file`; send it within 50 minutes.
     */
    fun uploadFile(
        conversationId: String,
        data: dynamic,
        name: String? = null,
        mime: String? = null,
        width: Int? = null,
        height: Int? = null,
        onProgress: ((Double) -> Unit)? = null,
    ): Promise<dynamic> = promise {
        val fileName = name ?: (data.name as? String) ?: "file"
        val type = mime ?: (data.type as? String)?.takeIf { it.isNotEmpty() } ?: "application/octet-stream"
        val file = session.uploadFile(conversationId, device, bytesOf(data), fileName, type, width, height) {
            onProgress?.invoke(it.toDouble())
        }
        toPlain(FilePlain.serializer(), FilePlain.of(file))
    }

    /**
     * Encrypts and uploads a recording of [seconds]; [wave] holds bar heights from 0 to 1.
     * Resolves to the payload's `voice`.
     */
    fun uploadVoice(
        conversationId: String,
        data: dynamic,
        mime: String,
        seconds: Double,
        wave: Array<Double>? = null,
        onProgress: ((Double) -> Unit)? = null,
    ): Promise<dynamic> = promise {
        val voice = session.uploadVoice(conversationId, device, bytesOf(data), mime, seconds, wave?.toList()) {
            onProgress?.invoke(it.toDouble())
        }
        toPlain(VoicePlain.serializer(), VoicePlain.of(voice))
    }

    /** Downloads and decrypts a payload's `file`. Resolves to a `Uint8Array`. */
    fun downloadFile(conversationId: String, file: dynamic, signal: AbortSignal? = null): Promise<dynamic> =
        promise(signal) { uint8Array(session.downloadFile(conversationId, fileFromPlain(file))) }

    /** Downloads and decrypts a payload's `voice`. Resolves to a `Uint8Array`. */
    fun downloadVoice(conversationId: String, voice: dynamic, signal: AbortSignal? = null): Promise<dynamic> =
        promise(signal) { uint8Array(session.downloadVoice(conversationId, voiceFromPlain(voice))) }

    // ---- Link previews and notifications ----

    /**
     * A preview card for an https link: `{ kind, href, title, description, siteName, imageKey,
     * iconKey }`, or `null`. Load its image or icon from `linkPreviewAssetPath`.
     */
    fun linkPreview(url: String, signal: AbortSignal? = null): Promise<dynamic> =
        promise(signal) { api.linkPreview(url)?.let { toPlain(LinkPreview.serializer(), it) } }

    /** The path of a link preview's image ([kind] `"image"`) or icon (`"icon"`). */
    fun linkPreviewAssetPath(kind: String, url: String, key: String): String = api.linkPreviewAssetPath(kind, url, key)

    /**
     * Decrypts the message a `dm_message` notification is about. Resolves to
     * `{ conversationId, group, author: { displayName, handle }, payload }`, or `null` when this
     * device can't read it or the sender doesn't verify.
     */
    fun openNotification(notificationId: String): Promise<dynamic> = promise {
        session.openNotification(notificationId, device)?.let {
            plainObject(
                "conversationId" to it.conversationId,
                "group" to it.group,
                "author" to toPlain(PreviewAuthor.serializer(), it.author),
                "payload" to payloadToPlain(it.payload),
            )
        }
    }

    // ---- Live ----

    /**
     * Connects to the DM socket, reconnecting with backoff, until the returned function is called.
     * [onEvent] gets `{ type: "ready" }` once connected (messages missed meanwhile aren't replayed,
     * so reload), `{ type: "offline" }` when it drops, and the server's frames as sent, e.g.
     * `{ type: "conversation", id, roster, ... }` or `{ type: "typing", id, userId }`. [onError]
     * gets an `ApiError` (401 or 403) when the account may not connect.
     */
    fun watch(onEvent: (dynamic) -> Unit, onError: ((Throwable) -> Unit)? = null): () -> Unit =
        if (!scope.isActive) ({}) else scope.watch(socket.events(), onEvent, onError) { event ->
            when (event) {
                DmEvent.Ready -> plainObject("type" to "ready")
                is DmEvent.Disconnected -> plainObject("type" to "offline")
                is DmEvent.Event -> toPlain(event.payload)
            }
        }

    /** Tells the other members that the viewer is typing. Dropped while the socket is offline. */
    fun typing(conversationId: String) = socket.typing(conversationId)

    /**
     * Stops every watch and pending call, e.g. on sign-out. Later calls reject and `watch()`
     * does nothing; create a new client to continue.
     */
    fun dispose() {
        scope.cancel()
        clearContexts()
    }

    // ---- Helpers ----

    private suspend fun refreshState(label: String, kind: String): dynamic {
        val next = session.deviceState(label, kind)
        state = next
        return stateToPlain(next, (next as? DeviceState.Ready)?.let(session::ownCode))
    }

    private suspend fun loadContext(conversationId: String): ConversationContext {
        val context = session.context(conversationId, device)
        contexts[conversationId] = context
        unreadable.remove(conversationId)
        return context
    }

    /**
     * The context to decrypt [messages] with: the cached one, loaded again once when a sender
     * device it doesn't know may have joined since.
     */
    private suspend fun contextFor(conversationId: String, messages: List<WireMessage>): ConversationContext {
        val cached = contexts[conversationId]
        val known = unreadable[conversationId].orEmpty()
        val senders = messages.filter { it.kind != "system" }.map { it.senderDeviceId }.toSet()
        val missing = senders.filter { (cached == null || it !in cached.senderKeys) && it !in known }
        if (cached != null && missing.isEmpty()) return cached
        val fresh = loadContext(conversationId)
        val stillMissing = senders.filter { it !in fresh.senderKeys }
        if (stillMissing.isNotEmpty()) unreadable[conversationId] = stillMissing.toMutableSet()
        return fresh
    }

    private fun clearContexts() {
        contexts.clear()
        unreadable.clear()
    }

    private fun <T> promise(signal: AbortSignal? = null, block: suspend () -> T): Promise<T> =
        if (scope.isActive) scope.abortablePromise(signal, block)
        else Promise.reject(IllegalStateException("This DmClient is closed")).unsafeCast<Promise<T>>()

    companion object {
        /** A client for the signed-in account [userId], keeping its keys in [store] (see `DmClient`). */
        @JsStatic
        fun create(userId: String, store: dynamic): DmClientJs = DmClientJs(userId, store)

        /** The name to save a recovery key file under. */
        @JsStatic
        val RECOVERY_FILE_NAME: String = RecoveryKey.FILE_NAME

        /** How many messages a chat request can hold before the other person accepts it. */
        @JsStatic
        val REQUEST_LIMIT: Int = DmSession.REQUEST_LIMIT

        /**
         * `recentContacts` from already loaded `Conversation[]` (e.g. the conversation list), so a
         * share menu can show people right away. Returns `User[]`.
         */
        @JsStatic
        fun recentContactsOf(conversations: dynamic, userId: String, limit: Int = 6): dynamic =
            toPlain(
                ListSerializer(User.serializer()),
                DmSession.recentContacts(fromPlain(ListSerializer(Conversation.serializer()), conversations), userId, limit),
            )

        /** Joined group chats to share to, most recent first, from already loaded `Conversation[]`. Returns `Conversation[]`. */
        @JsStatic
        fun recentGroupsOf(conversations: dynamic, limit: Int = 6): dynamic =
            toPlain(
                ListSerializer(Conversation.serializer()),
                DmSession.recentGroups(fromPlain(ListSerializer(Conversation.serializer()), conversations), limit),
            )

        /** What sharing [link] sends: with a [note], the note and the link below it. */
        @JsStatic
        fun shareText(link: String, note: String = ""): String = DmSession.shareText(link, note)

        /** How long a note added to a shared link can be. */
        @JsStatic
        val SHARE_NOTE_MAX: Int = DmSession.SHARE_NOTE_MAX

        /** A security code in groups of four, as shown to people. */
        @JsStatic
        fun formatCode(code: String): String = DmCrypto.formatCode(code)

        /** A one-line description of a message [payload], e.g. for a reply quote. */
        @JsStatic
        fun summary(payload: dynamic): String = payloadFromPlain(payload).summary()

        /** Whether a message [payload] has anything to send. */
        @JsStatic
        fun hasContent(payload: dynamic): Boolean = payloadFromPlain(payload).hasContent

        /** A display-safe file name: no paths, control or format characters. */
        @JsStatic
        fun cleanFileName(name: String): String = DmPayload.cleanFileName(name)
    }
}

/** A JS store object (`get`, `put`, `remove`, each returning a value or a promise) as a [DmStore]. */
private class JsDmStore(private val store: dynamic) : DmStore {
    override suspend fun get(key: String): String? = settle(store.get(key)) as? String

    override suspend fun put(key: String, value: String) {
        settle(store.put(key, value))
    }

    override suspend fun remove(key: String) {
        settle(store.remove(key))
    }

    private suspend fun settle(value: dynamic): dynamic =
        js("Promise").resolve(value).unsafeCast<Promise<dynamic>>().await()
}

private fun DeviceState.device(): LocalDevice = when (this) {
    is DeviceState.Pending -> device
    is DeviceState.Confirm -> device
    is DeviceState.Revoked -> device
    is DeviceState.DeviceLimit -> device
    is DeviceState.Ready -> device
}

private fun directoryDevice(value: dynamic): DirectoryDevice = fromPlain(DirectoryDevice.serializer(), value)
