@file:OptIn(ExperimentalUuidApi::class, DelicateCryptographyApi::class, ExperimentalJsExport::class)

package cc.ysocial.shared.dm

import dev.whyoleg.cryptography.BinarySize.Companion.bits
import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.DelicateCryptographyApi
import dev.whyoleg.cryptography.algorithms.AES
import dev.whyoleg.cryptography.algorithms.EC
import dev.whyoleg.cryptography.algorithms.ECDSA
import dev.whyoleg.cryptography.algorithms.RSA
import dev.whyoleg.cryptography.algorithms.SHA256
import kotlin.coroutines.cancellation.CancellationException
import kotlin.io.encoding.Base64
import kotlin.js.ExperimentalJsExport
import kotlin.js.JsExport
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import org.kotlincrypto.hash.sha2.SHA256 as Sha256Digest
import org.kotlincrypto.random.CryptoRand

/**
 * The DM encryption format:
 *
 * - Bodies: AES-256-GCM with a 12-byte IV; the additional data binds the conversation and message.
 * - Keys per device: RSA-OAEP-2048 with SHA-256 (the OAEP label binds the message and the
 *   recipient device), and ECDSA P-256 with SHA-256 signatures in raw `r || s` form.
 * - Every signed or bound value is a "transcript": the JSON array of its fields.
 *
 * Keys travel as base64 SPKI (public) and PKCS#8 (private, only in recovery files and local storage).
 */
object DmCrypto {
    const val VERSION = 1

    /** Message text is limited to this many UTF-8 bytes before encryption. */
    const val MESSAGE_BYTE_LIMIT = 4000

    private val provider = CryptographyProvider.Default
    private val rsa get() = rsaProvider.get(RSA.OAEP)
    private val ecdsa get() = provider.get(ECDSA)
    private val aes get() = provider.get(AES.GCM)

    internal fun transcript(vararg fields: Any): ByteArray =
        Json.encodeToString(
            JsonArray.serializer(),
            JsonArray(
                fields.map {
                    when (it) {
                        is Int -> JsonPrimitive(it)
                        is String -> JsonPrimitive(it)
                        else -> error("transcript fields are numbers or strings")
                    }
                },
            ),
        ).encodeToByteArray()

    private fun keyFields(device: DeviceKeys) =
        arrayOf(device.userId, device.id, device.encryptionKey, device.signingKey)

    internal fun deviceProof(device: DeviceKeys) = transcript("ysocial.dm.device", VERSION, *keyFields(device))

    internal fun approvalProof(actorId: String, device: DeviceKeys) =
        transcript("ysocial.dm.approve", VERSION, actorId, *keyFields(device))

    internal fun revocationProof(actor: DeviceKeys, targetId: String) =
        transcript("ysocial.dm.revoke", VERSION, actor.id, actor.userId, targetId)

    private suspend fun sign(device: LocalDevice, payload: ByteArray): String =
        encode(device.signing.signatureGenerator(SHA256, ECDSA.SignatureFormat.RAW).generateSignature(payload))

    /**
     * Runs a crypto operation and reports any failure of it as a [DmCryptoException]. In the
     * browser, WebCrypto rejects with a `DOMException`, which is not a Kotlin [Exception], so
     * `catch (_: Exception)` alone would let it escape. Cancellation passes through.
     */
    private inline fun <T> cryptoOperation(message: String, block: () -> T): T = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: DeviceTrustException) {
        throw error
    } catch (error: Throwable) {
        throw DmCryptoException(message, error)
    }

    internal suspend fun verify(device: DeviceKeys, payload: ByteArray, signature: String): Boolean = try {
        cryptoOperation("The signature could not be checked.") {
            ecdsa.publicKeyDecoder(EC.Curve.P256)
                .decodeFromByteArray(EC.PublicKey.Format.DER, decode(device.signingKey))
                .signatureVerifier(SHA256, ECDSA.SignatureFormat.RAW)
                .tryVerifySignature(payload, decode(signature))
        }
    } catch (_: DmCryptoException) {
        false
    }

    /** A new device for [userId], with its keys and the signed proof that binds them to the account. */
    suspend fun generateDevice(userId: String): LocalDevice {
        val encryption = rsa.keyPairGenerator(2048.bits, SHA256).generateKey()
        val signing = ecdsa.keyPairGenerator(EC.Curve.P256).generateKey()
        val keys = SimpleDeviceKeys(
            id = Uuid.random().toString(),
            userId = userId,
            encryptionKey = encode(encryption.publicKey.encodeToByteArray(RSA.PublicKey.Format.DER)),
            signingKey = encode(signing.publicKey.encodeToByteArray(EC.PublicKey.Format.DER)),
        )
        val unsigned = LocalDevice(keys, proof = "", encryption.privateKey, signing.privateKey)
        return unsigned.copy(proof = sign(unsigned, deviceProof(keys)))
    }

    /** The recovery file format, also used to keep this device's keys in local storage. */
    suspend fun exportRecovery(device: LocalDevice): String =
        recoveryJson.encodeToString(
            RecoveryFile.serializer(),
            RecoveryFile(
                userId = device.userId,
                deviceId = device.id,
                encryptionKey = device.encryptionKey,
                signingKey = device.signingKey,
                proof = device.proof,
                encryptionPrivateKey = encode(device.decryption.encodeToByteArray(RSA.PrivateKey.Format.DER)),
                signingPrivateKey = encode(device.signing.encodeToByteArray(EC.PrivateKey.Format.DER)),
            ),
        )

    /**
     * Opens a recovery file (or stored keys), checking that the keys match each other and the
     * signed proof. Throws [RecoveryFileException] otherwise.
     */
    suspend fun importRecovery(text: String): LocalDevice {
        val file = try {
            recoveryJson.decodeFromString(RecoveryFile.serializer(), text)
        } catch (_: Exception) {
            throw RecoveryFileException("This is not a recovery key file.")
        }
        if (file.format != RecoveryFile.FORMAT || file.version != 1) throw RecoveryFileException("This is not a recovery key file.")
        val damaged = "This recovery key file is damaged."
        val keys = SimpleDeviceKeys(file.deviceId, file.userId, file.encryptionKey, file.signingKey)
        val (device, consistent) = try {
            cryptoOperation(damaged) {
                val decryption = rsa.privateKeyDecoder(SHA256).decodeFromByteArray(RSA.PrivateKey.Format.DER, decode(file.encryptionPrivateKey))
                val signing = ecdsa.privateKeyDecoder(EC.Curve.P256).decodeFromByteArray(EC.PrivateKey.Format.DER, decode(file.signingPrivateKey))
                val publicEncryption = rsa.publicKeyDecoder(SHA256).decodeFromByteArray(RSA.PublicKey.Format.DER, decode(file.encryptionKey))
                val device = LocalDevice(keys, file.proof, decryption, signing)
                val probe = CryptoRand.Default.nextBytes(ByteArray(32))
                val echoed = decryption.decryptor().decrypt(publicEncryption.encryptor().encrypt(probe))
                device to (verify(keys, deviceProof(keys), file.proof) && echoed.contentEquals(probe) && verify(keys, probe, sign(device, probe)))
            }
        } catch (_: DmCryptoException) {
            throw RecoveryFileException(damaged)
        }
        if (!consistent) throw RecoveryFileException(damaged)
        return device
    }

    suspend fun signApproval(actor: LocalDevice, target: DeviceKeys): String = sign(actor, approvalProof(actor.id, target))

    suspend fun signRevocation(actor: LocalDevice, targetId: String): String = sign(actor, revocationProof(actor, targetId))

    /** Headers for a device-authenticated request. [path] is the exact path and query sent. */
    suspend fun deviceAccess(device: LocalDevice, method: String, path: String, binding: String = "", now: Long): Map<String, String> {
        val timestamp = now.toString()
        return mapOf(
            "x-dm-time" to timestamp,
            "x-dm-signature" to sign(
                device,
                transcript("ysocial.dm.access", VERSION, device.userId, device.id, method, path, binding, timestamp),
            ),
        )
    }

    private fun hash(payload: ByteArray): String =
        Sha256Digest().digest(payload).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }.uppercase()

    /** The account's security code: a hash of its root device. */
    fun fingerprint(root: DeviceKeys): String = hash(transcript("ysocial.dm.identity", VERSION, *keyFields(root)))

    /** The code shown on both devices while a new one waits for approval. */
    fun pairingCode(root: DeviceKeys, target: DeviceKeys): String =
        hash(transcript("ysocial.dm.pair.request", VERSION, *keyFields(root), *keyFields(target))).take(16)

    fun formatCode(code: String): String = code.chunked(4).joinToString(" ")

    fun matches(first: DeviceKeys, second: DeviceKeys) =
        first.userId == second.userId && first.id == second.id &&
            first.encryptionKey == second.encryptionKey && first.signingKey == second.signingKey

    /**
     * Checks an account's device list: one root with a valid proof, every other device approved
     * through a signed chain back to it, and every removal signed by a verified device.
     * Returns null when the account has no devices of [generation] (default: the newest).
     */
    suspend fun verifyDirectory(userId: String, directory: List<DirectoryDevice>, generation: Int? = null): VerifiedDirectory? {
        val certified = directory.filter { it.userId == userId && (it.root || it.approvedBy != null) }
        val current = generation ?: certified.maxOfOrNull { it.generation } ?: 0
        val devices = certified.filter { it.generation == current }
        if (devices.isEmpty()) return null
        val roots = devices.filter { it.root }
        val root = roots.singleOrNull()
        val remaining = devices.filter { !it.root }.associateBy { it.id }
        if (root == null || root.approvedBy != null || root.approval != null ||
            remaining.size != devices.size - 1 || root.id in remaining ||
            !verify(root, deviceProof(root), root.proof)
        ) throw DeviceTrustException("The device list could not be verified.")

        val verified = linkedMapOf(root.id to root)
        for (device in remaining.values) {
            val chain = mutableListOf<DirectoryDevice>()
            val seen = mutableSetOf<String>()
            var next: DirectoryDevice? = device
            while (next != null && next.id !in verified && next.id !in seen) {
                chain += next
                seen += next.id
                next = next.approvedBy?.let { remaining[it] ?: verified[it] }
            }
            if (next == null || next.id !in verified) throw DeviceTrustException("The device list could not be verified.")
            var approver: DirectoryDevice = next
            for (entry in chain.asReversed()) {
                val approval = entry.approval
                if (approval == null || !verify(approver, approvalProof(approver.id, entry), approval) ||
                    !verify(entry, deviceProof(entry), entry.proof)
                ) throw DeviceTrustException("The device list could not be verified.")
                verified[entry.id] = entry
                approver = entry
            }
        }
        for (entry in verified.values) {
            if (entry.revokedAt == null && entry.revokedBy == null && entry.revocation == null) continue
            val actor = entry.revokedBy?.let { verified[it] }
            val revocation = entry.revocation
            if (entry.revokedAt == null || actor == null || actor.id == entry.id || revocation == null ||
                !verify(actor, revocationProof(actor, entry.id), revocation)
            ) throw DeviceTrustException("A device removal could not be verified.")
        }
        return VerifiedDirectory(root, verified, verified.values.filter { it.revokedAt == null })
    }

    private fun messageContext(conversationId: String, senderId: String, id: String, senderDeviceId: String, version: Int) =
        arrayOf<Any>(version, conversationId, id, senderId, senderDeviceId)

    private fun messageProof(context: Array<Any>, iv: String, ciphertext: String) =
        transcript("ysocial.dm.message", *context, iv, ciphertext)

    private fun envelopeLabel(context: Array<Any>, deviceId: String) = transcript("ysocial.dm.envelope", *context, deviceId)

    /** Encrypts [text] once and wraps its key for each of [recipients] (include the sender's own devices). */
    suspend fun encryptMessage(
        conversationId: String,
        id: String,
        sender: LocalDevice,
        recipients: List<DeviceKeys>,
        text: String,
    ): EncryptedMessage {
        val plaintext = text.encodeToByteArray()
        require(plaintext.isNotEmpty() && plaintext.size <= MESSAGE_BYTE_LIMIT) { "Message length is out of range." }
        val context = messageContext(conversationId, sender.userId, id, sender.id, VERSION)
        val nonce = CryptoRand.Default.nextBytes(ByteArray(12))
        val rawKey = CryptoRand.Default.nextBytes(ByteArray(32))
        try {
            val key = aes.keyDecoder().decodeFromByteArray(AES.Key.Format.RAW, rawKey)
            val iv = encode(nonce)
            val ciphertext = encode(key.cipher().encryptWithIv(nonce, plaintext, transcript("ysocial.dm.body", *context)))
            val envelopes = recipients.associate { device ->
                val encryptionKey = rsa.publicKeyDecoder(SHA256).decodeFromByteArray(RSA.PublicKey.Format.DER, decode(device.encryptionKey))
                device.id to encode(encryptionKey.encryptor().encrypt(rawKey, envelopeLabel(context, device.id)))
            }
            val signature = sign(sender, messageProof(context, iv, ciphertext))
            return EncryptedMessage(id, sender.id, VERSION, iv, ciphertext, signature, envelopes)
        } finally {
            rawKey.fill(0)
        }
    }

    /** Checks the sender's signature and opens the message with this device's envelope. */
    suspend fun decryptMessage(conversationId: String, recipient: LocalDevice, sender: DeviceKeys, message: WireMessage): String {
        val envelope = message.envelope
        if (message.version != VERSION || message.senderId != sender.userId || message.senderDeviceId != sender.id || envelope == null)
            throw DeviceTrustException("The message sender could not be verified.")
        val context = messageContext(conversationId, sender.userId, message.id, message.senderDeviceId, message.version)
        if (!verify(sender, messageProof(context, message.iv, message.ciphertext), message.signature))
            throw DeviceTrustException("The message signature could not be verified.")
        return cryptoOperation("The message could not be decrypted.") {
            val rawKey = recipient.decryption.decryptor().decrypt(decode(envelope), envelopeLabel(context, recipient.id))
            try {
                val key = aes.keyDecoder().decodeFromByteArray(AES.Key.Format.RAW, rawKey)
                key.cipher().decryptWithIv(decode(message.iv), decode(message.ciphertext), transcript("ysocial.dm.body", *context))
                    .decodeToString(throwOnInvalidSequence = true)
            } finally {
                rawKey.fill(0)
            }
        }
    }

    /**
     * Re-wraps a message key that [actor] can open for [target], another device of the same
     * account (backfill). The body stays as it is; only a new envelope is made.
     */
    suspend fun rewrapEnvelope(actor: LocalDevice, target: DeviceKeys, message: BackfillMessage): String {
        if (target.userId != actor.userId) throw DeviceTrustException("The message could not be shared with this device.")
        return rewrapForMember(actor, target, message)
    }

    /** [rewrapEnvelope] for another member's device: a group's history for someone who joined later. */
    suspend fun rewrapForMember(actor: LocalDevice, target: DeviceKeys, message: BackfillMessage): String {
        if (message.version != VERSION || target.id == actor.id)
            throw DeviceTrustException("The message could not be shared with this device.")
        val context = messageContext(message.conversationId, message.senderId, message.id, message.senderDeviceId, message.version)
        return cryptoOperation("The message could not be shared with this device.") {
            val rawKey = actor.decryption.decryptor().decrypt(decode(message.envelope), envelopeLabel(context, actor.id))
            try {
                val encryptionKey = rsa.publicKeyDecoder(SHA256).decodeFromByteArray(RSA.PublicKey.Format.DER, decode(target.encryptionKey))
                encode(encryptionKey.encryptor().encrypt(rawKey, envelopeLabel(context, target.id)))
            } finally {
                rawKey.fill(0)
            }
        }
    }

    /** What a device signs when uploading backfilled envelopes: SHA-256 hex of `id:envelope` lines. */
    fun envelopeBinding(items: List<EnvelopeItem>): String =
        Sha256Digest().digest(items.joinToString("\n") { "${it.messageId}:${it.envelope}" }.encodeToByteArray())
            .joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

    /** Ties a file's ciphertext to its conversation and attachment id, so it can't be swapped for another. */
    fun fileBinding(conversationId: String, attachmentId: String): ByteArray =
        transcript("ysocial.dm.file", VERSION, conversationId, attachmentId)

    /**
     * Encrypts an attachment with a fresh AES-256-GCM key. The key and IV go into the message
     * body (encrypted with it); only [EncryptedFile.data] is uploaded. Files pass [binding]
     * ([fileBinding]); voice messages are sent without one.
     */
    suspend fun encryptFile(bytes: ByteArray, binding: ByteArray? = null): EncryptedFile {
        val rawKey = CryptoRand.Default.nextBytes(ByteArray(32))
        val iv = CryptoRand.Default.nextBytes(ByteArray(12))
        try {
            val key = aes.keyDecoder().decodeFromByteArray(AES.Key.Format.RAW, rawKey)
            val data = key.cipher().encryptWithIv(iv, bytes, binding)
            return EncryptedFile(data, encode(rawKey), encode(iv))
        } finally {
            rawKey.fill(0)
        }
    }

    /** Opens an attachment from [encryptFile]. Throws [DmCryptoException] if it was altered or the key is wrong. */
    suspend fun decryptFile(data: ByteArray, key: String, iv: String, binding: ByteArray? = null): ByteArray =
        cryptoOperation("The file could not be decrypted.") {
            val rawKey = decode(key)
            try {
                aes.keyDecoder().decodeFromByteArray(AES.Key.Format.RAW, rawKey).cipher().decryptWithIv(decode(iv), data, binding)
            } finally {
                rawKey.fill(0)
            }
        }

    private val recoveryJson = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    internal fun encode(bytes: ByteArray) = Base64.Default.encode(bytes)
    internal fun decode(value: String) = Base64.Default.decode(value)
}

/** A device's verified identity or approval chain is wrong, or a pinned value changed. */
@JsExport
class DeviceTrustException(message: String) : Exception(message)

/** A recovery key file can't be used; [message] is a sentence for the user. */
@JsExport
class RecoveryFileException(message: String) : Exception(message)

/** A crypto operation failed: a message or file that was altered, a wrong key, or malformed key data. */
@JsExport
class DmCryptoException(message: String, cause: Throwable? = null) : Exception(message, cause)
