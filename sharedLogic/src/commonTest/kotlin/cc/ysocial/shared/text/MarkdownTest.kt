package cc.ysocial.shared.text

import cc.ysocial.shared.text.MdBlock.Fence
import cc.ysocial.shared.text.MdBlock.Heading
import cc.ysocial.shared.text.MdBlock.ListBlock
import cc.ysocial.shared.text.MdBlock.Paragraph
import cc.ysocial.shared.text.MdBlock.Quote
import cc.ysocial.shared.text.MdNode.Code
import cc.ysocial.shared.text.MdNode.Em
import cc.ysocial.shared.text.MdNode.Spoiler
import cc.ysocial.shared.text.MdNode.Strike
import cc.ysocial.shared.text.MdNode.Strong
import cc.ysocial.shared.text.MdNode.Text
import kotlin.test.Test
import kotlin.test.assertEquals

class MarkdownTest {

    @Test
    fun inlineStyles() {
        assertEquals(
            listOf(
                Strong(listOf(Text("bold"))), Text(" "), Em(listOf(Text("it"))), Text(" "), Strike(listOf(Text("gone"))),
                Text(" "), Spoiler(listOf(Text("hidden"))), Text(" "), Code("x * y"), Text(" "), Strong(listOf(Em(listOf(Text("both"))))),
            ),
            Markdown.parseInline("**bold** _it_ ~~gone~~ ||hidden|| ` x * y ` ***both***"),
        )
    }

    @Test
    fun unmatchedAndEscapedMarkersStayText() {
        assertEquals(listOf(Text("2 * 3 = 6, snake_case_name, *not")), Markdown.parseInline("2 * 3 = 6, snake_case_name, *not"))
        assertEquals(listOf(Text("*literal*")), Markdown.parseInline("\\*literal\\*"))
        assertEquals(listOf(Text("~one~")), Markdown.parseInline("~one~"))
    }

    @Test
    fun blocks() {
        assertEquals(
            listOf(
                Heading(2, listOf(Text("Title"))),
                Quote(listOf(Paragraph(listOf(Text("said\nthis"))))),
                ListBlock(ordered = false, start = 1, items = listOf(listOf(Text("a")), listOf(Text("b")))),
                ListBlock(ordered = true, start = 3, items = listOf(listOf(Text("c")))),
                Fence("val x = 1", "kotlin"),
                Paragraph(listOf(Text("end"))),
            ),
            Markdown.parse("## Title\n> said\n> this\n- a\n* b\n3. c\n```kotlin\nval x = 1\n```\nend"),
        )
    }

    @Test
    fun hashtagsAndUnclosedFencesAreNotBlocks() {
        assertEquals(listOf(Paragraph(listOf(Text("#topic\n```\nopen")))), Markdown.parse("#topic\n```\nopen"))
    }

    @Test
    fun plainTextIsOneParagraph() = assertEquals(listOf(Paragraph(listOf(Text("hello\nthere")))), Markdown.parse("hello\nthere"))
}
