package cc.ysocial.shared.composer

import cc.ysocial.shared.api.DraftPoll
import cc.ysocial.shared.api.PostInput
import cc.ysocial.shared.api.VoiceChatAudience
import cc.ysocial.shared.api.VoiceChatInput
import cc.ysocial.shared.api.PollInput
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PostComposerTest {

    @Test
    fun lengthCountsCodePointsAfterTrimming() {
        assertEquals(0, PostComposer.length("  \n "))
        assertEquals(5, PostComposer.length("  hello \n"))
        // An emoji outside the BMP is one character, like on the server.
        assertEquals(2, PostComposer.length("a😀"))
    }

    @Test
    fun blankLinesAreCutToTwo() {
        assertEquals(Completion("a\n\n\nb", 5), PostComposer.limitBlankLines("a\n\n\nb"))
        assertEquals(Completion("a\n\n\nb", 5), PostComposer.limitBlankLines("a\n\n\n\n\nb"))
        // The caret behind the removed lines moves back with the text.
        assertEquals(Completion("a\n\n\nb", 4), PostComposer.limitBlankLines("a\n\n\n\n\nb", 6))
        assertEquals(Completion("a\n \n\nb", 6), PostComposer.limitBlankLines("a\n \n\n \n\nb"))
        assertEquals(Completion("\n\nb", 3), PostComposer.limitBlankLines("\n\n\n\nb"))
        assertEquals(Completion("a\nb", 3), PostComposer.limitBlankLines("a\u2028b"))
    }

    @Test
    fun ringFillsBetweenItsStartAndTheLimit() {
        assertFalse(PostComposer.ringVisible(1599))
        assertTrue(PostComposer.ringVisible(1600))
        assertEquals(0f, PostComposer.ringProgress(100))
        assertEquals(0.5f, PostComposer.ringProgress(1800))
        assertEquals(1f, PostComposer.ringProgress(2500))
    }

    @Test
    fun pollsNeedATitleAndDistinctOptions() {
        val poll = DraftPoll("Lunch?", listOf("Pizza", "Pasta"))
        assertTrue(PostComposer.pollValid(poll))
        assertFalse(PostComposer.pollValid(poll.copy(title = "  ")))
        assertFalse(PostComposer.pollValid(poll.copy(options = listOf("Pizza"))))
        assertFalse(PostComposer.pollValid(poll.copy(options = listOf("Pizza", " "))))
        assertFalse(PostComposer.pollValid(poll.copy(options = List(7) { "o$it" })))
        assertFalse(PostComposer.pollValid(poll.copy(options = listOf("Pizza", " pizza "))))
        assertFalse(PostComposer.pollValid(poll.copy(title = "x".repeat(121))))
        assertFalse(PostComposer.pollValid(poll.copy(options = listOf("Pizza", "x".repeat(81)))))
        assertEquals(setOf(2), PostComposer.duplicateOptions(listOf("A", "b", " a", "")))
        assertEquals(emptySet(), PostComposer.duplicateOptions(listOf("", "")))
    }

    @Test
    fun pollInputIsTrimmedAndOnlyForValidPolls() {
        assertEquals(
            PollInput("Lunch?", listOf("Pizza", "Pasta"), anonymous = true),
            PostComposer.pollInput(DraftPoll(" Lunch? ", listOf("Pizza ", " Pasta"), anonymous = true)),
        )
        assertNull(PostComposer.pollInput(PostComposer.emptyPoll()))
    }

    @Test
    fun publishingNeedsSomethingWithinTheLimitAndNothingUploading() {
        val text = ComposerState(text = "Hello")
        assertTrue(PostComposer.canPublish(text))
        assertFalse(PostComposer.canPublish(ComposerState(text = "   ")))
        assertTrue(PostComposer.canPublish(ComposerState(text = "", hasGif = true)))
        assertTrue(PostComposer.canPublish(ComposerState(text = "", imageCount = 1)))
        assertFalse(PostComposer.canPublish(text.copy(canPost = false)))
        assertFalse(PostComposer.canPublish(text.copy(imagesBusy = true)))
        assertFalse(PostComposer.canPublish(text.copy(voiceBusy = true)))
        assertFalse(PostComposer.canPublish(text.copy(text = "x".repeat(2001))))
        assertTrue(PostComposer.canPublish(text.copy(text = "x".repeat(2000))))
        assertFalse(PostComposer.canPublish(text.copy(poll = PostComposer.emptyPoll())))
        assertTrue(PostComposer.canPublish(ComposerState(text = "", poll = DraftPoll("Q", listOf("a", "b")))))
    }

    @Test
    fun voiceMessagesCannotBeSavedAsDrafts() {
        val state = ComposerState(text = "Hello")
        assertTrue(PostComposer.canSaveDraft(state))
        assertFalse(PostComposer.canSaveDraft(state.copy(hasVoice = true)))
        assertFalse(PostComposer.canSaveDraft(state.copy(voiceBusy = true)))
        assertFalse(PostComposer.canSaveDraft(state.copy(imagesBusy = true)))
        assertFalse(PostComposer.canSaveDraft(ComposerState(text = " ")))
        // An unfinished poll can be saved, unlike posted.
        assertTrue(PostComposer.canSaveDraft(ComposerState(text = "", poll = PostComposer.emptyPoll())))
    }

    @Test
    fun snapshotsTellWhetherTheComposerChanged() {
        assertEquals(ComposerSnapshot.EMPTY, ComposerSnapshot(text = ""))
        assertNotEquals(ComposerSnapshot.EMPTY, ComposerSnapshot(songId = 3))
    }

    @Test
    fun topicQueryFindsTheTopicAtTheCaret() {
        assertEquals(TopicQuery(6, 13, "kot"), TopicQuery.at("Hello #Kotlin", 10))
        assertEquals(TopicQuery(0, 3, "ab"), TopicQuery.at("#ab", 3))
        assertNull(TopicQuery.at("Hello #", 7))
        assertNull(TopicQuery.at("a#bc", 4))
        assertNull(TopicQuery.at("&#bc", 4))
        assertNull(TopicQuery.at("#1bc", 4))
        assertNull(TopicQuery.at("Hello #Kotlin ", 14))
        assertEquals(TopicQuery(0, 33, "aaaa"), TopicQuery.at("#" + "a".repeat(32), 5))
        assertNull(TopicQuery.at("#" + "a".repeat(33), 5))
        assertNull(TopicQuery.at("abc", 9))
    }

    @Test
    fun topicCompletionAddsASpaceUnlessOneFollows() {
        assertEquals(Completion("Hi #kotlin ", 11), TopicQuery.at("Hi #kot", 7)!!.complete("Hi #kot", "kotlin"))
        assertEquals(Completion("Hi #kotlin there", 11), TopicQuery.at("Hi #ko there", 6)!!.complete("Hi #ko there", "kotlin"))
        // The whole word is replaced, also the part after the caret.
        assertEquals(Completion("#kotlin ", 8), TopicQuery.at("#kotx", 2)!!.complete("#kotx", "kotlin"))
    }

    @Test
    fun mentionQueryNeedsTheCaretRightAfterTheHandle() {
        assertEquals(MentionQuery(3, 7, "ann"), MentionQuery.at("Hi @Ann", 7))
        assertEquals(MentionQuery(0, 2, "a"), MentionQuery.at("@a and more", 2))
        assertNull(MentionQuery.at("Hi @Ann", 5))
        assertNull(MentionQuery.at("mail@ann", 8))
        assertNull(MentionQuery.at("Hi @", 4))
        assertNull(MentionQuery.at("a.b/@ann", 8))
    }

    @Test
    fun mentionCompletionReplacesTheTypedHandle() {
        val text = "Hi @an, look"
        val query = MentionQuery.at(text, 6)!!
        assertEquals(Completion("Hi @anna , look", 9), query.complete(text, "anna"))
    }

    @Test
    fun inspirationPicksADifferentQuote() {
        val first = ComposerInspiration.pick(random = Random(1))
        repeat(20) { assertNotEquals(first, ComposerInspiration.pick(not = first, random = Random(it))) }
        assertEquals("„Become who you are.“", ComposerInspiration.label("Become who you are."))
    }

    @Test
    fun editsNeedAChangeAndSomethingLeft() {
        assertFalse(PostComposer.canSaveEdit("Hi", " Hi ", hasAttachment = false))
        assertTrue(PostComposer.canSaveEdit("Hi", "Hi!", hasAttachment = false))
        assertFalse(PostComposer.canSaveEdit("Hi", " ", hasAttachment = false))
        assertTrue(PostComposer.canSaveEdit("Hi", " ", hasAttachment = true))
        assertFalse(PostComposer.canSaveEdit("Hi", "x".repeat(PostComposer.LIMIT + 1), hasAttachment = false))
    }

    @Test
    fun aVoiceChatNeedsATitleAndSomeoneWhoCanJoin() {
        val friends = VoiceChatAudience.Friends
        assertEquals(
            PostInput("Late night", voiceChat = VoiceChatInput("friends", listOf("a"))),
            PostComposer.voiceChatPost("  Late \n night ", friends, listOf("a", "a")),
        )
        assertEquals(null, PostComposer.voiceChatPost("  ", friends, emptyList()))
        assertEquals(null, PostComposer.voiceChatPost("x".repeat(2001), friends, emptyList()))
        assertEquals(null, PostComposer.voiceChatPost("Hi", VoiceChatAudience.People, emptyList()))
        assertEquals("people", PostComposer.voiceChatPost("Hi", VoiceChatAudience.People, listOf("a"))?.voiceChat?.audience)
        assertEquals(null, PostComposer.voiceChatPost("Hi", friends, List(51) { "$it" }))
    }
}
