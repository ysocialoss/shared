@file:OptIn(ExperimentalUuidApi::class)

package cc.ysocial.shared.dm

import cc.ysocial.shared.contract.User
import cc.ysocial.shared.network.ApiError
import kotlin.time.Instant
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Where this app's DM device stands for the signed-in account. */
sealed interface DeviceState {
    /** Registered, waiting for another device of the account to approve it. Both show [requestCode]. */
    data class Pending(val device: LocalDevice, val requestCode: String, val root: DirectoryDevice) : DeviceState

    /**
     * Approved, but this app hasn't confirmed the account's security code yet ([code], which
     * matches the other device's). [expected] is the code it replaces, if one was pinned.
     */
    data class Confirm(val device: LocalDevice, val root: DirectoryDevice, val code: String, val expected: String?) : DeviceState

    /** This device was removed from the account. */
    data class Revoked(val device: LocalDevice) : DeviceState

    /** The account has 8 devices; one must be removed first (or the identity reset from here). */
    data class DeviceLimit(val device: LocalDevice, val root: DirectoryDevice?) : DeviceState

    /** Ready to message. [requests] are other devices waiting for this one's approval. */
    data class Ready(
        val device: LocalDevice,
        val devices: List<DirectoryDevice>,
        val requests: List<ApprovalRequest>,
        /** This device started the account's chat identity and must save a recovery key first. */
        val recoveryRequired: Boolean = false,
    ) : DeviceState {
        /** The account's active recovery key, if one was saved. */
        val recovery: DirectoryDevice? get() = devices.firstOrNull { it.recovery && it.revokedAt == null && it.approval != null }

        /** Verified devices other than recovery keys, this one included. */
        val verified: List<DirectoryDevice> get() = devices.filter { (it.root || it.approval != null) && it.revokedAt == null && !it.recovery }

        /** Other verified devices (recovery keys included) that may be missing older messages. */
        val backfillTargets: List<DirectoryDevice>
            get() = devices.filter { it.id != device.id && (it.root || it.approval != null) && it.revokedAt == null }
    }
}

data class ApprovalRequest(val device: DirectoryDevice, val code: String)

/** Someone in a conversation, with their verified devices and whether their security code is trusted. */
data class DmPerson(
    val member: DmMember,
    val directory: VerifiedDirectory?,
    val trusted: Boolean,
    /** Set when their security code can't be trusted: it went back to one replaced before. */
    val changedIdentity: RootStatus?,
)

/** A conversation checked for sending and reading: every device verified, peers pinned. */
data class ConversationContext(
    val id: String,
    val isGroup: Boolean,
    val name: String?,
    val self: DmMember,
    val members: List<DmMember>,
    val former: List<User>,
    val people: List<DmPerson>,
    val own: VerifiedDirectory,
    /** Devices other than our own that each message must be encrypted for. */
    val recipients: List<DirectoryDevice>,
    /** Receiving members without a verified device; a direct chat can't send until its peer has one. */
    val unreachable: List<DmMember>,
    val inviteStatus: InviteStatus,
    val invitedBy: String?,
    val requestSent: Int,
    val selfOptedOut: Boolean,
    val peerOptedOut: Boolean,
    val senderKeys: Map<String, DeviceKeys>,
) {
    val others: List<DmMember> get() = people.map { it.member }

    /** The first person whose security code can't be trusted, else the first other member. */
    val focus: DmPerson? get() = people.firstOrNull { it.changedIdentity != null } ?: people.firstOrNull()

    val peer: DmMember get() = focus?.member ?: self

    /** The focused person's security code, formatted. */
    val peerCode: String get() = focus?.directory?.root?.let { DmCrypto.formatCode(DmCrypto.fingerprint(it)) } ?: ""

    /** Someone invited us and we haven't answered. */
    val awaitingAnswer: Boolean get() = inviteStatus == InviteStatus.Pending && invitedBy != null && invitedBy != self.id

    /** A member, or someone who left. */
    fun userOf(userId: String): User? =
        members.find { it.id == userId }?.toUser() ?: former.find { it.id == userId }

    fun nameOf(userId: String): String? = userOf(userId)?.displayName
}

/** A message ready to show. [payload] is null when this device can't read it (or it's a system event). */
data class DmMessage(
    val id: String,
    val senderId: String,
    val sequence: String,
    val createdAt: String,
    val editedAt: String?,
    val reactions: List<Reaction>,
    val votes: List<PollVote>,
    val readBy: List<Receipt>,
    val system: SystemEvent?,
    val payload: DmPayload?,
) {
    val edited: Boolean get() = editedAt != null

    val createdAtMillis: Long get() = Instant.parse(createdAt).toEpochMilliseconds()
    val sequenceNumber: Long get() = sequence.toLong()
}

/**
 * End-to-end encrypted messaging for one signed-in account ([userId]), following the web client:
 * set up this device ([deviceState]), verify a conversation ([context]), read ([decrypt]) and
 * [send]. Throws [DeviceTrustException] when something fails verification, [ApiError] otherwise.
 */
class DmSession(val api: DmApi, val trust: DmTrust, val userId: String) {

    /**
     * Finds or creates this app's device and registers it. The account's first device becomes its
     * root right away; later ones are [DeviceState.Pending] until another device approves them.
     */
    suspend fun deviceState(label: String, kind: String): DeviceState {
        val device = trust.localDevice(userId) ?: trust.createLocalDevice(userId)
        var devices = api.devices()
        // The account's first device must save a recovery key before messaging, like on the web.
        if (devices.isEmpty()) trust.requireRecovery(userId)
        if (devices.none { it.id == device.id }) {
            try {
                api.register(device, label, kind)
            } catch (error: ApiError) {
                when (error.code) {
                    "dm_device_revoked" -> return DeviceState.Revoked(device)
                    "dm_device_limit" -> return DeviceState.DeviceLimit(device, devices.firstOrNull { it.root })
                }
                throw error
            }
            devices = api.devices()
        }
        val current = devices.find { it.id == device.id }
            ?: throw DeviceTrustException("This device's registration could not be found.")
        if (!DmCrypto.matches(device, current)) throw DeviceTrustException("This device's chat keys do not match its registration.")
        val root = devices.find { it.root } ?: throw DeviceTrustException("The account's chat key is missing.")
        val directory = DmCrypto.verifyDirectory(userId, devices)
            ?: throw DeviceTrustException("The account's chat key could not be verified.")
        if (!current.root && current.approval == null) return DeviceState.Pending(device, DmCrypto.pairingCode(root, device), root)
        if (current.id !in directory.verified) throw DeviceTrustException("This device's approval could not be verified.")
        val trusted = trust.trustedRoot(userId, directory.root, current.root)
        if (trusted) trust.rememberRemovals(userId, directory)
        if (current.revokedAt != null) return DeviceState.Revoked(device)
        if (!trusted) {
            val status = trust.rootStatus(userId, root)
            return DeviceState.Confirm(device, root, DmCrypto.formatCode(DmCrypto.pairingCode(root, device)), status.known?.current)
        }
        val requests = devices.filter { it.pending && !it.recovery }.map { ApprovalRequest(it, DmCrypto.pairingCode(root, it)) }
        val ready = DeviceState.Ready(device, devices, requests)
        val required = trust.recoveryRequired(userId)
        if (required && ready.recovery != null) trust.clearRecoveryRequired(userId)
        return ready.copy(recoveryRequired = required && ready.recovery == null)
    }

    /** The user checked that the codes match on both devices. */
    suspend fun confirmOwnIdentity(state: DeviceState.Confirm) = trust.confirmRoot(userId, state.root, state.expected)

    /** Approves another device of this account after the user compared [request]'s code. */
    suspend fun approve(device: LocalDevice, request: ApprovalRequest) = api.approve(device, request.device)

    /** Drops this device's keys after it was removed, so a new one can be set up. */
    suspend fun forgetDevice(device: LocalDevice) = trust.clearDevice(device)

    suspend fun conversations(device: LocalDevice): List<Conversation> = api.conversations(device)

    /** Opens the direct chat with [handle] and pins its peer. */
    suspend fun open(device: LocalDevice, handle: String): String {
        val (id, peerId) = api.open(handle, device)
        if (peerId != null && !trust.pinConversation(userId, id, peerId))
            throw DeviceTrustException("The conversation participants could not be verified.")
        return id
    }

    /** [recentContacts] from freshly loaded conversations. */
    suspend fun recentContacts(device: LocalDevice, limit: Int = 6): List<User> =
        recentContacts(conversations(device), userId, limit)

    /** Opens the direct chat with [handle] and sends it [text], e.g. a shared link. Returns the chat's id. */
    suspend fun sendText(device: LocalDevice, handle: String, text: String): String {
        val id = open(device, handle)
        send(id, device, DmPayload(text))
        return id
    }

    /** Loads and verifies a conversation's members and devices. */
    suspend fun context(id: String, device: LocalDevice): ConversationContext {
        val response = api.context(id, device)
        val self = response.members.find { it.id == device.userId }
        val others = response.members.filter { it.id != device.userId }
        val isGroup = response.kind == "group"
        if (self == null || (!isGroup && (others.size != 1 || response.members.size != 2)))
            throw DeviceTrustException("The conversation participants could not be verified.")
        val own = DmCrypto.verifyDirectory(self.id, response.devices)
        if (own == null || !trust.trustedRoot(self.id, own.root, false))
            throw DeviceTrustException("This device's approval could not be verified.")
        trust.rememberRemovals(self.id, own)
        if (own.active.none { DmCrypto.matches(device, it) }) throw DeviceTrustException("This device's approval could not be verified.")
        if (!isGroup && !trust.pinConversation(self.id, id, others.single().id))
            throw DeviceTrustException("The conversation participants could not be verified.")
        val people = others.map { member ->
            val directory = DmCrypto.verifyDirectory(member.id, response.devices)
            val trusted = directory != null && trust.acceptRoot(self.id, directory.root)
            if (directory != null && trusted) trust.rememberRemovals(self.id, directory)
            val changed = if (directory != null && !trusted) trust.rootStatus(self.id, directory.root) else null
            DmPerson(member, directory, trusted, changed)
        }
        val departed = response.former.map { person ->
            val directory = DmCrypto.verifyDirectory(person.id, response.devices)
            directory to (directory != null && trust.acceptRoot(self.id, directory.root))
        }
        val senderKeys = mutableMapOf<String, DeviceKeys>()
        senderKeys.putAll(own.verified)
        for ((directory, trusted) in people.map { it.directory to it.trusted } + departed) {
            if (directory == null) continue
            senderKeys.putAll(trust.historicalSenderKeys(self.id, directory, response.devices))
            if (trusted) senderKeys.putAll(directory.verified)
        }
        val receiving = people.filter { it.member.receives }
        return ConversationContext(
            id = id,
            isGroup = isGroup,
            name = response.name,
            self = self,
            members = response.members,
            former = response.former,
            people = people,
            own = own,
            recipients = receiving.flatMap { it.directory?.active ?: emptyList() },
            unreachable = receiving.filter { it.directory?.active.isNullOrEmpty() }.map { it.member },
            inviteStatus = response.inviteStatus,
            invitedBy = response.invitedBy,
            requestSent = response.requestSent,
            selfOptedOut = response.selfOptedOut,
            peerOptedOut = response.peerOptedOut,
            senderKeys = senderKeys,
        )
    }

    /** Decrypts what this device can; the rest come back with a null payload. */
    suspend fun decrypt(context: ConversationContext, device: LocalDevice, messages: List<WireMessage>): List<DmMessage> =
        messages.map { message ->
            val sender = context.senderKeys[message.senderDeviceId]
            val payload = if (message.kind == "system" || sender == null || message.envelope == null) {
                null
            } else {
                try {
                    DmPayload.decode(DmCrypto.decryptMessage(context.id, device, sender, message))
                } catch (_: Exception) {
                    null
                }
            }
            DmMessage(
                message.id, message.senderId, message.sequence, message.createdAt, message.editedAt,
                message.reactions, message.votes, message.readBy, message.system?.copy(call = message.call), payload,
            )
        }

    /**
     * Encrypts [payload] for every current device in the conversation and sends it, re-reading the
     * devices once if they changed meanwhile. Returns the context it was sent with.
     */
    suspend fun send(conversationId: String, device: LocalDevice, payload: DmPayload, messageId: String = Uuid.random().toString()): ConversationContext {
        require(payload.hasContent) { "The message is empty." }
        val encoded = payload.encode()
        require(encoded.encodeToByteArray().size <= DmCrypto.MESSAGE_BYTE_LIMIT) { "The message is too long." }
        val attachmentId = payload.voice?.id ?: payload.file?.id
        var attempt = 0
        while (true) {
            val context = context(conversationId, device)
            if (context.focus?.changedIdentity != null)
                throw DeviceTrustException(
                    if (context.isGroup) "@${context.peer.handle}'s security code could not be verified."
                    else "The contact's security code could not be verified.",
                )
            if (!context.isGroup && context.unreachable.isNotEmpty())
                throw DeviceTrustException("The other person needs to open Messages before you can write to them.")
            val body = DmCrypto.encryptMessage(conversationId, messageId, device, context.own.active + context.recipients, encoded)
                .copy(attachmentId = attachmentId)
            try {
                api.send(conversationId, body)
                return context
            } catch (error: ApiError) {
                if (attempt++ > 0 || error.code != "dm_device_roster_changed") throw error
            }
        }
    }

    // ---- Devices, recovery and reset ----

    /** Renames this or another of the account's devices. */
    suspend fun renameDevice(device: LocalDevice, targetId: String, label: String) = api.updateDevice(device, targetId, label = label)

    /** Removes another device (or an old recovery key) from the account. */
    suspend fun revokeDevice(device: LocalDevice, targetId: String) = api.revoke(device, targetId)

    /**
     * Makes a new recovery key: a device whose private keys live only in [RecoveryKey.file]. Have
     * the user save the file, then [activateRecovery]; nothing is sent before that.
     */
    suspend fun prepareRecovery(): RecoveryKey {
        val recovery = DmCrypto.generateDevice(userId)
        return RecoveryKey(recovery, DmCrypto.exportRecovery(recovery))
    }

    /** Registers the saved key, approved by [device]; [replacing] (the previous key) is removed. */
    suspend fun activateRecovery(device: LocalDevice, key: RecoveryKey, replacing: DirectoryDevice?) {
        api.registerRecovery(key.device)
        api.approve(device, key.device)
        if (replacing != null && replacing.id != key.device.id) api.revoke(device, replacing.id)
        trust.clearRecoveryRequired(userId)
        runCatching { backfill(device, key.device) }
    }

    /**
     * Approves this (pending) device with a recovery key file, then copies the messages the key
     * can open to it. Throws [RecoveryFileException] with a sentence for the user.
     */
    suspend fun restoreFromRecovery(device: LocalDevice, fileText: String) {
        if (fileText.length > 20_000) throw RecoveryFileException("This is not a recovery key file.")
        val recovery = DmCrypto.importRecovery(fileText)
        if (recovery.userId != userId) throw RecoveryFileException("This recovery key belongs to a different account.")
        val devices = api.devices()
        val entry = devices.find { it.id == recovery.id }
        if (entry == null || !entry.recovery || entry.revokedAt != null || entry.approval == null || !DmCrypto.matches(recovery, entry))
            throw RecoveryFileException("This recovery key is no longer active. Use the newest recovery key file.")
        val directory = DmCrypto.verifyDirectory(userId, devices)
        if (directory == null || recovery.id !in directory.verified) throw RecoveryFileException("This recovery key could not be verified.")
        api.approve(recovery, device)
        runCatching { backfill(recovery, device) }
    }

    /**
     * Starts over when every verified device is lost: [device] becomes the root of a new chat
     * identity, earlier devices and history stop working, and contacts see a new security code.
     */
    suspend fun resetIdentity(device: LocalDevice, label: String, kind: String, previousRoot: DirectoryDevice) {
        val previous = trust.rootStatus(userId, previousRoot)
        api.reset(device, label, kind, previousRoot.id)
        trust.confirmRoot(userId, device, previous.known?.current)
        trust.requireRecovery(userId)
    }

    /**
     * Shares every message [actor] can open with [target] (another device of the account), so it
     * sees the history from before it joined. Returns how many were shared.
     */
    suspend fun backfill(actor: LocalDevice, target: DeviceKeys, onShared: (Int) -> Unit = {}): Int {
        var after: String? = null
        var shared = 0
        while (true) {
            val page = api.backfill(actor, target.id, after)
            val items = page.messages.mapNotNull { message ->
                try {
                    EnvelopeItem(message.id, DmCrypto.rewrapEnvelope(actor, target, message))
                } catch (_: Exception) {
                    null
                }
            }
            if (items.isNotEmpty()) {
                shared += api.uploadEnvelopes(actor, target.id, items)
                onShared(shared)
            }
            val last = page.messages.lastOrNull()
            if (!page.more || last == null) return shared
            after = last.sequence
        }
    }

    /**
     * Shares the messages of a group that [actor] can open with [target], a device of someone who
     * joined later. Returns how many were shared.
     */
    suspend fun shareGroupHistory(actor: LocalDevice, conversationId: String, target: DeviceKeys): Int {
        var after: String? = null
        var shared = 0
        while (true) {
            val page = api.groupBackfill(actor, conversationId, target.id, after)
            val items = page.messages.mapNotNull { message ->
                try {
                    EnvelopeItem(message.id, DmCrypto.rewrapForMember(actor, target, message))
                } catch (_: Exception) {
                    null
                }
            }
            if (items.isNotEmpty()) shared += api.uploadGroupEnvelopes(actor, conversationId, target.id, items)
            val last = page.messages.lastOrNull()
            if (!page.more || last == null) return shared
            after = last.sequence
        }
    }

    /** The account's own security code, to compare with contacts. */
    fun ownCode(ready: DeviceState.Ready): String? =
        ready.devices.firstOrNull { it.root }?.let { DmCrypto.formatCode(DmCrypto.fingerprint(it)) }

    // ---- Messages ----

    /** Re-encrypts [payload] under the same message id: an edit. */
    suspend fun edit(conversationId: String, device: LocalDevice, messageId: String, payload: String) {
        val context = context(conversationId, device)
        if (context.focus?.changedIdentity != null) throw DeviceTrustException("The contact's security code could not be verified.")
        val body = DmCrypto.encryptMessage(conversationId, messageId, device, context.own.active + context.recipients, payload)
        try {
            api.edit(conversationId, body)
        } catch (error: ApiError) {
            if (error.code != "dm_device_roster_changed") throw error
            val fresh = context(conversationId, device)
            api.edit(conversationId, DmCrypto.encryptMessage(conversationId, messageId, device, fresh.own.active + fresh.recipients, payload))
        }
    }

    /** Loads one message again (after an edit, reaction or vote). */
    suspend fun reload(context: ConversationContext, device: LocalDevice, messageId: String): DmMessage =
        decrypt(context, device, listOf(api.message(context.id, messageId, device))).single()

    /**
     * Encrypts and uploads a file; put the returned [MessageFile] into the message's payload and
     * send it with [send]'s `attachmentId`.
     */
    suspend fun uploadFile(
        conversationId: String,
        device: LocalDevice,
        bytes: ByteArray,
        name: String,
        mime: String,
        width: Int? = null,
        height: Int? = null,
        onProgress: (Float) -> Unit = {},
    ): MessageFile {
        require(bytes.size <= DmPayload.FILE_SIZE - 16) { "Files can be up to 25 MB." }
        val id = Uuid.random().toString()
        val encrypted = DmCrypto.encryptFile(bytes, DmCrypto.fileBinding(conversationId, id))
        api.upload(conversationId, device, id, encrypted.data, onProgress)
        return MessageFile(id, encrypted.key, encrypted.iv, mime.lowercase(), DmPayload.cleanFileName(name), bytes.size.toLong(), width, height)
    }

    /** Encrypts and uploads a recording (without a binding, like the web client). */
    suspend fun uploadVoice(
        conversationId: String,
        device: LocalDevice,
        bytes: ByteArray,
        mime: String,
        seconds: Double,
        wave: List<Double>?,
        onProgress: (Float) -> Unit = {},
    ): MessageVoice {
        val id = Uuid.random().toString()
        val encrypted = DmCrypto.encryptFile(bytes)
        api.upload(conversationId, device, id, encrypted.data, onProgress)
        return MessageVoice(id, encrypted.key, encrypted.iv, mime, seconds, wave)
    }

    suspend fun downloadFile(conversationId: String, file: MessageFile): ByteArray =
        DmCrypto.decryptFile(api.download(conversationId, file.id), file.key, file.iv, DmCrypto.fileBinding(conversationId, file.id))

    suspend fun downloadVoice(conversationId: String, voice: MessageVoice): ByteArray =
        DmCrypto.decryptFile(api.download(conversationId, voice.id), voice.key, voice.iv)

    /** Decrypts a notification's message, if this device can and the sender verifies. */
    suspend fun openNotification(notificationId: String, device: LocalDevice): OpenedNotification? {
        val preview = api.notificationPreview(notificationId, device) ?: return null
        val message = preview.message
        if (message.senderId == userId) return null
        val directory = DmCrypto.verifyDirectory(message.senderId, preview.devices) ?: return null
        val sender = directory.verified[message.senderDeviceId] ?: return null
        if (!trust.acceptRoot(userId, directory.root)) return null
        val text = try {
            DmPayload.decode(DmCrypto.decryptMessage(preview.conversationId, device, sender, message))
        } catch (_: Exception) {
            return null
        }
        // Groups have many senders; a direct chat always has the same one.
        if (!preview.group && !trust.pinConversation(userId, preview.conversationId, message.senderId)) return null
        return OpenedNotification(preview.conversationId, preview.group, preview.author, text)
    }

    companion object {
        /** How many messages a chat request can hold before the other person accepts it. */
        const val REQUEST_LIMIT = 3

        /**
         * People to share with: the peers of direct chats [userId] can write to now (accepted, or a
         * request they sent that still has messages left), most recent first. Works on an
         * already loaded list, so a share menu can show them right away.
         */
        fun recentContacts(conversations: List<Conversation>, userId: String, limit: Int = 6): List<User> =
            conversations.mapNotNull { conversation ->
                val canWrite = conversation.inviteStatus == InviteStatus.Accepted ||
                    (conversation.inviteStatus == InviteStatus.Pending && conversation.invitedBy == userId &&
                        conversation.requestSent < REQUEST_LIMIT)
                conversation.peer.takeIf { !conversation.isGroup && canWrite }
            }.take(limit)

        /** Group chats to share to: the ones joined, most recent first. */
        fun recentGroups(conversations: List<Conversation>, limit: Int = 6): List<Conversation> =
            conversations.filter { it.isGroup && it.inviteStatus == InviteStatus.Accepted }.take(limit)

        /** What sharing [link] sends: with a [note], the note and the link below it. */
        fun shareText(link: String, note: String = ""): String =
            note.trim().let { if (it.isEmpty()) link else "$it\n$link" }

        /** How long a note added to a shared link can be. */
        const val SHARE_NOTE_MAX = 200
    }
}

class RecoveryKey(val device: LocalDevice, val file: String) {
    companion object {
        const val FILE_NAME = "ysocial-chat-recovery-key.json"
    }
}

data class OpenedNotification(val conversationId: String, val group: Boolean, val author: PreviewAuthor, val payload: DmPayload)
