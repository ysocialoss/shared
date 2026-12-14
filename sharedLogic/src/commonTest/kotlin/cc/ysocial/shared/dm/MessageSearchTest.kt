package cc.ysocial.shared.dm

import kotlin.test.Test
import kotlin.test.assertEquals

class MessageSearchTest {
    private var next = 0

    private fun message(sender: String, payload: DmPayload) =
        DmMessage("m${++next}", sender, "$next", "2026-01-01T00:00:00Z", null, emptyList(), emptyList(), emptyList(), null, payload)

    private val search = MessageSearch("me").apply {
        add(
            listOf(
                message("me", DmPayload("Crème brûlée recipe")),
                message("them", DmPayload("see https://example.org/recipe")),
                message("them", DmPayload("", poll = MessagePoll("Dinner?", listOf("Yes", "No")))),
                message("them", DmPayload("Łódź")),
            ),
        )
    }

    private fun ids(query: String, sender: SearchSender = SearchSender.Anyone, content: MessageContent? = null) =
        search.find(query, sender, content).map { it.message.id }

    @Test
    fun findsEveryWordWithoutAccentsNewestFirst() {
        assertEquals(listOf("m2", "m1"), ids("RECIPE"))
        assertEquals(listOf("m1"), ids("recipe creme"))
        assertEquals(listOf("m4"), ids("lodz"))
        assertEquals(emptyList(), ids("recipe dinner"))
        val hit = search.find("brulee").single()
        assertEquals("brûlée", hit.text.substring(hit.at, hit.at + hit.length))
    }

    @Test
    fun filtersWithoutAQuery() {
        assertEquals(emptyList(), ids(""))
        assertEquals(listOf("m1"), ids("", SearchSender.Me))
        assertEquals(listOf("m3"), ids("", content = MessageContent.Poll))
        assertEquals(listOf("m2"), ids("recipe", SearchSender.Others, MessageContent.Link))
    }
}
