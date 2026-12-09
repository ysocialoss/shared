package cc.ysocial.shared.dm

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Private, persistent key-value storage for DM keys and trust pins. Platforms keep it encrypted
 * at rest (Android: Keystore-backed). Values are opaque strings.
 */
interface DmStore {
    suspend fun get(key: String): String?

    suspend fun put(key: String, value: String)

    suspend fun remove(key: String)
}

/** What this app knows about someone's security code: the current one and those it replaced. */
@Serializable
data class IdentityPin(val current: String, val previous: List<String> = emptyList())

data class RootStatus(val known: IdentityPin?, val code: String, val trusted: Boolean)

/**
 * The local half of DM trust:
 *
 * - This device's keys.
 * - Security codes pinned on first use per contact. A contact's new code is accepted on its own
 *   ([acceptRoot]) and the chat shows a note; only a code they had before stays untrusted.
 * - The peer of each direct chat, pinned on first use.
 * - Devices seen removed, which must never come back.
 */
class DmTrust(private val store: DmStore) {
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun localDevice(userId: String): LocalDevice? {
        val stored = store.get(deviceKey(userId)) ?: return null
        val device = try {
            DmCrypto.importRecovery(stored)
        } catch (_: RecoveryFileException) {
            throw DeviceTrustException("This device's chat keys could not be opened.")
        }
        if (device.userId != userId) throw DeviceTrustException("This device's chat keys could not be opened.")
        return device
    }

    /** Returns the stored device, or creates and stores a new one. */
    suspend fun createLocalDevice(userId: String): LocalDevice = mutex.withLock {
        store.get(deviceKey(userId))?.let { return@withLock DmCrypto.importRecovery(it) }
        val device = DmCrypto.generateDevice(userId)
        store.put(deviceKey(userId), DmCrypto.exportRecovery(device))
        device
    }

    /** Replaces this device's keys, e.g. from a recovery file. */
    suspend fun saveLocalDevice(device: LocalDevice) = mutex.withLock {
        store.put(deviceKey(device.userId), DmCrypto.exportRecovery(device))
    }

    /** Forgets this device's keys if they are still [device] (after it was removed). */
    suspend fun clearDevice(device: LocalDevice) = mutex.withLock {
        val stored = store.get(deviceKey(device.userId)) ?: return@withLock
        if (runCatching { DmCrypto.importRecovery(stored).id }.getOrNull() == device.id) store.remove(deviceKey(device.userId))
    }

    private suspend fun identityPin(ownerId: String, userId: String): IdentityPin? {
        val value = store.get(identityKey(ownerId, userId)) ?: return null
        return try {
            json.decodeFromString(IdentityPin.serializer(), value)
        } catch (_: Exception) {
            throw DeviceTrustException("The saved chat security code could not be opened.")
        }
    }

    suspend fun rootStatus(ownerId: String, root: DeviceKeys): RootStatus {
        val known = identityPin(ownerId, root.userId)
        val code = DmCrypto.fingerprint(root)
        return RootStatus(known, code, known?.current == code)
    }

    /** Whether [root] is the pinned identity; pins it if nothing is pinned and [allowFirstUse]. */
    suspend fun trustedRoot(ownerId: String, root: DeviceKeys, allowFirstUse: Boolean): Boolean = mutex.withLock {
        val status = rootStatus(ownerId, root)
        if (status.trusted) return@withLock true
        if (status.known != null || !allowFirstUse) return@withLock false
        store.put(identityKey(ownerId, root.userId), json.encodeToString(IdentityPin.serializer(), IdentityPin(status.code)))
        true
    }

    /**
     * Whether [root] can be trusted, pinning it if it's new: on first use, or when the contact's
     * code changed (the old one is kept so their old messages still open). The chat shows that the
     * code changed. A code that was replaced before is refused since it can only come back by
     * replaying old keys.
     */
    suspend fun acceptRoot(ownerId: String, root: DeviceKeys): Boolean {
        if (trustedRoot(ownerId, root, true)) return true
        val status = rootStatus(ownerId, root)
        if (status.known?.previous?.contains(status.code) == true) return false
        return try {
            confirmRoot(ownerId, root, status.known?.current)
            true
        } catch (_: DeviceTrustException) {
            rootStatus(ownerId, root).trusted
        }
    }

    /**
     * The user compared and accepted [root]'s security code. [expected] is the pinned code they saw
     * replaced; if it changed meanwhile, or [root] is a code replaced before, nothing is saved.
     */
    suspend fun confirmRoot(ownerId: String, root: DeviceKeys, expected: String?) = mutex.withLock {
        val known = identityPin(ownerId, root.userId)
        val code = DmCrypto.fingerprint(root)
        if (known?.current == code) return@withLock
        if (known?.current != expected || known?.previous?.contains(code) == true)
            throw DeviceTrustException("The saved chat security code changed. Check the code again.")
        val pin = IdentityPin(code, known?.let { it.previous + it.current } ?: emptyList())
        store.put(identityKey(ownerId, root.userId), json.encodeToString(IdentityPin.serializer(), pin))
    }

    /** Devices of [current]'s owner from earlier, trusted identities, so their old messages still open. */
    suspend fun historicalSenderKeys(ownerId: String, current: VerifiedDirectory, devices: List<DirectoryDevice>): Map<String, DeviceKeys> {
        val known = identityPin(ownerId, current.root.userId) ?: return emptyMap()
        val keys = mutableMapOf<String, DeviceKeys>()
        val roots = devices.filter { it.userId == current.root.userId && it.root && it.generation < current.root.generation }
        for (root in roots) {
            val code = DmCrypto.fingerprint(root)
            if (code != known.current && code !in known.previous) continue
            DmCrypto.verifyDirectory(root.userId, devices, root.generation)?.verified?.let(keys::putAll)
        }
        return keys
    }

    /** Pins the peer of a direct chat; false if nothing was pinned yet and [allowFirstUse] is off. */
    suspend fun pinConversation(ownerId: String, conversationId: String, peerId: String): Boolean = mutex.withLock {
        val key = "conversation:$ownerId:$conversationId"
        when (store.get(key)) {
            peerId -> true
            null -> {
                store.put(key, peerId)
                true
            }
            else -> throw DeviceTrustException("The conversation participants changed. This conversation is locked.")
        }
    }

    /** Remembers removed devices and fails if one of them is active again. */
    suspend fun rememberRemovals(ownerId: String, directory: VerifiedDirectory) = mutex.withLock {
        val key = "removed:$ownerId:${directory.root.userId}"
        val list = ListSerializer(String.serializer())
        val known = store.get(key)?.let { runCatching { json.decodeFromString(list, it) }.getOrNull() } ?: emptyList()
        if (directory.active.any { it.id in known })
            throw DeviceTrustException("The device list included a previously removed device.")
        val updated = (known + directory.verified.values.filter { it.revokedAt != null }.map { it.id }).distinct()
        if (updated.size > known.size) store.put(key, json.encodeToString(list, updated))
    }

    /** Set when this device started the account's chat identity: it must save a recovery key. */
    suspend fun requireRecovery(userId: String) = store.put("recovery-required:$userId", "1")

    suspend fun recoveryRequired(userId: String): Boolean = store.get("recovery-required:$userId") == "1"

    suspend fun clearRecoveryRequired(userId: String) = store.remove("recovery-required:$userId")

    private fun deviceKey(userId: String) = "device:$userId"

    private fun identityKey(ownerId: String, userId: String) = "identity:$ownerId:$userId"
}
