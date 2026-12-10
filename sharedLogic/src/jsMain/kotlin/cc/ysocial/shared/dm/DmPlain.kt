package cc.ysocial.shared.dm

import cc.ysocial.shared.api.fromPlain
import cc.ysocial.shared.api.plainObject
import cc.ysocial.shared.api.toPlain
import cc.ysocial.shared.contract.User
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/*
 * Plain objects for the DM facade. Wire models (devices, conversations, members, reactions) keep
 * the API's JSON shape; what DmSession works out is put into plain objects here.
 */

/**
 * A decrypted message body as JS sees it:
 * `{ text, replyTo, gif, poll, voice, file }`, each part `null` when missing.
 */
@Serializable
internal data class PayloadPlain(
    val text: String = "",
    val replyTo: String? = null,
    val gif: GifPlain? = null,
    val poll: PollPlain? = null,
    val voice: VoicePlain? = null,
    val file: FilePlain? = null,
) {
    fun toPayload() = DmPayload(text, replyTo, gif?.toGif(), poll?.toPoll(), voice?.toVoice(), file?.toFile())

    companion object {
        fun of(payload: DmPayload) = PayloadPlain(
            payload.text,
            payload.replyTo,
            payload.gif?.let(GifPlain::of),
            payload.poll?.let { PollPlain(it.title, it.options) },
            payload.voice?.let(VoicePlain::of),
            payload.file?.let(FilePlain::of),
        )
    }
}

@Serializable
internal data class GifPlain(
    val url: String,
    val previewUrl: String? = null,
    val title: String,
    val width: Int? = null,
    val height: Int? = null,
) {
    fun toGif() = MessageGif(url, previewUrl, title, width, height)

    companion object {
        fun of(gif: MessageGif) = GifPlain(gif.url, gif.previewUrl, gif.title, gif.width, gif.height)
    }
}

@Serializable
internal data class PollPlain(val title: String, val options: List<String>) {
    fun toPoll() = MessagePoll(title, options)
}

@Serializable
internal data class VoicePlain(
    val id: String,
    val key: String,
    val iv: String,
    val mime: String,
    val seconds: Double,
    val wave: List<Double>? = null,
) {
    fun toVoice() = MessageVoice(id, key, iv, mime, seconds, wave)

    companion object {
        fun of(voice: MessageVoice) = VoicePlain(voice.id, voice.key, voice.iv, voice.mime, voice.seconds, voice.wave)
    }
}

@Serializable
internal data class FilePlain(
    val id: String,
    val key: String,
    val iv: String,
    val mime: String,
    val name: String,
    val size: Long,
    val width: Int? = null,
    val height: Int? = null,
    val blurhash: String? = null,
) {
    fun toFile() = MessageFile(id, key, iv, mime, name, size, width, height, blurhash)

    companion object {
        fun of(file: MessageFile) =
            FilePlain(file.id, file.key, file.iv, file.mime, file.name, file.size, file.width, file.height, file.blurhash)
    }
}

internal fun payloadToPlain(payload: DmPayload): dynamic = toPlain(PayloadPlain.serializer(), PayloadPlain.of(payload))

internal fun payloadFromPlain(value: dynamic): DmPayload = fromPlain(PayloadPlain.serializer(), value).toPayload()

internal fun voiceFromPlain(value: dynamic): MessageVoice = fromPlain(VoicePlain.serializer(), value).toVoice()

internal fun fileFromPlain(value: dynamic): MessageFile = fromPlain(FilePlain.serializer(), value).toFile()

internal fun deviceToPlain(device: DirectoryDevice): dynamic = toPlain(DirectoryDevice.serializer(), device)

internal fun devicesToPlain(devices: List<DirectoryDevice>): Array<dynamic> = devices.map(::deviceToPlain).toTypedArray()

internal fun memberToPlain(member: DmMember): dynamic = toPlain(DmMember.serializer(), member)

internal fun stateToPlain(state: DeviceState, ownCode: String?): dynamic = when (state) {
    is DeviceState.Pending -> plainObject(
        "state" to "pending",
        "deviceId" to state.device.id,
        "requestCode" to state.requestCode,
        "root" to deviceToPlain(state.root),
    )
    is DeviceState.Confirm -> plainObject(
        "state" to "confirm",
        "deviceId" to state.device.id,
        "root" to deviceToPlain(state.root),
        "code" to state.code,
        "expected" to state.expected,
    )
    is DeviceState.Revoked -> plainObject("state" to "revoked", "deviceId" to state.device.id)
    is DeviceState.DeviceLimit -> plainObject(
        "state" to "deviceLimit",
        "deviceId" to state.device.id,
        "root" to state.root?.let(::deviceToPlain),
    )
    is DeviceState.Ready -> plainObject(
        "state" to "ready",
        "deviceId" to state.device.id,
        "devices" to devicesToPlain(state.devices),
        "requests" to state.requests.map { plainObject("device" to deviceToPlain(it.device), "code" to it.code) }.toTypedArray(),
        "recoveryRequired" to state.recoveryRequired,
        "recovery" to state.recovery?.let(::deviceToPlain),
        "verified" to devicesToPlain(state.verified),
        "backfillTargets" to devicesToPlain(state.backfillTargets),
        "ownCode" to ownCode,
    )
}

internal fun contextToPlain(context: ConversationContext): dynamic = plainObject(
    "id" to context.id,
    "isGroup" to context.isGroup,
    "name" to context.name,
    "self" to memberToPlain(context.self),
    "members" to context.members.map(::memberToPlain).toTypedArray(),
    "former" to toPlain(ListSerializer(User.serializer()), context.former),
    "people" to context.people.map(::personToPlain).toTypedArray(),
    "unreachable" to context.unreachable.map(::memberToPlain).toTypedArray(),
    "inviteStatus" to toPlain(InviteStatus.serializer(), context.inviteStatus),
    "invitedBy" to context.invitedBy,
    "requestSent" to context.requestSent,
    "selfOptedOut" to context.selfOptedOut,
    "peerOptedOut" to context.peerOptedOut,
    "peer" to memberToPlain(context.peer),
    "peerCode" to context.peerCode,
    "awaitingAnswer" to context.awaitingAnswer,
)

private fun personToPlain(person: DmPerson): dynamic = plainObject(
    "member" to memberToPlain(person.member),
    "trusted" to person.trusted,
    "securityCode" to person.directory?.root?.let { DmCrypto.formatCode(DmCrypto.fingerprint(it)) },
    "devices" to devicesToPlain(person.directory?.active.orEmpty()),
    "changedIdentity" to person.changedIdentity?.let { status ->
        plainObject(
            "code" to status.code,
            "known" to status.known?.let { toPlain(IdentityPin.serializer(), it) },
        )
    },
)

internal fun messageToPlain(message: DmMessage): dynamic = plainObject(
    "id" to message.id,
    "senderId" to message.senderId,
    "sequence" to message.sequence,
    "createdAt" to message.createdAt,
    "editedAt" to message.editedAt,
    "reactions" to toPlain(ListSerializer(Reaction.serializer()), message.reactions),
    "votes" to toPlain(ListSerializer(PollVote.serializer()), message.votes),
    "readBy" to toPlain(ListSerializer(Receipt.serializer()), message.readBy),
    "system" to message.system?.let { toPlain(SystemEvent.serializer(), it) },
    "payload" to message.payload?.let(::payloadToPlain),
)
