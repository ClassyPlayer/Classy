package com.themoon.y1.views

/**
 * Subpixel text: turns coverage drawn at 3 × the width into one value for each colour stripe of a pixel, for a screen
 * whose stripes run red, green, blue from left to right (the Y2: macro photos of the screen). No Android types (JVM tests).
 *
 * The 5-tap filter is FreeType's default LCD filter (8, 77, 86, 77, 8 / 256): each stripe also takes some ink from its
 * neighbours, which keeps the colour fringes faint.
 */
object LcdFilter {
    private val TAPS = intArrayOf(8, 77, 86, 77, 8)

    /**
     * The pixel columns [x0] until [x1] (exclusive) of [a8] (an alpha bitmap of [w3] × [h], rows of [rowBytes] bytes,
     * drawn 3 times as wide), as two images of (x1 - x0) × h, 4 bytes R, G, B, A for each pixel (the memory of an
     * Android ARGB_8888 bitmap, premultiplied):
     * - [cover]: R, G, B = the coverage of each stripe, A = the largest of the three;
     * - [inverse]: opaque, R, G, B = 1 - the coverage of each stripe.
     */
    fun pack(
        a8: ByteArray, rowBytes: Int, w3: Int, h: Int, x0: Int, x1: Int,
        cover: ByteArray, inverse: ByteArray,
    ) {
        val out = x1 - x0
        for (y in 0 until h) {
            val row = y * rowBytes
            for (x in x0 until x1) {
                val s = 3 * x
                val r = stripe(a8, row, w3, s)
                val g = stripe(a8, row, w3, s + 1)
                val b = stripe(a8, row, w3, s + 2)
                val i = 4 * (y * out + (x - x0))
                cover[i] = r.toByte()
                cover[i + 1] = g.toByte()
                cover[i + 2] = b.toByte()
                cover[i + 3] = maxOf(r, g, b).toByte()
                inverse[i] = (255 - r).toByte()
                inverse[i + 1] = (255 - g).toByte()
                inverse[i + 2] = (255 - b).toByte()
                inverse[i + 3] = 0xFF.toByte()
            }
        }
    }

    /** The filtered coverage (0..255) of the stripe at subpixel column [s]. */
    private fun stripe(a8: ByteArray, row: Int, w3: Int, s: Int): Int {
        var sum = 0
        for (k in 0 until 5) {
            val sx = s + k - 2
            if (sx < 0 || sx >= w3) continue
            sum += TAPS[k] * (a8[row + sx].toInt() and 0xFF)
        }
        return (sum + 128) shr 8
    }

    /** The pixel columns that the subpixel ink columns [ink0] until [ink1] (exclusive) reach after the filter. */
    fun pixelColumns(ink0: Int, ink1: Int, w: Int): IntArray =
        intArrayOf(maxOf(0, (ink0 - 2) / 3), minOf(w, (ink1 + 2 + 2) / 3))
}
