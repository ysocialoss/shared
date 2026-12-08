package cc.ysocial.shared.text

/** Inline Markdown: plain text, `code`, **strong**, *em*, ~~strike~~ and ||spoiler||. */
sealed interface MdNode {
    data class Text(val text: String) : MdNode
    data class Code(val text: String) : MdNode
    data class Strong(val children: List<MdNode>) : MdNode
    data class Em(val children: List<MdNode>) : MdNode
    data class Strike(val children: List<MdNode>) : MdNode
    data class Spoiler(val children: List<MdNode>) : MdNode
}

/** Block Markdown: paragraphs, ``` fences, > quotes, # headings (1 to 3) and lists. */
sealed interface MdBlock {
    data class Paragraph(val nodes: List<MdNode>) : MdBlock
    data class Fence(val text: String, val language: String) : MdBlock
    data class Quote(val blocks: List<MdBlock>) : MdBlock
    data class Heading(val level: Int, val nodes: List<MdNode>) : MdBlock
    data class ListBlock(val ordered: Boolean, val start: Int, val items: List<List<MdNode>>) : MdBlock
}

/**
 * The small Markdown dialect posts are written in. No links or images: links are found in the
 * plain text instead (see [PostText]). Text that isn't valid Markdown stays as written.
 */
object Markdown {

    private const val ESCAPABLE = "\\`*_~|"
    private val fence = Regex("^```([\\w+-]*)\\s*$")
    private val fenceEnd = Regex("^```\\s*$")
    private val quote = Regex("^>\\s?")
    private val heading = Regex("^(#{1,3})\\s+(\\S.*)$")
    private val list = Regex("^[ \\t]{0,3}(?:([-*+])|(\\d{1,9})[.)])[ \\t]+(\\S.*)$")
    private val maybeMarkdown = Regex("[*_~|`>#\\\\]|^\\s{0,3}(?:[-+]|\\d+[.)])\\s", RegexOption.MULTILINE)
    private val padded = Regex("^ [\\s\\S]*[^ ][\\s\\S]* $")
    private val wrappers = mapOf('*' to listOf(1, 2, 3), '_' to listOf(1, 2, 3), '~' to listOf(2), '|' to listOf(2))

    fun parse(source: String): List<MdBlock> {
        if (!maybeMarkdown.containsMatchIn(source)) return listOf(MdBlock.Paragraph(listOf(MdNode.Text(source))))
        val lines = source.split("\n")
        val blocks = mutableListOf<MdBlock>()
        val pending = mutableListOf<String>()
        fun flush() {
            if (pending.isEmpty()) return
            blocks += MdBlock.Paragraph(parseInline(pending.joinToString("\n")))
            pending.clear()
        }
        var row = 0
        while (row < lines.size) {
            val line = lines[row]
            val open = fence.find(line)
            if (open != null) {
                val close = (row + 1 until lines.size).firstOrNull { fenceEnd.matches(lines[it]) }
                if (close != null) {
                    flush()
                    blocks += MdBlock.Fence(lines.subList(row + 1, close).joinToString("\n"), open.groupValues[1])
                    row = close + 1
                    continue
                }
            }
            if (quote.containsMatchIn(line)) {
                flush()
                val inner = mutableListOf<String>()
                while (row < lines.size && quote.containsMatchIn(lines[row])) inner += lines[row++].replaceFirst(quote, "")
                blocks += MdBlock.Quote(parse(inner.joinToString("\n")))
                continue
            }
            val title = heading.find(line)
            if (title != null) {
                flush()
                blocks += MdBlock.Heading(title.groupValues[1].length, parseInline(title.groupValues[2].trim()))
                row++
                continue
            }
            val item = list.find(line)
            if (item != null) {
                flush()
                val ordered = item.groups[2] != null
                val start = if (ordered) item.groupValues[2].toInt() else 1
                val items = mutableListOf<List<MdNode>>()
                while (row < lines.size) {
                    val next = list.find(lines[row]) ?: break
                    if ((next.groups[2] != null) != ordered) break
                    items += parseInline(next.groupValues[3])
                    row++
                }
                blocks += MdBlock.ListBlock(ordered, start, items)
                continue
            }
            pending += line
            row++
        }
        flush()
        return blocks
    }

    fun parseInline(source: String): List<MdNode> {
        val nodes = mutableListOf<MdNode>()
        val text = StringBuilder()
        fun flush() {
            if (text.isNotEmpty()) nodes += MdNode.Text(text.toString())
            text.clear()
        }
        var at = 0
        while (at < source.length) {
            val char = source[at]
            val escaped = source.getOrNull(at + 1)
            if (char == '\\' && escaped != null && escaped in ESCAPABLE) {
                text.append(escaped)
                at += 2
                continue
            }
            if (char == '`') {
                val size = runLength(source, at)
                val end = findCodeEnd(source, at + size, size)
                val inner = if (end == -1) "" else source.substring(at + size, end)
                if (end != -1 && inner.isNotBlank()) {
                    flush()
                    nodes += MdNode.Code(if (padded.matches(inner)) inner.substring(1, inner.length - 1) else inner)
                    at = end + size
                    continue
                }
                repeat(size) { text.append('`') }
                at += size
                continue
            }
            val sizes = wrappers[char]
            if (sizes != null) {
                val size = runLength(source, at)
                val opens = size in sizes && !isSpace(source.getOrNull(at + size)) &&
                    (char != '_' || !isWord(source.getOrNull(at - 1)))
                val end = if (opens) findCloser(source, at + size, char, size) else -1
                if (end != -1) {
                    flush()
                    val children = parseInline(source.substring(at + size, end))
                    nodes += when {
                        char == '~' -> MdNode.Strike(children)
                        char == '|' -> MdNode.Spoiler(children)
                        size == 1 -> MdNode.Em(children)
                        size == 2 -> MdNode.Strong(children)
                        else -> MdNode.Strong(listOf(MdNode.Em(children)))
                    }
                    at = end + size
                    continue
                }
                repeat(size) { text.append(char) }
                at += size
                continue
            }
            text.append(char)
            at++
        }
        flush()
        return nodes
    }

    private fun isSpace(char: Char?) = char == null || char.isWhitespace()

    private fun isWord(char: Char?) = char != null && char.isLetterOrDigit()

    private fun runLength(source: String, at: Int): Int {
        var length = 1
        while (at + length < source.length && source[at + length] == source[at]) length++
        return length
    }

    private fun findCodeEnd(source: String, from: Int, size: Int): Int {
        var at = from
        while (at < source.length) {
            if (source[at] == '`') {
                val length = runLength(source, at)
                if (length == size) return at
                at += length
            } else {
                at++
            }
        }
        return -1
    }

    private fun findCloser(source: String, from: Int, char: Char, size: Int): Int {
        var at = from
        while (at < source.length) {
            val current = source[at]
            when {
                current == '\\' -> at += 2
                current == '`' -> {
                    val length = runLength(source, at)
                    val end = findCodeEnd(source, at + length, length)
                    at = if (end == -1) at + length else end + length
                }
                current != char -> at++
                else -> {
                    val length = runLength(source, at)
                    if (length == size && at > from && !isSpace(source[at - 1]) &&
                        (char != '_' || !isWord(source.getOrNull(at + size)))
                    ) {
                        return at
                    }
                    at += length
                }
            }
        }
        return -1
    }
}
