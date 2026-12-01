package com.themoon.y1.views

/**
 * The columns with ink in an ALPHA_8 text bitmap ([ClassyTextView] keeps only them in its cache). No Android types.
 */
object TextInk {
    /**
     * First and end (exclusive) column with a non-zero byte in the [w] × [h] area of [pixels] (rows of [rowBytes]
     * bytes), or null when the area has no ink.
     */
    fun columns(pixels: ByteArray, rowBytes: Int, w: Int, h: Int): IntArray? {
        var x0 = w
        var x1 = 0
        for (y in 0 until h) {
            val o = y * rowBytes
            // Only the columns left of the ink found so far and right of it can change the result
            var x = 0
            while (x < x0) {
                if (pixels[o + x].toInt() != 0) { x0 = x; break }
                x++
            }
            x = w - 1
            while (x >= x1 && x >= x0) {
                if (pixels[o + x].toInt() != 0) { x1 = x + 1; break }
                x--
            }
        }
        return if (x1 > x0) intArrayOf(x0, x1) else null
    }
}
