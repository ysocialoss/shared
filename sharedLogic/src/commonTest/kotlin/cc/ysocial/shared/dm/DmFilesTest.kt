package cc.ysocial.shared.dm

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class DmFilesTest {
    private val conversation = "11111111-1111-4111-8111-111111111111"
    private val attachment = "22222222-2222-4222-8222-222222222222"

    @Test
    fun opensFilesAndVoiceMessagesTheWebEncrypted() = runTest {
        val file = DmCrypto.decryptFile(
            DmCrypto.decode("n5TWYg7TDSOSUiGYC5c8AT1wnozS1Utt3UTlfVqUyg=="),
            "sAj0CKNNw4DWJY/W6FXf1dOn+snvwt2zLEozTFTYBqM=", "IpHX4j1T6zeA2jOP",
            DmCrypto.fileBinding(conversation, attachment),
        )
        assertEquals("photo bytes ✓", file.decodeToString())
        val voice = DmCrypto.decryptFile(
            DmCrypto.decode("MSi618QtPuWvBcd1mvB82ldqJOzbj3LVMBvY"),
            "1myKTA8S3DAKPvhgUZG3kl8Hl8onVsj8jXPXSdYU9xA=", "4sIN0FOTCMnb5BzH",
        )
        assertEquals("voice bytes", voice.decodeToString())
    }

    @Test
    fun aFileOnlyOpensUnderItsOwnBinding() = runTest {
        val encrypted = DmCrypto.encryptFile("secret".encodeToByteArray(), DmCrypto.fileBinding(conversation, attachment))
        assertEquals("secret", DmCrypto.decryptFile(encrypted.data, encrypted.key, encrypted.iv, DmCrypto.fileBinding(conversation, attachment)).decodeToString())
        assertFailsWith<DmCryptoException> {
            DmCrypto.decryptFile(encrypted.data, encrypted.key, encrypted.iv, DmCrypto.fileBinding(conversation, conversation))
        }
    }

    @Test
    fun envelopeBindingMatchesTheWeb() = assertEquals(
        "9b25497c36fa456494d112a0a7091e43173059b5708498ebe5d4754fd950c961",
        DmCrypto.envelopeBinding(listOf(EnvelopeItem("m1", "e1"), EnvelopeItem("m2", "e2"))),
    )

    @Test
    fun rewrapsAWebMessageForAnotherOwnDevice() = runTest {
        val json = Json { ignoreUnknownKeys = true }
        val vectors = json.parseToJsonElement(WEB_VECTORS).jsonObject
        val directory = json.decodeFromJsonElement(ListSerializer(DirectoryDevice.serializer()), vectors["directory"]!!)
        val message = json.decodeFromJsonElement(WireMessage.serializer(), vectors["message"]!!)
        val envelopes = vectors["message"]!!.jsonObject["envelopes"]!!.jsonObject
        val conversationId = vectors["conversationId"]!!.jsonPrimitive.content
        val root = DmCrypto.importRecovery(vectors["rootRecovery"]!!.jsonPrimitive.content)
        // A brand new device of the same account, which the message wasn't addressed to.
        val fresh = DmCrypto.generateDevice(root.userId)
        val stored = BackfillMessage(
            message.id, conversationId, message.senderId, message.senderDeviceId, message.version,
            envelopes[root.id]!!.jsonPrimitive.content, "1",
        )
        val envelope = DmCrypto.rewrapEnvelope(root, fresh, stored)
        val sender = directory.first { it.root }
        assertEquals(vectors["text"]!!.jsonPrimitive.content, DmCrypto.decryptMessage(conversationId, fresh, sender, message.copy(envelope = envelope)))
        assertFailsWith<DeviceTrustException> { DmCrypto.rewrapEnvelope(root, root, stored) }
    }
}
