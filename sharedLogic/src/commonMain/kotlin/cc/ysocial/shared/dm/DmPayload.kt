package cc.ysocial.shared.dm

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

data class MessageGif(val url: String, val previewUrl: String? = null, val title: String, val width: Int? = null, val height: Int? = null)

data class MessagePoll(val title: String, val options: List<String>)

/** A recorded voice message; [key] and [iv] open the uploaded attachment [id]. [wave] is 0..1 bar heights. */
data class MessageVoice(val id: String, val key: String, val iv: String, val mime: String, val seconds: Double, val wave: List<Double>? = null)

/** An end-to-end encrypted file; its ciphertext is bound to the conversation and [id] ([DmCrypto.fileBinding]). */
data class MessageFile(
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
    val isImage: Boolean get() = mime.startsWith("image/")
}

/**
 * The decrypted body of a message plain text as is, or `\u0001`
 * followed by JSON (`r` reply id, `t` text, `g` GIF, `p` poll,
 * `v` voice, `f` file). Parts that fail validation are dropped.
 */
data class DmPayload(
    val text: String,
    val replyTo: String? = null,
    val gif: MessageGif? = null,
    val poll: MessagePoll? = null,
    val voice: MessageVoice? = null,
    val file: MessageFile? = null,
) {
    val hasContent: Boolean get() = text.isNotBlank() || gif != null || poll != null || voice != null || file != null

    fun encode(): String {
        if (replyTo == null && gif == null && poll == null && voice == null && file == null) return text
        val body = buildJsonObject {
            replyTo?.let { put("r", it) }
            if (text.isNotEmpty()) put("t", text)
            gif?.let { gif ->
                putJsonObject("g") {
                    put("url", gif.url)
                    gif.previewUrl?.let { put("previewUrl", it) }
                    put("title", gif.title)
                    gif.width?.let { put("width", it) }
                    gif.height?.let { put("height", it) }
                }
            }
            poll?.let { poll ->
                putJsonObject("p") {
                    put("title", poll.title)
                    putJsonArray("options") { poll.options.forEach { add(JsonPrimitive(it)) } }
                }
            }
            voice?.let { voice ->
                putJsonObject("v") {
                    put("id", voice.id)
                    put("key", voice.key)
                    put("iv", voice.iv)
                    put("mime", voice.mime)
                    put("seconds", voice.seconds)
                    voice.wave?.let { wave -> putJsonArray("wave") { wave.forEach { add(JsonPrimitive(it)) } } }
                }
            }
            file?.let { file ->
                putJsonObject("f") {
                    put("id", file.id)
                    put("key", file.key)
                    put("iv", file.iv)
                    put("mime", file.mime)
                    put("name", file.name)
                    put("size", file.size)
                    file.width?.let { put("width", it) }
                    file.height?.let { put("height", it) }
                    file.blurhash?.let { put("blurhash", it) }
                }
            }
        }
        return MARKER + body.toString()
    }

    /** A one-line description, e.g. for a reply quote. */
    fun summary(): String = when {
        text.isNotBlank() -> text
        file != null -> if (file.isImage) "Photo" else "File: ${file.name}"
        voice != null -> "Voice message"
        poll != null -> "Poll: ${poll.title}"
        gif != null -> "GIF"
        else -> ""
    }

    companion object {
        private const val MARKER = "\u0001"
        private val identifier = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
        private val mimeType = Regex("^[a-z0-9][a-z0-9!#$&^_.+-]*/[a-z0-9][a-z0-9!#$&^_.+-]*$", RegexOption.IGNORE_CASE)
        private val blurhashPattern = Regex("^[0-9A-Za-z#$%*+,\\-.:;=?@\\[\\]^_{|}~]{6,40}$")

        const val POLL_TITLE = 140
        const val POLL_OPTION = 60
        const val POLL_OPTIONS = 6
        const val FILE_NAME = 200
        const val FILE_SIZE = 25L * 1024 * 1024

        fun text(text: String, replyTo: String? = null) = DmPayload(text, replyTo)

        fun decode(raw: String): DmPayload {
            if (!raw.startsWith(MARKER)) return DmPayload(raw)
            val plain = DmPayload(raw.substring(1))
            val value = try {
                Json.parseToJsonElement(raw.substring(1)) as? JsonObject ?: return plain
            } catch (_: Exception) {
                return plain
            }
            val text = value["t"]
            if (text != null && text.string(Int.MAX_VALUE) == null) return plain
            val replyValue = value["r"]
            val reply = if (replyValue == null) null else replyValue.string(64)?.takeIf(identifier::matches) ?: return plain
            return DmPayload(
                text = text?.string(Int.MAX_VALUE) ?: "",
                replyTo = reply,
                gif = readGif(value["g"]),
                poll = readPoll(value["p"]),
                voice = readVoice(value["v"]),
                file = readFile(value["f"]),
            )
        }

        private fun JsonElement?.string(max: Int): String? =
            (this as? JsonPrimitive)?.takeIf { it.isString && it.content.length <= max }?.content

        private fun JsonElement?.number(): Double? =
            (this as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull?.takeIf { it.isFinite() }

        private fun readGif(value: JsonElement?): MessageGif? {
            val gif = value as? JsonObject ?: return null
            val url = gif["url"].string(2048)?.takeIf { it.startsWith("https://") } ?: return null
            val title = gif["title"].string(200) ?: return null
            return MessageGif(
                url = url,
                previewUrl = gif["previewUrl"].string(2048)?.takeIf { it.startsWith("https://") },
                title = title,
                width = gif["width"].number()?.toInt(),
                height = gif["height"].number()?.toInt(),
            )
        }

        private fun readPoll(value: JsonElement?): MessagePoll? {
            val poll = value as? JsonObject ?: return null
            val title = poll["title"].string(POLL_TITLE) ?: return null
            val options = (poll["options"] as? JsonArray) ?: return null
            if (options.size !in 2..POLL_OPTIONS) return null
            val texts = options.map { it.string(POLL_OPTION) ?: return null }
            return MessagePoll(title, texts)
        }

        private fun readVoice(value: JsonElement?): MessageVoice? {
            val voice = value as? JsonObject ?: return null
            val id = voice["id"].string(64)?.takeIf(identifier::matches) ?: return null
            val key = voice["key"].string(64) ?: return null
            val iv = voice["iv"].string(32) ?: return null
            val mime = voice["mime"].string(80) ?: return null
            val seconds = voice["seconds"].number() ?: return null
            val wave = (voice["wave"] as? JsonArray)?.takeIf { it.size <= 128 }?.map { it.number() ?: return@map null }
            return MessageVoice(id, key, iv, mime, seconds, wave?.takeIf { bars -> bars.all { it != null } }?.map { it!! })
        }

        /** Keeps a display-safe file name: no paths, control or format characters. */
        fun cleanFileName(name: String): String {
            val base = name.split('/', '\\').last()
            val clean = base.filter { char ->
                val type = char.category
                type != CharCategory.CONTROL && type != CharCategory.FORMAT
            }.trim().take(FILE_NAME)
            return if (clean.isEmpty() || clean == "." || clean == "..") "file" else clean
        }

        private fun readFile(value: JsonElement?): MessageFile? {
            val file = value as? JsonObject ?: return null
            val id = file["id"].string(64)?.takeIf(identifier::matches) ?: return null
            val key = file["key"].string(64) ?: return null
            val iv = file["iv"].string(32) ?: return null
            val mime = file["mime"].string(80)?.takeIf(mimeType::matches) ?: return null
            val name = file["name"].string(FILE_NAME) ?: return null
            val size = (file["size"] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull?.takeIf { it in 0..FILE_SIZE } ?: return null
            fun dimension(element: JsonElement?) = (element as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull?.takeIf { it in 1..20_000 }?.toInt()
            val width = dimension(file["width"])
            val height = dimension(file["height"])
            val sized = width != null && height != null
            return MessageFile(
                id = id, key = key, iv = iv, mime = mime.lowercase(), name = cleanFileName(name), size = size,
                width = if (sized) width else null,
                height = if (sized) height else null,
                blurhash = if (sized) file["blurhash"].string(40)?.takeIf(blurhashPattern::matches) else null,
            )
        }
    }
}
