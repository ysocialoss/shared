package cc.ysocial.shared.text

import cc.ysocial.shared.contract.PostMention

/** Where a link in a post goes. */
sealed interface LinkTarget {
    /** Another website. */
    data object External : LinkTarget

    /** This site, but not a post or event. */
    data object Owned : LinkTarget

    /** A post on this site. [postId] is lowercase. */
    data class Post(val postId: String) : LinkTarget

    /** An event on this site. */
    data class Event(val slug: String) : LinkTarget
}

/** Inline content of a post's text, ready to render. */
sealed interface PostInline {
    data class Text(val text: String) : PostInline

    /** A link; [text] is as written, [href] always has a scheme (`https://` is added to bare domains). */
    data class Link(val text: String, val href: String, val target: LinkTarget) : PostInline

    /** An `@handle` the server resolved; [handle] is the account's current handle. */
    data class Mention(val text: String, val handle: String) : PostInline

    /** A `#topic` the server counted; [topic] is lowercase. */
    data class Topic(val text: String, val topic: String) : PostInline

    /** `code`, shown as written: links and mentions inside are plain text. */
    data class Code(val text: String) : PostInline

    data class Strong(val children: List<PostInline>) : PostInline
    data class Em(val children: List<PostInline>) : PostInline
    data class Strike(val children: List<PostInline>) : PostInline

    /** Hidden until tapped. */
    data class Spoiler(val children: List<PostInline>) : PostInline
}

/** A block of a post's text. */
sealed interface PostBlock {
    data class Paragraph(val inlines: List<PostInline>) : PostBlock

    /** A fenced code block, shown as written. */
    data class CodeBlock(val text: String, val language: String) : PostBlock
    data class Quote(val blocks: List<PostBlock>) : PostBlock

    /** [level] is 1 (largest) to 3. */
    data class Heading(val level: Int, val inlines: List<PostInline>) : PostBlock

    /** List items; ordered lists count up from [start]. */
    data class ListBlock(val ordered: Boolean, val start: Int, val items: List<List<PostInline>>) : PostBlock
}

/**
 * Reads post text the way the API and the other clients do: Markdown ([Markdown]), links (http(s)
 * URLs and bare domains such as `example.com/page`), `@mentions` and `#topics`. Only mentions and
 * topics the server resolved for the post are marked; others stay plain text.
 */
object PostText {

    /**
     * [content] as blocks. Links to one of [ownHosts] (`host` or `host:port`, e.g. this site's) are
     * [LinkTarget.Owned], [LinkTarget.Post] or [LinkTarget.Event].
     */
    fun parse(
        content: String,
        mentions: List<PostMention> = emptyList(),
        topics: List<String> = emptyList(),
        ownHosts: Set<String> = emptySet(),
    ): List<PostBlock> {
        val links = findLinks(content, ownHosts)
        // Links are taken out before reading Markdown, so `_` or `*` in a URL can't style text.
        val source = buildString {
            var end = 0
            for (link in links) {
                append(content, end, link.start)
                append(OBJECT)
                end = link.end
            }
            append(content, end, content.length)
        }
        val reader = Reader(links.map { it.inline }, mentions.associateBy { it.username.lowercase() }, topics.toSet())
        return Markdown.parse(source).map(reader::block)
    }

    /** The links in [content], in order. */
    fun links(content: String, ownHosts: Set<String> = emptySet()): List<PostInline.Link> =
        findLinks(content, ownHosts).map { it.inline }

    /**
     * Whether [content] links to another website the API can preview: a domain name (not an IP
     * address), with no port or credentials. Use it to skip asking for link previews.
     */
    fun hasWebsiteLinks(content: String, ownHosts: Set<String> = emptySet()): Boolean =
        links(content, ownHosts).any { it.target == LinkTarget.External && isWebsite(it.href) }

    /** Whether [href] is a website link the API previews (see [hasWebsiteLinks]). */
    fun isWebsite(href: String): Boolean {
        val authority = authority(href)
        // Credentials, a port, or an IPv6 address.
        if ('@' in authority || ':' in authority) return false
        return '.' in authority && !ipv4.matches(authority)
    }

    /** The first post, event or website link, which gets a card under the text. */
    fun firstEmbed(links: List<PostInline.Link>): PostInline.Link? = links.firstOrNull {
        it.target is LinkTarget.Post || it.target is LinkTarget.Event || (it.target == LinkTarget.External && isWebsite(it.href))
    }

    private const val OBJECT = '￼'

    private class Found(val start: Int, val end: Int, val inline: PostInline.Link)

    private class Reader(
        private val links: List<PostInline.Link>,
        private val mentions: Map<String, PostMention>,
        private val topics: Set<String>,
    ) {
        private var used = 0

        fun block(block: MdBlock): PostBlock = when (block) {
            is MdBlock.Paragraph -> PostBlock.Paragraph(inlines(block.nodes))
            is MdBlock.Fence -> PostBlock.CodeBlock(plain(block.text), block.language)
            is MdBlock.Quote -> PostBlock.Quote(block.blocks.map(::block))
            is MdBlock.Heading -> PostBlock.Heading(block.level, inlines(block.nodes))
            is MdBlock.ListBlock -> PostBlock.ListBlock(block.ordered, block.start, block.items.map(::inlines))
        }

        private fun inlines(nodes: List<MdNode>): List<PostInline> = nodes.flatMap { node ->
            when (node) {
                is MdNode.Text -> leaf(node.text)
                is MdNode.Code -> listOf(PostInline.Code(plain(node.text)))
                is MdNode.Strong -> listOf(PostInline.Strong(inlines(node.children)))
                is MdNode.Em -> listOf(PostInline.Em(inlines(node.children)))
                is MdNode.Strike -> listOf(PostInline.Strike(inlines(node.children)))
                is MdNode.Spoiler -> listOf(PostInline.Spoiler(inlines(node.children)))
            }
        }

        /** Text with its links put back, and topics and mentions marked. */
        private fun leaf(text: String): List<PostInline> = text.split(OBJECT).flatMapIndexed { index, piece ->
            buildList {
                if (index > 0) links.getOrNull(used++)?.let(::add)
                if (piece.isNotEmpty()) addAll(topicsAndMentions(piece))
            }
        }

        /** Text with the links put back as written, for code. */
        private fun plain(text: String): String = text.split(OBJECT).withIndex().joinToString("") { (index, piece) ->
            (if (index > 0) links.getOrNull(used++)?.text.orEmpty() else "") + piece
        }

        private fun topicsAndMentions(text: String): List<PostInline> {
            val marks = buildList {
                if (topics.isNotEmpty() && '#' in text) {
                    for (match in topicPattern.findAll(text)) {
                        val topic = match.groupValues[1].lowercase()
                        if (topic in topics) add(match.range.first to PostInline.Topic(match.value, topic))
                    }
                }
                if (mentions.isNotEmpty() && '@' in text) {
                    for (match in mentionPattern.findAll(text)) {
                        val mention = mentions[match.groupValues[1].lowercase()] ?: continue
                        add(match.range.first to PostInline.Mention(match.value, mention.handle))
                    }
                }
            }.sortedBy { it.first }
            if (marks.isEmpty()) return listOf(PostInline.Text(text))
            val out = mutableListOf<PostInline>()
            var end = 0
            for ((start, mark) in marks) {
                if (start < end) continue
                if (start > end) out += PostInline.Text(text.substring(end, start))
                out += mark
                end = start + (if (mark is PostInline.Topic) mark.text.length else (mark as PostInline.Mention).text.length)
            }
            if (end < text.length) out += PostInline.Text(text.substring(end))
            return out
        }
    }

    private const val TLDS =
        "com|net|org|io|dev|app|co|me|cc|de|uk|us|eu|fr|nl|ch|at|be|ca|au|jp|ru|it|es|se|no|fi|dk|pl|cz|" +
            "br|in|gg|tv|fm|sh|so|to|ly|gl|ai|xyz|info|biz|gov|edu|page|site|online|tech|link|live|blog|news|art|social"

    private val linkPattern = Regex(
        "(?<![\\w@.\\-/])(?:https?://[^\\s<>\"]+|(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+(?:$TLDS)(?![\\w-])(?::\\d{1,5})?(?:[/?#][^\\s<>\"]*)?)",
        RegexOption.IGNORE_CASE,
    )
    private val mentionPattern = Regex("(?<![\\p{L}\\p{N}_@/.])@([A-Za-z0-9_]{3,32})(?![\\p{L}\\p{N}_])")
    private val topicPattern = Regex("(?<![\\p{L}\\p{N}_&/#])#(\\p{L}[\\p{L}\\p{N}_]{0,31})(?![\\p{L}\\p{N}_#])")
    private val postPath = Regex("^/posts/([0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12})/?$", RegexOption.IGNORE_CASE)
    private val eventPath = Regex("^/events/([a-z0-9][a-z0-9-]{1,48})/?$")
    private val ipv4 = Regex("^(?:\\d+\\.){3}\\d+$")

    private fun findLinks(content: String, ownHosts: Set<String>): List<Found> {
        val owned = ownHosts.mapTo(HashSet()) { it.lowercase() }
        return linkPattern.findAll(content).mapNotNull { match ->
            val text = trimLink(match.value)
            if (text.isEmpty()) return@mapNotNull null
            val href = if (text.startsWith("http://", true) || text.startsWith("https://", true)) text else "https://$text"
            Found(match.range.first, match.range.first + text.length, PostInline.Link(text, href, target(href, owned)))
        }.toList()
    }

    private fun target(href: String, ownHosts: Set<String>): LinkTarget {
        val authority = authority(href).lowercase()
        if ('@' in authority || authority !in ownHosts) return LinkTarget.External
        val path = href.substringAfter("://").drop(authority.length).substringBefore('?').substringBefore('#')
        postPath.find(path)?.let { return LinkTarget.Post(it.groupValues[1].lowercase()) }
        eventPath.find(path)?.let { return LinkTarget.Event(it.groupValues[1]) }
        return LinkTarget.Owned
    }

    private fun authority(href: String) =
        href.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')

    /** Drops punctuation that ends the sentence rather than the link, and unmatched closing brackets. */
    private fun trimLink(value: String): String {
        var end = value.length
        while (end > 0) {
            val drop = when (value[end - 1]) {
                '.', ',', '!', '?', ':', ';', '\'', '"', '*', '_', '~', '|', '`' -> true
                ')' -> value.count(end, '(') < value.count(end, ')')
                ']' -> value.count(end, '[') < value.count(end, ']')
                else -> false
            }
            if (!drop) break
            end--
        }
        val trimmed = value.substring(0, end)
        // A bare "https://" is not a link.
        return if (trimmed.substringAfter("://", trimmed).isEmpty()) "" else trimmed
    }

    private fun String.count(end: Int, char: Char): Int {
        var n = 0
        for (i in 0 until end) if (this[i] == char) n++
        return n
    }
}
