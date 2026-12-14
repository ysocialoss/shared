package cc.ysocial.shared.dm

/** What a message holds, to search for. */
enum class MessageContent { Link, Poll, Voice, Gif, File, Text }

/** Who wrote it. */
enum class SearchSender { Anyone, Me, Others }

/** A message that matches; the first match starts at [at] in [text] and is [length] long. */
data class MessageHit(val message: DmMessage, val text: String, val at: Int, val length: Int)

/**
 * Finds messages in an opened conversation. The server can't read them, so every page is
 * decrypted here first and then [add]ed.
 */
class MessageSearch(private val selfId: String) {
    private class Entry(val message: DmMessage, val text: String, val folded: String, val content: MessageContent)

    private val entries = LinkedHashMap<String, Entry>()

    fun add(messages: List<DmMessage>) {
        for (message in messages) {
            val payload = message.payload ?: continue
            val text = payload.summary()
            if (text.isEmpty()) continue
            entries[message.id] = Entry(message, text, fold(text), contentOf(payload))
        }
    }

    /** Newest first. Every word of [query] must be in a message; an empty one finds what the filters leave. */
    fun find(query: String, sender: SearchSender = SearchSender.Anyone, content: MessageContent? = null, limit: Int = 60): List<MessageHit> {
        val terms = fold(query).split(whitespace).filter { it.isNotEmpty() }
        if (terms.isEmpty() && sender == SearchSender.Anyone && content == null) return emptyList()
        return entries.values.mapNotNull { entry ->
            val mine = entry.message.senderId == selfId
            if (content != null && entry.content != content) return@mapNotNull null
            if (sender == SearchSender.Me && !mine || sender == SearchSender.Others && mine) return@mapNotNull null
            val matches = terms.map { it to entry.folded.indexOf(it) }
            if (matches.any { it.second < 0 }) return@mapNotNull null
            val first = matches.minByOrNull { it.second }
            MessageHit(entry.message, entry.text, first?.second ?: 0, first?.first?.length ?: 0)
        }.sortedByDescending { it.message.sequenceNumber }.take(limit)
    }

    companion object {
        /** Pages of a conversation to read at most. */
        const val MAX_PAGES = 50
        private val whitespace = Regex("\\s+")
        private val link = Regex("https?://", RegexOption.IGNORE_CASE)

        private fun contentOf(payload: DmPayload) = when {
            payload.poll != null -> MessageContent.Poll
            payload.voice != null -> MessageContent.Voice
            payload.file != null -> MessageContent.File
            payload.gif != null -> MessageContent.Gif
            link.containsMatchIn(payload.text) -> MessageContent.Link
            else -> MessageContent.Text
        }

        /** Lower case, and without accents on Latin letters. Keeps every character's position. */
        internal fun fold(text: String): String = buildString(text.length) {
            for (char in text) {
                val lower = char.lowercaseChar()
                val at = ACCENTED.indexOf(lower)
                append(if (at < 0) lower else PLAIN[at])
            }
        }

        private const val ACCENTED = "àáâãäåāăąçćčďđèéêëēėęěğìíîïīįłñńňòóôõöøōőŕřśšşťţùúûüūůűųýÿźżž"
        private const val PLAIN = "aaaaaaaaacccddeeeeeeeegiiiiiilnnnoooooooorrsssttuuuuuuuuyyzzz"
    }
}
