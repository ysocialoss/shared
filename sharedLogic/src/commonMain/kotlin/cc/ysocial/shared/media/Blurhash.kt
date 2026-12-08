package cc.ysocial.shared.media

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.withSign

/**
 * Decodes BlurHash placeholders (https://blurha.sh), as the API sends them for post images.
 * Decode at a small size (such as 32 × 32) and let the platform scale the result up.
 */
object Blurhash {

    /**
     * The placeholder as [width] × [height] opaque ARGB pixels, row by row, or null when [hash] is
     * not a valid BlurHash. [punch] raises or lowers the contrast.
     */
    fun decode(hash: String, width: Int, height: Int, punch: Float = 1f): IntArray? {
        require(width in 1..256 && height in 1..256) { "decode at most 256 × 256 pixels" }
        if (hash.length < 6) return null
        val sizeFlag = decode83(hash, 0, 1) ?: return null
        val componentsX = sizeFlag % 9 + 1
        val componentsY = sizeFlag / 9 + 1
        if (hash.length != 4 + 2 * componentsX * componentsY) return null

        val quantisedMax = decode83(hash, 1, 2) ?: return null
        val maxValue = (quantisedMax + 1) / 166f * punch
        val colors = Array(componentsX * componentsY) { index ->
            if (index == 0) {
                val value = decode83(hash, 2, 6) ?: return null
                floatArrayOf(srgbToLinear(value shr 16), srgbToLinear((value shr 8) and 255), srgbToLinear(value and 255))
            } else {
                val start = 4 + index * 2
                val value = decode83(hash, start, start + 2) ?: return null
                floatArrayOf(
                    signedPow2((value / (19 * 19) - 9) / 9f) * maxValue,
                    signedPow2((value / 19 % 19 - 9) / 9f) * maxValue,
                    signedPow2((value % 19 - 9) / 9f) * maxValue,
                )
            }
        }

        val cosX = FloatArray(width * componentsX) { cos(PI * (it / componentsX) * (it % componentsX) / width).toFloat() }
        val cosY = FloatArray(height * componentsY) { cos(PI * (it / componentsY) * (it % componentsY) / height).toFloat() }
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var r = 0f
                var g = 0f
                var b = 0f
                for (j in 0 until componentsY) {
                    for (i in 0 until componentsX) {
                        val basis = cosX[x * componentsX + i] * cosY[y * componentsY + j]
                        val color = colors[j * componentsX + i]
                        r += color[0] * basis
                        g += color[1] * basis
                        b += color[2] * basis
                    }
                }
                pixels[y * width + x] = (0xFF shl 24) or (linearToSrgb(r) shl 16) or (linearToSrgb(g) shl 8) or linearToSrgb(b)
            }
        }
        return pixels
    }

    private const val CHARS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz#$%*+,-.:;=?@[]^_{|}~"

    private fun decode83(hash: String, start: Int, end: Int): Int? {
        var value = 0
        for (i in start until end) {
            val digit = CHARS.indexOf(hash[i])
            if (digit < 0) return null
            value = value * 83 + digit
        }
        return value
    }

    private fun signedPow2(value: Float) = (value * value).withSign(value)

    private fun srgbToLinear(value: Int): Float {
        val v = value / 255f
        return if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
    }

    private fun linearToSrgb(value: Float): Int {
        val v = value.coerceIn(0f, 1f)
        val srgb = if (v <= 0.0031308f) v * 12.92f else 1.055f * v.pow(1 / 2.4f) - 0.055f
        return (srgb * 255 + 0.5f).toInt().coerceIn(0, 255)
    }
}
