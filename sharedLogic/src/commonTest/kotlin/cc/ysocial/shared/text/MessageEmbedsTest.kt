package cc.ysocial.shared.text

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MessageEmbedsTest {
    private val own = setOf("ysocial.cc")
    private val postId = "0b7d3f4e-1c2a-4b5c-8d9e-0f1a2b3c4d5e"

    @Test
    fun picksTheCardForEachKindOfLink() {
        val text = "https://ysocial.cc/posts/$postId https://ysocial.cc/@whz https://youtu.be/dQw4w9WgXcQ"
        assertEquals(
            listOf(
                MessageEmbed.Post("https://ysocial.cc/posts/$postId", "ysocial.cc", postId),
                MessageEmbed.Profile("https://ysocial.cc/@whz", "ysocial.cc", "whz"),
                MessageEmbed.YouTube("https://youtu.be/dQw4w9WgXcQ", "youtu.be", "dQw4w9WgXcQ"),
            ),
            MessageEmbeds.of(text, own),
        )
        assertEquals(
            listOf(
                MessageEmbed.Image("https://example.com/cat.PNG", "example.com"),
                MessageEmbed.Website("https://example.com/page", "example.com"),
                MessageEmbed.YouTube("https://www.youtube.com/watch?t=1&v=dQw4w9WgXcQ", "www.youtube.com", "dQw4w9WgXcQ"),
            ),
            MessageEmbeds.of("https://example.com/cat.PNG example.com/page https://www.youtube.com/watch?t=1&v=dQw4w9WgXcQ", own),
        )
    }

    @Test
    fun leavesOtherLinksAsText() {
        val plain = listOf(
            "http://example.com", "https://localhost:3000/a", "https://printer.local/x", "https://user@example.com",
            "https://example.com:8443/a", "https://ysocial.cc/events/advent", "https://ysocial.cc/settings",
        )
        for (link in plain) assertEquals(emptyList(), MessageEmbeds.of(link, own), link)
        // Not a valid video id: an ordinary website.
        assertEquals(listOf(MessageEmbed.Website("https://youtube.com/watch?v=short", "youtube.com")), MessageEmbeds.of("https://youtube.com/watch?v=short", own))
    }

    @Test
    fun looksAtTheFirstThreeDistinctLinksOnly() {
        val text = "https://a.com https://a.com http://b.com https://c.com https://d.com"
        assertEquals(listOf("https://a.com", "https://c.com"), MessageEmbeds.of(text).map { it.href })
    }

    @Test
    fun onlyACardWhenTheMessageIsJustAPostOrProfileLink() {
        assertTrue(MessageEmbeds.isOnlyCard("  https://ysocial.cc/@whz \n", own))
        assertTrue(MessageEmbeds.isOnlyCard("https://ysocial.cc/posts/$postId", own))
        assertFalse(MessageEmbeds.isOnlyCard("look https://ysocial.cc/@whz", own))
        assertFalse(MessageEmbeds.isOnlyCard("https://example.com", own))
    }
}
