package cc.ysocial.shared.dm

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class DmCryptoTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val vectors = json.parseToJsonElement(WEB_VECTORS).jsonObject
    private fun string(name: String) = vectors[name]!!.jsonPrimitive.content
    private val directory = json.decodeFromJsonElement(ListSerializer(DirectoryDevice.serializer()), vectors["directory"]!!)
    private val message = json.decodeFromJsonElement(WireMessage.serializer(), vectors["message"]!!)
    private val envelopes = vectors["message"]!!.jsonObject["envelopes"]!!.jsonObject

    @Test
    fun opensWebRecoveryFilesAndVerifiesTheWebDirectory() = runTest {
        val root = DmCrypto.importRecovery(string("rootRecovery"))
        val verified = DmCrypto.verifyDirectory(root.userId, directory)!!
        assertEquals(root.id, verified.root.id)
        assertEquals(2, verified.active.size)
        assertEquals(string("fingerprint"), DmCrypto.fingerprint(root))
        val second = DmCrypto.importRecovery(string("secondRecovery"))
        assertEquals(string("pairingCode"), DmCrypto.pairingCode(root, second))
    }

    @Test
    fun decryptsAWebMessageOnEveryRecipientDevice() = runTest {
        val sender = directory.first { it.root }
        for (name in listOf("secondRecovery", "peerRecovery", "rootRecovery")) {
            val device = DmCrypto.importRecovery(string(name))
            val addressed = message.copy(envelope = envelopes[device.id]!!.jsonPrimitive.content)
            assertEquals(string("text"), DmCrypto.decryptMessage(string("conversationId"), device, sender, addressed))
        }
    }

    @Test
    fun rejectsATamperedMessageOrTheWrongEnvelope() = runTest {
        val sender = directory.first { it.root }
        val peer = DmCrypto.importRecovery(string("peerRecovery"))
        val addressed = message.copy(envelope = envelopes[peer.id]!!.jsonPrimitive.content)
        assertFailsWith<DeviceTrustException> {
            DmCrypto.decryptMessage(string("conversationId"), peer, sender, addressed.copy(ciphertext = addressed.ciphertext.reversed()))
        }
        val other = message.copy(envelope = envelopes.entries.first { it.key != peer.id }.value.jsonPrimitive.content)
        assertFailsWith<DmCryptoException> { DmCrypto.decryptMessage(string("conversationId"), peer, sender, other) }
    }

    @Test
    fun verifiesWebRequestSignaturesAndSignsTheSameTranscript() = runTest {
        val root = DmCrypto.importRecovery(string("rootRecovery"))
        val access = vectors["access"]!!.jsonObject
        val path = "/api/dms/conversations?device=${root.id}"
        val transcript = DmCrypto.transcript("ysocial.dm.access", 1, root.userId, root.id, "GET", path, "", "1800000000000")
        assertTrue(DmCrypto.verify(root, transcript, access["x-dm-signature"]!!.jsonPrimitive.content))
        val ours = DmCrypto.deviceAccess(root, "GET", path, "", 1_800_000_000_000)
        assertEquals("1800000000000", ours["x-dm-time"])
        assertTrue(DmCrypto.verify(root, transcript, ours["x-dm-signature"]!!))
        assertFalse(DmCrypto.verify(root, transcript + 1, ours["x-dm-signature"]!!))
    }

    @Test
    fun aDirectoryWithAForgedApprovalFails() = runTest {
        val forged = directory.map { if (it.root) it else it.copy(approval = directory.first { d -> d.root }.proof) }
        assertFailsWith<DeviceTrustException> { DmCrypto.verifyDirectory(forged.first().userId, forged) }
        assertNull(DmCrypto.verifyDirectory("someone-else", directory))
    }

    @Test
    fun newDevicesRoundTripAndProduceMessagesForTheWeb() = runTest {
        val device = DmCrypto.generateDevice("55555555-5555-4555-8555-555555555555")
        val restored = DmCrypto.importRecovery(DmCrypto.exportRecovery(device))
        assertTrue(DmCrypto.matches(device, restored))
        val peer = DmCrypto.importRecovery(string("peerRecovery"))
        val encrypted = DmCrypto.encryptMessage(string("conversationId"), "66666666-6666-4666-8666-666666666666", device, listOf(device, peer), "Hi from Kotlin ✓")
        val wire = WireMessage(
            id = encrypted.id, senderId = device.userId, senderDeviceId = device.id, version = 1, iv = encrypted.iv,
            ciphertext = encrypted.ciphertext, signature = encrypted.signature, sequence = "2", createdAt = "2026-12-07T18:00:00.000Z",
        )
        assertEquals("Hi from Kotlin ✓", DmCrypto.decryptMessage(string("conversationId"), peer, device, wire.copy(envelope = encrypted.envelopes[peer.id])))
        println("KOTLIN_VECTOR " + Json.encodeToString(mapOf(
            "device" to DmCrypto.exportRecovery(device),
            "message" to Json.encodeToString(wire.copy(envelope = encrypted.envelopes[peer.id])),
        )))
    }
}
