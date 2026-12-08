package cc.ysocial.shared.text

import cc.ysocial.shared.contract.PostMention
import cc.ysocial.shared.text.PostInline.Link
import cc.ysocial.shared.text.PostInline.Mention
import cc.ysocial.shared.text.PostInline.Text
import cc.ysocial.shared.text.PostInline.Topic
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PostTextTest {

    private fun inlines(content: String, mentions: List<PostMention> = emptyList(), topics: List<String> = emptyList()) =
        (PostText.parse(content, mentions, topics).single() as PostBlock.Paragraph).inlines

    @Test
    fun plainTextStaysWhole() = assertEquals(listOf(Text("just words.")), inlines("just words."))

    @Test
    fun linksAreFoundWithAndWithoutScheme() {
        assertEquals(
            listOf(
                Text("see "),
                Link("https://example.com/a?b=1", "https://example.com/a?b=1", LinkTarget.External),
                Text(" and "),
                Link("docs.ysocial.cc/start", "https://docs.ysocial.cc/start", LinkTarget.External),
                Text("."),
            ),
            inlines("see https://example.com/a?b=1 and docs.ysocial.cc/start."),
        )
    }

    @Test
    fun trailingPunctuationAndUnmatchedBracketsAreNotPartOfTheLink() {
        val href = "https://en.wikipedia.org/wiki/Foo_(bar)"
        assertEquals(listOf(Text("("), Link(href, href, LinkTarget.External), Text(")!")), inlines("($href)!"))
    }

    @Test
    fun filesEmailsAndBareSchemesAreNotLinks() {
        for (text in listOf("notes.txt", "me@example.com", "https://", "v1.2.3")) {
            assertEquals(listOf(Text(text)), inlines(text), text)
        }
    }

    @Test
    fun markdownInsideALinkStaysInTheLink() {
        val href = "https://example.com/a_b_c*d"
        assertEquals(listOf(Text("x "), Link(href, href, LinkTarget.External), Text(" y")), inlines("x $href y"))
    }

    @Test
    fun onlyResolvedMentionsAndTopicsAreMarked() {
        val mentions = listOf(PostMention(id = "u2", handle = "moth_new", username = "moth"))
        assertEquals(
            listOf(Text("hi "), Mention("@Moth", "moth_new"), Text(" and @nobody "), Topic("#Kotlin", "kotlin"), Text(" #other, mail a@moth")),
            inlines("hi @Moth and @nobody #Kotlin #other, mail a@moth", mentions, topics = listOf("kotlin")),
        )
    }

    @Test
    fun markdownWrapsMarkedText() {
        val mentions = listOf(PostMention("u2", "moth", "moth"))
        assertEquals(
            listOf(PostInline.Strong(listOf(Text("hey "), Mention("@moth", "moth"))), Text(" "), PostInline.Spoiler(listOf(Text("secret")))),
            inlines("**hey @moth** ||secret||", mentions),
        )
    }

    @Test
    fun codeKeepsLinksAsText() {
        val blocks = PostText.parse("```\nsee example.com\n```\n`@moth`", listOf(PostMention("u2", "moth", "moth")))
        assertEquals(
            listOf(PostBlock.CodeBlock("see example.com", ""), PostBlock.Paragraph(listOf(PostInline.Code("@moth")))),
            blocks,
        )
    }

    @Test
    fun ownLinksPointToPostsAndEvents() {
        val own = setOf("ysocial.cc")
        val id = "0f8fad5b-d9cb-469f-a165-70867728950e"
        assertEquals(
            listOf(LinkTarget.Post(id), LinkTarget.Event("meetup-2026"), LinkTarget.Owned, LinkTarget.External),
            PostText.links("https://ysocial.cc/posts/${id.uppercase()} ysocial.cc/events/meetup-2026 https://ysocial.cc/settings https://other.cc/posts/$id", own)
                .map { it.target },
        )
    }

    @Test
    fun theFirstEmbeddableLinkGetsTheCard() {
        val links = PostText.links("http://localhost:3000/x then example.com and later.io")
        assertEquals("https://example.com", PostText.firstEmbed(links)?.href)
        assertNull(PostText.firstEmbed(PostText.links("no links")))
    }

    @Test
    fun websiteLinksNeedADomain() {
        assertTrue(PostText.hasWebsiteLinks("read example.com"))
        assertFalse(PostText.hasWebsiteLinks("http://localhost:3000/x"))
        assertFalse(PostText.hasWebsiteLinks("http://192.168.0.1/admin"))
        assertFalse(PostText.hasWebsiteLinks("https://example.com:8443/"))
        assertFalse(PostText.hasWebsiteLinks("https://ysocial.cc/posts/x", setOf("ysocial.cc")))
        assertFalse(PostText.hasWebsiteLinks("no links"))
    }
}
