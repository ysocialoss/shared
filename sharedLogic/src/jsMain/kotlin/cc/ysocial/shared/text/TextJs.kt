package cc.ysocial.shared.text

import cc.ysocial.shared.api.fromPlain
import cc.ysocial.shared.api.plainObject
import cc.ysocial.shared.contract.PostMention
import cc.ysocial.shared.contract.PostMentionListSerializer
import kotlin.js.JsName
import kotlin.js.JsStatic
import kotlinx.browser.window

/*
 * Post text for JS/TypeScript as plain trees with a `type` on every node, ready to render:
 *
 * Blocks: `{ type: "paragraph", inlines }`, `{ type: "codeBlock", text, language }`,
 * `{ type: "quote", blocks }`, `{ type: "heading", level, inlines }` (1 to 3),
 * `{ type: "list", ordered, start, items }` (`items` is an array of inline arrays).
 *
 * Inlines: `{ type: "text", text }`, `{ type: "code", text }`, `{ type: "link", text, href, target }`,
 * `{ type: "mention", text, handle }`, `{ type: "topic", text, topic }`, and
 * `{ type: "strong" | "em" | "strike" | "spoiler", children }`.
 *
 * A link's `target` is `{ type: "external" }`, `{ type: "owned" }`, `{ type: "post", postId }` or
 * `{ type: "event", slug }`.
 */

/**
 * [PostText] for JS/TypeScript: reads post text the way the API and the other clients do.
 * `ownHosts` (`host` or `host:port`) default to this page's host.
 */
@JsExport
@JsName("PostText")
class PostTextJs private constructor() {
    companion object {
        /**
         * [content] as blocks. Only the [mentions] (`{ id, handle, username }[]`) and [topics] the
         * server resolved for the post are marked; others stay plain text.
         */
        @JsStatic
        fun parse(
            content: String,
            mentions: dynamic = null,
            topics: Array<String>? = null,
            ownHosts: Array<String>? = null,
        ): Array<dynamic> =
            PostText.parse(content, mentions(mentions), topics?.toList().orEmpty(), hosts(ownHosts))
                .map(::blockToPlain).toTypedArray()

        /** A `Post`'s (or quoted post's) text as blocks, with its `mentions` and `topics`. */
        @JsStatic
        fun parsePost(post: dynamic, ownHosts: Array<String>? = null): Array<dynamic> {
            val topics: Array<String>? = post.topics.unsafeCast<Array<String>?>()
            return parse(post.content as? String ?: "", post.mentions, topics, ownHosts)
        }

        /** The links in [content], in order: `{ type: "link", text, href, target }[]`. */
        @JsStatic
        fun links(content: String, ownHosts: Array<String>? = null): Array<dynamic> =
            PostText.links(content, hosts(ownHosts)).map(::inlineToPlain).toTypedArray()

        /** Whether [content] links to another website the API can preview. */
        @JsStatic
        fun hasWebsiteLinks(content: String, ownHosts: Array<String>? = null): Boolean =
            PostText.hasWebsiteLinks(content, hosts(ownHosts))

        /** Whether [href] is a website link the API previews. */
        @JsStatic
        fun isWebsite(href: String): Boolean = PostText.isWebsite(href)

        /** The first post, event or website link in [content], which gets a card under the text, or `null`. */
        @JsStatic
        fun firstEmbed(content: String, ownHosts: Array<String>? = null): dynamic =
            PostText.firstEmbed(PostText.links(content, hosts(ownHosts)))?.let(::inlineToPlain)
    }
}

/** [Markdown] for JS/TypeScript: the small dialect posts are written in, without links. */
@JsExport
@JsName("Markdown")
class MarkdownJs private constructor() {
    companion object {
        /** [source] as blocks (see `PostText` for the shapes; there are no links, mentions or topics). */
        @JsStatic
        fun parse(source: String): Array<dynamic> = Markdown.parse(source).map(::mdBlockToPlain).toTypedArray()

        /** [source] as inlines. */
        @JsStatic
        fun parseInline(source: String): Array<dynamic> = Markdown.parseInline(source).map(::mdNodeToPlain).toTypedArray()
    }
}

/** [Emoji] for JS/TypeScript. */
@JsExport
@JsName("Emoji")
class EmojiJs private constructor() {
    companion object {
        /** Posts of at most this many emoji and nothing else are shown large. */
        @JsStatic
        val JUMBO_MAX: Int = Emoji.JUMBO_MAX

        /** Posts of at most this many emoji are shown largest. */
        @JsStatic
        val JUMBO_LARGEST_MAX: Int = Emoji.JUMBO_LARGEST_MAX

        /** How many emoji [text] consists of, or 0 when it has anything else besides whitespace. */
        @JsStatic
        fun onlyCount(text: String): Int = Emoji.onlyCount(text)
    }
}

private fun mentions(value: dynamic): List<PostMention> =
    if (value == null) emptyList() else fromPlain(PostMentionListSerializer, value)

private fun hosts(ownHosts: Array<String>?): Set<String> = ownHosts?.toSet() ?: setOf(window.location.host)

internal fun blockToPlain(block: PostBlock): dynamic = when (block) {
    is PostBlock.Paragraph -> plainObject("type" to "paragraph", "inlines" to inlines(block.inlines))
    is PostBlock.CodeBlock -> plainObject("type" to "codeBlock", "text" to block.text, "language" to block.language)
    is PostBlock.Quote -> plainObject("type" to "quote", "blocks" to block.blocks.map(::blockToPlain).toTypedArray())
    is PostBlock.Heading -> plainObject("type" to "heading", "level" to block.level, "inlines" to inlines(block.inlines))
    is PostBlock.ListBlock -> plainObject(
        "type" to "list",
        "ordered" to block.ordered,
        "start" to block.start,
        "items" to block.items.map(::inlines).toTypedArray(),
    )
}

private fun inlines(inlines: List<PostInline>): Array<dynamic> = inlines.map(::inlineToPlain).toTypedArray()

internal fun inlineToPlain(inline: PostInline): dynamic = when (inline) {
    is PostInline.Text -> plainObject("type" to "text", "text" to inline.text)
    is PostInline.Code -> plainObject("type" to "code", "text" to inline.text)
    is PostInline.Link -> plainObject(
        "type" to "link",
        "text" to inline.text,
        "href" to inline.href,
        "target" to targetToPlain(inline.target),
    )
    is PostInline.Mention -> plainObject("type" to "mention", "text" to inline.text, "handle" to inline.handle)
    is PostInline.Topic -> plainObject("type" to "topic", "text" to inline.text, "topic" to inline.topic)
    is PostInline.Strong -> plainObject("type" to "strong", "children" to inlines(inline.children))
    is PostInline.Em -> plainObject("type" to "em", "children" to inlines(inline.children))
    is PostInline.Strike -> plainObject("type" to "strike", "children" to inlines(inline.children))
    is PostInline.Spoiler -> plainObject("type" to "spoiler", "children" to inlines(inline.children))
}

private fun targetToPlain(target: LinkTarget): dynamic = when (target) {
    LinkTarget.External -> plainObject("type" to "external")
    LinkTarget.Owned -> plainObject("type" to "owned")
    is LinkTarget.Post -> plainObject("type" to "post", "postId" to target.postId)
    is LinkTarget.Event -> plainObject("type" to "event", "slug" to target.slug)
}

private fun mdBlockToPlain(block: MdBlock): dynamic = when (block) {
    is MdBlock.Paragraph -> plainObject("type" to "paragraph", "inlines" to mdNodes(block.nodes))
    is MdBlock.Fence -> plainObject("type" to "codeBlock", "text" to block.text, "language" to block.language)
    is MdBlock.Quote -> plainObject("type" to "quote", "blocks" to block.blocks.map(::mdBlockToPlain).toTypedArray())
    is MdBlock.Heading -> plainObject("type" to "heading", "level" to block.level, "inlines" to mdNodes(block.nodes))
    is MdBlock.ListBlock -> plainObject(
        "type" to "list",
        "ordered" to block.ordered,
        "start" to block.start,
        "items" to block.items.map(::mdNodes).toTypedArray(),
    )
}

private fun mdNodes(nodes: List<MdNode>): Array<dynamic> = nodes.map(::mdNodeToPlain).toTypedArray()

private fun mdNodeToPlain(node: MdNode): dynamic = when (node) {
    is MdNode.Text -> plainObject("type" to "text", "text" to node.text)
    is MdNode.Code -> plainObject("type" to "code", "text" to node.text)
    is MdNode.Strong -> plainObject("type" to "strong", "children" to mdNodes(node.children))
    is MdNode.Em -> plainObject("type" to "em", "children" to mdNodes(node.children))
    is MdNode.Strike -> plainObject("type" to "strike", "children" to mdNodes(node.children))
    is MdNode.Spoiler -> plainObject("type" to "spoiler", "children" to mdNodes(node.children))
}

/**
 * [MessageEmbeds] for JS/TypeScript: which links in a direct message get a card. `ownHosts`
 * (`host` or `host:port`) default to this page's host.
 */
@JsExport
@JsName("MessageEmbeds")
class MessageEmbedsJs private constructor() {
    companion object {
        /** At most this many links per message are looked at, cards or not. */
        @JsStatic
        val MAX: Int = MessageEmbeds.MAX

        /**
         * The cards for [text]'s links, in order: `{ kind: "post", href, host, postId }`,
         * `{ kind: "profile", href, host, handle }`, `{ kind: "youtube", href, host, videoId }`,
         * or `{ kind: "image" | "website", href, host }`.
         */
        @JsStatic
        fun of(text: String, ownHosts: Array<String>? = null): Array<dynamic> =
            MessageEmbeds.of(text, hosts(ownHosts)).map(::embedToPlain).toTypedArray()

        /** The message is nothing but one post or profile link: show only its card, not the text. */
        @JsStatic
        fun isOnlyCard(text: String, ownHosts: Array<String>? = null): Boolean = MessageEmbeds.isOnlyCard(text, hosts(ownHosts))
    }
}

private fun embedToPlain(embed: MessageEmbed): dynamic = when (embed) {
    is MessageEmbed.Post -> plainObject("kind" to "post", "href" to embed.href, "host" to embed.host, "postId" to embed.postId)
    is MessageEmbed.Profile -> plainObject("kind" to "profile", "href" to embed.href, "host" to embed.host, "handle" to embed.handle)
    is MessageEmbed.YouTube -> plainObject("kind" to "youtube", "href" to embed.href, "host" to embed.host, "videoId" to embed.videoId)
    is MessageEmbed.Image -> plainObject("kind" to "image", "href" to embed.href, "host" to embed.host)
    is MessageEmbed.Website -> plainObject("kind" to "website", "href" to embed.href, "host" to embed.host)
}
