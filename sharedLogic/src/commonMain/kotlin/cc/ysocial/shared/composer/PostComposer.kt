package cc.ysocial.shared.composer

import cc.ysocial.shared.api.DraftPoll
import cc.ysocial.shared.api.PollInput
import cc.ysocial.shared.api.PostInput
import cc.ysocial.shared.api.VoiceChatAudience
import cc.ysocial.shared.api.VoiceChatInput
import kotlin.random.Random

/*
 * The post composer's rules, the same on every client: how long a post may be, when it can be
 * posted or saved as a draft, what makes a poll valid, and the `#topic` / `@mention` being typed.
 */

object PostComposer {

    /** Characters (code points) a post may have, after trimming. */
    const val LIMIT = 2000

    /** The limit ring shows from this many characters on. */
    const val RING_FROM = 1600

    const val POLL_TITLE_MAX = 120
    const val POLL_OPTION_MAX = 80
    const val POLL_MIN_OPTIONS = 2
    const val POLL_MAX_OPTIONS = 6

    /** How long [text] counts as: code points after trimming, like the server. */
    fun length(text: String): Int = codePoints(text.trim())

    /** How full the limit ring is, from 0 (at [RING_FROM]) to 1 (at [LIMIT]). */
    fun ringProgress(length: Int): Float =
        ((length - RING_FROM).toFloat() / (LIMIT - RING_FROM)).coerceIn(0f, 1f)

    /** Whether the limit ring shows. */
    fun ringVisible(length: Int): Boolean = length >= RING_FROM

    /** A new, empty poll: no title and two empty options. */
    fun emptyPoll(): DraftPoll = DraftPoll(title = "", options = listOf("", ""), anonymous = false)

    /** Indices of options whose label (trimmed, ignoring case) an earlier option already has. */
    fun duplicateOptions(options: List<String>): Set<Int> {
        val seen = HashSet<String>()
        val duplicates = HashSet<Int>()
        options.forEachIndexed { index, option ->
            val label = option.trim().lowercase()
            if (label.isNotEmpty() && !seen.add(label)) duplicates += index
        }
        return duplicates
    }

    /** Whether [poll] can be posted: a title, 2-6 options, none empty, too long or repeated. */
    fun pollValid(poll: DraftPoll): Boolean {
        val title = poll.title.trim()
        if (title.isEmpty() || codePoints(title) > POLL_TITLE_MAX) return false
        if (poll.options.size !in POLL_MIN_OPTIONS..POLL_MAX_OPTIONS) return false
        if (poll.options.any { val option = it.trim(); option.isEmpty() || codePoints(option) > POLL_OPTION_MAX }) {
            return false
        }
        return duplicateOptions(poll.options).isEmpty()
    }

    /** [poll] as it's posted, trimmed. Null when it isn't [pollValid]. */
    fun pollInput(poll: DraftPoll): PollInput? =
        if (pollValid(poll)) PollInput(poll.title.trim(), poll.options.map { it.trim() }, poll.anonymous) else null

    /** Most people a voice chat can be started with. */
    const val VOICE_CHAT_INVITE_MAX = 50

    /** A voice chat's title as it's posted: on one line, without extra spaces. */
    fun voiceChatTitle(text: String): String = text.trim().replace(Regex("\\s+"), " ")

    /**
     * The post that starts a voice chat called [title]. Null when it can't start yet: it needs a
     * title within [LIMIT], and someone invited when only invited people can join.
     */
    fun voiceChatPost(title: String, audience: VoiceChatAudience, inviteeIds: List<String>): PostInput? {
        val content = voiceChatTitle(title)
        val invitees = inviteeIds.distinct()
        if (codePoints(content) !in 1..LIMIT || invitees.size > VOICE_CHAT_INVITE_MAX) return null
        if (audience == VoiceChatAudience.People && invitees.isEmpty()) return null
        return PostInput(content = content, voiceChat = VoiceChatInput(audience, invitees))
    }

    /** Whether [state] can be posted. */
    fun canPublish(state: ComposerState): Boolean = with(state) {
        val length = length(text)
        canPost && !voiceBusy && !imagesBusy &&
            (length > 0 || hasGif || hasSong || poll != null || hasVoice || imageCount > 0) &&
            length <= LIMIT &&
            (poll == null || pollValid(poll))
    }

    /**
     * Whether a post's text can be changed from [original] to [text]: it differs, isn't too long, and
     * is only empty when the post has media or a poll ([hasAttachment]).
     */
    fun canSaveEdit(original: String, text: String, hasAttachment: Boolean): Boolean {
        val length = length(text)
        return text.trim() != original.trim() && length <= LIMIT && (length > 0 || hasAttachment)
    }

    /** Whether [state] has anything in it. */
    fun hasContent(state: ComposerState): Boolean = with(state) {
        text.isNotBlank() || hasGif || hasSong || poll != null || imageCount > 0 || hasVoice
    }

    /**
     * Whether [state] can be saved as a draft. Voice messages and audio files can't be, nor
     * anything while an upload is still running.
     */
    fun canSaveDraft(state: ComposerState): Boolean = with(state) {
        canPost && hasContent(state) && !hasVoice && !voiceBusy && !imagesBusy && length(text) <= LIMIT
    }

    /**
     * [content] with runs of blank lines cut to two, as the server allows no more; line and
     * paragraph separators count as line breaks. [caret] moves back with the text it was behind.
     */
    fun limitBlankLines(content: String, caret: Int = content.length): Completion {
        val normalized = content.replace(separators, "\n")
        var next = caret
        val value = blankRun.replace(normalized) { match ->
            val start = match.groupValues[1]
            val lines = match.groupValues[2].split("\n")
            val kept = start + lines[0] + "\n" + lines[1] + "\n"
            val offset = match.range.first
            next -= maxOf(0, minOf(caret, offset + match.value.length) - (offset + kept.length))
            kept
        }
        return Completion(value, next)
    }

    private val separators = Regex("[\r\u2028\u2029]")
    private val blankRun = Regex("(^|\n)((?:[^\\S\n]*\n){3,})")

    private fun codePoints(text: String): Int {
        var count = 0
        var at = 0
        while (at < text.length) {
            at += if (text[at].isHighSurrogate() && at + 1 < text.length && text[at + 1].isLowSurrogate()) 2 else 1
            count++
        }
        return count
    }
}

/**
 * What [PostComposer] needs to know about a composer. [imageCount] counts uploaded images;
 * [imagesBusy] and [voiceBusy] are set while one is still uploading or being processed.
 */
data class ComposerState(
    val text: String,
    val canPost: Boolean = true,
    val hasGif: Boolean = false,
    val hasSong: Boolean = false,
    val hasVoice: Boolean = false,
    val poll: DraftPoll? = null,
    val imageCount: Int = 0,
    val imagesBusy: Boolean = false,
    val voiceBusy: Boolean = false,
)

/**
 * What a composer holds, to tell whether it changed since it was opened or saved: compare with
 * the snapshot taken then. [gifUrl] stands for the GIF and [voiceToken] for a voice message.
 */
data class ComposerSnapshot(
    val text: String = "",
    val gifUrl: String? = null,
    val poll: DraftPoll? = null,
    val imageIds: List<String> = emptyList(),
    val voiceToken: String? = null,
    val songId: Long? = null,
) {
    companion object {
        val EMPTY = ComposerSnapshot()
    }
}

/**
 * Text after replacing a typed `#prefix` or `@prefix`, with the caret right behind what was put in.
 */
data class Completion(val text: String, val caret: Int)

/**
 * The `#topic` being typed at the caret. [start] is where `#` sits and [end] where the word ends
 * (it may go on past the caret); [prefix] is what was typed up to the caret, lowercase, without `#`.
 */
data class TopicQuery(val start: Int, val end: Int, val prefix: String) {

    /** [text] with this topic completed to [name] and a space after it, unless one follows. */
    fun complete(text: String, name: String): Completion {
        val after = text.substring(end)
        val spacer = if (after.firstOrNull()?.isWhitespace() == true) "" else " "
        return Completion(text.substring(0, start) + "#" + name + spacer + after, start + name.length + 2)
    }

    companion object {
        private const val MAX = 32
        private val before = Regex("(?<![\\p{L}\\p{N}_&/#])#(\\p{L}[\\p{L}\\p{N}_]{0,31})$")
        private val rest = Regex("^[\\p{L}\\p{N}_]*")

        /** The topic being typed at [caret] in [text], if the caret is inside or right after one. */
        fun at(text: String, caret: Int): TopicQuery? {
            if (caret !in 0..text.length) return null
            val match = before.find(text.substring(0, caret)) ?: return null
            val name = match.groupValues[1]
            val more = rest.find(text.substring(caret))?.value.orEmpty()
            if (name.length + more.length > MAX) return null
            return TopicQuery(caret - name.length - 1, caret + more.length, name.lowercase())
        }
    }
}

/**
 * The `@mention` being typed at the caret. [start] is where `@` sits; [query] is the handle typed so
 * far, lowercase, without `@`.
 */
data class MentionQuery(val start: Int, val end: Int, val query: String) {

    /** [text] with this mention completed to [handle] and a space after it. */
    fun complete(text: String, handle: String): Completion {
        val replacement = "@$handle "
        return Completion(text.substring(0, start) + replacement + text.substring(end), start + replacement.length)
    }

    companion object {
        private val before = Regex("(?<![\\p{L}\\p{N}_@/.])@([A-Za-z0-9_]{1,32})$")
        private val word = Regex("^[\\p{L}\\p{N}_]")

        /**
         * The mention being typed at [caret] in [text]: the caret must be right after it, not in the
         * middle of a word.
         */
        fun at(text: String, caret: Int): MentionQuery? {
            if (caret !in 0..text.length) return null
            if (word.containsMatchIn(text.substring(caret))) return null
            val match = before.find(text.substring(0, caret)) ?: return null
            return MentionQuery(caret - match.value.length, caret, match.groupValues[1].lowercase())
        }
    }
}

/** Quotes shown in an empty composer instead of a placeholder, for inspiration. */
object ComposerInspiration {
    val quotes: List<String> = listOf(
        "The question is not what you look at, but what you see.",
        "To be great is to be misunderstood.",
        "Rather than love, than money, than fame, give me truth.",
        "Whereof one cannot speak, thereof one must be silent.",
        "The unexamined life is not worth living.",
        "Become who you are.",
        "All of humanity's problems stem from man's inability to sit quietly in a room alone.",
        "Nothing in life is to be feared, it is only to be understood.",
        "Well begun is half done",
        "The only true wisdom is in knowing you know nothing.",
        "Simplicity is prerequisite for reliability.",
        "Be kind, for everyone you meet is fighting a hard battle",
        "Fall seven times, stand up eight.",
    )

    /** A random quote other than [not]. */
    fun pick(not: String? = null, random: Random = Random): String {
        val pool = quotes.filter { it != not }
        return pool[random.nextInt(pool.size)]
    }

    /** [quote] in the quotation marks the composer shows it in. */
    fun label(quote: String): String = "„$quote“"
}
