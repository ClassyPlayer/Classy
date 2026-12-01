package com.themoon.y1.managers

/** The decode scale of a cover ([ArtDecode]). No Android types. */
object ArtSampling {
    /** The smallest power of 2 that makes both sides of a [w] × [h] picture at most [maxSide] (1 for an unknown size). */
    fun sampleToFit(w: Int, h: Int, maxSide: Int): Int {
        if (w <= 0 || h <= 0 || maxSide <= 0) return 1
        var sample = 1
        while (w / sample > maxSide || h / sample > maxSide) sample *= 2
        return sample
    }
}
