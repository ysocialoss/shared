package cc.ysocial.shared.media

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BlurhashTest {

    // The example hash from blurha.sh.
    private val hash = "LEHV6nWB2yk8pyo0adR*.7kCMdnj"

    @Test
    fun decodesToOpaquePixels() {
        val pixels = assertNotNull(Blurhash.decode(hash, 8, 6))
        assertEquals(48, pixels.size)
        assertTrue(pixels.all { it ushr 24 == 0xFF })
        // Not a flat colour.
        assertTrue(pixels.toSet().size > 1)
    }

    @Test
    fun aSingleComponentIsItsAverageColour() {
        // One component; average colour 0x0000FF (pure blue).
        val pixels = assertNotNull(Blurhash.decode("00" + encode83(0x0000FF, 4), 2, 2))
        assertTrue(pixels.all { it == 0xFF0000FF.toInt() })
    }

    @Test
    fun invalidHashesDecodeToNull() {
        assertNull(Blurhash.decode("", 4, 4))
        assertNull(Blurhash.decode("LEHV6n", 4, 4))
        assertNull(Blurhash.decode(hash.dropLast(1), 4, 4))
        assertNull(Blurhash.decode(hash.replaceRange(3, 4, "\""), 4, 4))
    }

    private fun encode83(value: Int, length: Int): String {
        val chars = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz#$%*+,-.:;=?@[]^_{|}~"
        var rest = value
        return CharArray(length) { index ->
            val divisor = (0 until length - 1 - index).fold(1) { acc, _ -> acc * 83 }
            chars[rest / divisor].also { rest %= divisor }
        }.concatToString()
    }
}
