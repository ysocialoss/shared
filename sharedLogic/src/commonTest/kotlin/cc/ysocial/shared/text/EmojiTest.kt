package cc.ysocial.shared.text

import kotlin.test.Test
import kotlin.test.assertEquals

class EmojiTest {

    @Test
    fun countsEmojiOnlyText() {
        assertEquals(1, Emoji.onlyCount("😀"))
        assertEquals(3, Emoji.onlyCount(" 😀 🎉\n🔥 "))
        // Skin tone, family (joined), flag, keycap, heart with selector.
        assertEquals(5, Emoji.onlyCount("👍🏽👨‍👩‍👧🇩🇪1️⃣❤️"))
    }

    @Test
    fun anythingElseIsZero() {
        assertEquals(0, Emoji.onlyCount("hi 😀"))
        assertEquals(0, Emoji.onlyCount(""))
        assertEquals(0, Emoji.onlyCount("123"))
        // A text-style symbol without the emoji selector.
        assertEquals(0, Emoji.onlyCount("☺"))
    }
}
