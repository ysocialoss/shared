package cc.ysocial.shared.composer

import cc.ysocial.shared.api.DraftPoll
import cc.ysocial.shared.api.PollInput
import cc.ysocial.shared.api.PostInput
import cc.ysocial.shared.api.VoiceChatAudience
import cc.ysocial.shared.api.fromPlain
import cc.ysocial.shared.api.plainObject
import cc.ysocial.shared.api.toPlain
import kotlin.js.JsName
import kotlin.js.JsStatic

/**
 * [PostComposer] for JS/TypeScript: the composer's rules, the same on every client. Polls are
 * plain `{ title, options, anonymous }` objects as typed; carets are UTF-16 offsets, like
 * `selectionStart`.
 */
@JsExport
@JsName("PostComposer")
class PostComposerJs private constructor() {
    companion object {
        /** Characters (code points) a post may have, after trimming. */
        @JsStatic
        val LIMIT: Int = PostComposer.LIMIT

        /** The limit ring shows from this many characters on. */
        @JsStatic
        val RING_FROM: Int = PostComposer.RING_FROM

        @JsStatic
        val POLL_TITLE_MAX: Int = PostComposer.POLL_TITLE_MAX

        @JsStatic
        val POLL_OPTION_MAX: Int = PostComposer.POLL_OPTION_MAX

        @JsStatic
        val POLL_MIN_OPTIONS: Int = PostComposer.POLL_MIN_OPTIONS

        @JsStatic
        val POLL_MAX_OPTIONS: Int = PostComposer.POLL_MAX_OPTIONS

        /** How long [text] counts as: code points after trimming, like the server. */
        @JsStatic
        fun textLength(text: String): Int = PostComposer.length(text)

        /** How full the limit ring is, from 0 (at `RING_FROM`) to 1 (at `LIMIT`). */
        @JsStatic
        fun ringProgress(length: Int): Double = PostComposer.ringProgress(length).toDouble()

        @JsStatic
        fun ringVisible(length: Int): Boolean = PostComposer.ringVisible(length)

        /** A new, empty poll: no title and two empty options. */
        @JsStatic
        fun emptyPoll(): dynamic = toPlain(DraftPoll.serializer(), PostComposer.emptyPoll())

        /** Indices of options whose label (trimmed, ignoring case) an earlier option already has, ascending. */
        @JsStatic
        fun duplicateOptions(options: Array<String>): Array<Int> =
            PostComposer.duplicateOptions(options.toList()).sorted().toTypedArray()

        /** Whether [poll] can be posted: a title, 2-6 options, none empty, too long or repeated. */
        @JsStatic
        fun pollValid(poll: dynamic): Boolean = PostComposer.pollValid(draftPoll(poll))

        /** [poll] as `PostInput.poll`, trimmed, or `null` when it isn't valid. */
        @JsStatic
        fun pollInput(poll: dynamic): dynamic =
            PostComposer.pollInput(draftPoll(poll))?.let { toPlain(PollInput.serializer(), it) }

        /** Most people a voice chat can be started with. */
        @JsStatic
        val VOICE_CHAT_INVITE_MAX: Int = PostComposer.VOICE_CHAT_INVITE_MAX

        /**
         * The `PostInput` that starts a voice chat, or `null` when it can't start yet. [audience] is
         * `"people"` (only those invited, so it needs someone), `"friends"` or `"public"`.
         */
        @JsStatic
        fun voiceChatPost(title: String, audience: String, inviteeIds: Array<String> = emptyArray()): dynamic {
            val who = requireNotNull(VoiceChatAudience.entries.find { it.id == audience }) { "Unknown audience: $audience" }
            return PostComposer.voiceChatPost(title, who, inviteeIds.toList())?.let { toPlain(PostInput.serializer(), it) }
        }

        /**
         * Whether [state] can be posted. [state] is `{ text, canPost?, hasGif?, hasSong?, hasVoice?,
         * poll?, imageCount?, imagesBusy?, voiceBusy? }`; missing flags are `false` (`canPost`: `true`).
         */
        @JsStatic
        fun canPublish(state: dynamic): Boolean = PostComposer.canPublish(composerState(state))

        /** Whether [state] has anything in it. */
        @JsStatic
        fun hasContent(state: dynamic): Boolean = PostComposer.hasContent(composerState(state))

        /** Whether [state] can be saved as a draft: no voice, nothing still uploading. */
        @JsStatic
        fun canSaveDraft(state: dynamic): Boolean = PostComposer.canSaveDraft(composerState(state))

        /**
         * [content] with runs of blank lines cut to two, as the server allows. Returns
         * `{ text, caret }`, the caret moved back with the text it was behind.
         */
        @JsStatic
        fun limitBlankLines(content: String, caret: Int? = null): dynamic =
            completion(PostComposer.limitBlankLines(content, caret ?: content.length))

        /**
         * The `#topic` being typed at [caret]: `{ start, end, prefix }` (`prefix` lowercase,
         * without `#`), or `null`.
         */
        @JsStatic
        fun topicAt(text: String, caret: Int): dynamic =
            TopicQuery.at(text, caret)?.let { plainObject("start" to it.start, "end" to it.end, "prefix" to it.prefix) }

        /** [text] with the topic [query] (from `topicAt`) completed to [name]. Returns `{ text, caret }`. */
        @JsStatic
        fun completeTopic(text: String, query: dynamic, name: String): dynamic =
            completion(TopicQuery(query.start as Int, query.end as Int, query.prefix as String).complete(text, name))

        /**
         * The `@mention` being typed right before [caret]: `{ start, end, query }` (`query`
         * lowercase, without `@`), or `null`.
         */
        @JsStatic
        fun mentionAt(text: String, caret: Int): dynamic =
            MentionQuery.at(text, caret)?.let { plainObject("start" to it.start, "end" to it.end, "query" to it.query) }

        /** [text] with the mention [query] (from `mentionAt`) completed to [handle]. Returns `{ text, caret }`. */
        @JsStatic
        fun completeMention(text: String, query: dynamic, handle: String): dynamic =
            completion(MentionQuery(query.start as Int, query.end as Int, query.query as String).complete(text, handle))

        /** Quotes shown in an empty composer instead of a placeholder. */
        @JsStatic
        val INSPIRATION: Array<String> = ComposerInspiration.quotes.toTypedArray()

        /** A random inspiration quote other than [not]. */
        @JsStatic
        fun pickInspiration(not: String? = null): String = ComposerInspiration.pick(not)

        /** [quote] in the quotation marks the composer shows it in. */
        @JsStatic
        fun inspirationLabel(quote: String): String = ComposerInspiration.label(quote)
    }
}

private fun draftPoll(value: dynamic): DraftPoll = fromPlain(DraftPoll.serializer(), value)

private fun completion(value: Completion): dynamic = plainObject("text" to value.text, "caret" to value.caret)

private fun composerState(value: dynamic): ComposerState {
    fun flag(name: String, default: Boolean = false): Boolean = (value[name] as? Boolean) ?: default
    val poll: dynamic = value.poll
    return ComposerState(
        text = value.text as? String ?: "",
        canPost = flag("canPost", default = true),
        hasGif = flag("hasGif"),
        hasSong = flag("hasSong"),
        hasVoice = flag("hasVoice"),
        poll = if (poll == null) null else draftPoll(poll),
        imageCount = (value.imageCount as? Int) ?: 0,
        imagesBusy = flag("imagesBusy"),
        voiceBusy = flag("voiceBusy"),
    )
}
