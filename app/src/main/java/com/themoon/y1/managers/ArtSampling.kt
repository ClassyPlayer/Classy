package com.themoon.y1.managers

/** The decode scale of a cover ([ArtDecode]). No Android types. */
object ArtSampling {
    /**
     * The smallest power of 2 that makes both sides of a [w] × [h] picture at most [maxSide] (1 for an unknown size).
     * The JPEG decoder rounds a scaled side up (1025 / 2 = 513), so the check rounds up too.
     */
    fun sampleToFit(w: Int, h: Int, maxSide: Int): Int {
        if (w <= 0 || h <= 0 || maxSide <= 0) return 1
        var sample = 1
        while (divUp(w, sample) > maxSide || divUp(h, sample) > maxSide) sample *= 2
        return sample
    }

    private fun divUp(a: Int, b: Int): Int = a / b + if (a % b != 0) 1 else 0

    /** A square part of a picture: its [left], its [top] and its [side] (px). */
    data class Square(val left: Int, val top: Int, val side: Int)

    /**
     * The largest square in the middle of a [w] × [h] picture: the part that Now Playing shows of a cover that is
     * not square (centerCrop). A thumbnail is made from this part, not from the full cover made square.
     */
    fun centreSquare(w: Int, h: Int): Square {
        val side = minOf(w, h).coerceAtLeast(0)
        return Square((w - side) / 2, (h - side) / 2, side)
    }
}
