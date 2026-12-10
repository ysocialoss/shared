package cc.ysocial.shared.text

/** Emoji in post text. */
object Emoji {

    /** Posts of at most this many emoji and nothing else are shown large. */
    const val JUMBO_MAX = 27

    /** Posts of at most this many emoji are shown largest. */
    const val JUMBO_LARGEST_MAX = 6

    /**
     * How many emoji [text] consists of, or 0 when it has anything else besides whitespace.
     * Flags, keycaps, skin tones and joined sequences (such as families) count as one.
     */
    fun onlyCount(text: String): Int {
        var at = 0
        var count = 0
        while (at < text.length) {
            if (text[at].isWhitespace()) {
                at++
                continue
            }
            val end = unitEnd(text, at)
            if (end == at) return 0
            count++
            at = end
        }
        return count
    }

    /** Where the emoji starting at [start] ends, or [start] when there's none there. */
    private fun unitEnd(text: String, start: Int): Int {
        val first = codePointAt(text, start)
        // A flag: two regional indicators.
        if (first in 0x1F1E6..0x1F1FF) {
            val second = start + charCount(first)
            return if (second < text.length && codePointAt(text, second) in 0x1F1E6..0x1F1FF) second + 2 else start
        }
        // A keycap: 0-9, # or *, an optional variation selector, then U+20E3.
        if (first.toChar() in "#*0123456789" && first < 0x80) {
            var at = start + 1
            if (at < text.length && text[at] == '️') at++
            return if (at < text.length && text[at] == '⃣') at + 1 else start
        }
        var at = pictograph(text, start, requireVariation = true)
        if (at == start) return start
        while (at < text.length && text[at] == '‍') {
            val next = pictograph(text, at + 1, requireVariation = false)
            if (next == at + 1) break
            at = next
        }
        // Tag sequences (subdivision flags).
        while (at < text.length && codePointAt(text, at) in 0xE0020..0xE007F) at += 2
        return at
    }

    /** One pictograph with its variation selector and skin tone, or [start] when there's none. */
    private fun pictograph(text: String, start: Int, requireVariation: Boolean): Int {
        if (start >= text.length) return start
        val cp = codePointAt(text, start)
        val presentation = isEmojiPresentation(cp)
        if (!presentation && !isPictographic(cp)) return start
        var at = start + charCount(cp)
        val selector = at < text.length && text[at] == '️'
        if (selector) at++
        // Text-style symbols (like ☺) count only when asked to show as emoji.
        if (!presentation && requireVariation && !selector) return start
        if (at < text.length && codePointAt(text, at) in 0x1F3FB..0x1F3FF) at += 2
        return at
    }

    private fun isEmojiPresentation(cp: Int) = cp in 0x1F000..0x1FAFF || cp in presentationBelow1F000

    private fun isPictographic(cp: Int) =
        cp in 0x2190..0x21FF || cp in 0x2300..0x23FF || cp in 0x25A0..0x27BF || cp in 0x2900..0x297F ||
            cp in 0x2B00..0x2BFF || cp == 0x00A9 || cp == 0x00AE || cp == 0x203C || cp == 0x2049 ||
            cp == 0x2122 || cp == 0x2139 || cp == 0x24C2 || cp == 0x3030 || cp == 0x303D || cp == 0x3297 || cp == 0x3299

    // Symbols below U+1F000 that show as emoji without a variation selector.
    private val presentationBelow1F000: Set<Int> = buildSet {
        addAll(listOf(0x231A, 0x231B, 0x23E9, 0x23EA, 0x23EB, 0x23EC, 0x23F0, 0x23F3, 0x25FD, 0x25FE, 0x2614, 0x2615))
        addAll(0x2648..0x2653)
        addAll(
            listOf(
                0x267F, 0x2693, 0x26A1, 0x26AA, 0x26AB, 0x26BD, 0x26BE, 0x26C4, 0x26C5, 0x26CE, 0x26D4, 0x26EA,
                0x26F2, 0x26F3, 0x26F5, 0x26FA, 0x26FD, 0x2705, 0x270A, 0x270B, 0x2728, 0x274C, 0x274E, 0x2753,
                0x2754, 0x2755, 0x2757, 0x2795, 0x2796, 0x2797, 0x27B0, 0x27BF, 0x2B1B, 0x2B1C, 0x2B50, 0x2B55,
            ),
        )
    }

    private fun codePointAt(text: String, index: Int): Int {
        val high = text[index]
        if (high.isHighSurrogate() && index + 1 < text.length) {
            val low = text[index + 1]
            if (low.isLowSurrogate()) return ((high.code - 0xD800) shl 10) + (low.code - 0xDC00) + 0x10000
        }
        return high.code
    }

    private fun charCount(cp: Int) = if (cp >= 0x10000) 2 else 1
}
