package com.themoon.y1.managers

import kotlin.math.ln

/**
 * The EQ presets: the app's own curves for the preset names, the same in each EQ engine. Before, the names played the
 * presets of the platform effect bundle by number (Normal, Classical, Dance, …), so "Bass Booster" played "Dance", and
 * presets 10–13 and the 10-band EQ played nothing. No Android types.
 */
object EqPresets {
    /** Centre frequencies (Hz) of the 10 bands of [Y1EqAudioProcessor]. */
    val BAND_HZ = intArrayOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)

    /** The preset names, in the order of the saved ids "preset_N". 0 is Off. */
    val NAMES = listOf(
        "Off", "Acoustic", "Bass Booster", "Bass Reducer", "Classical", "Electronic", "Hip Hop", "Jazz", "Latin",
        "Loudness", "Pop", "R&B", "Rock", "Vocal Booster"
    )

    /** Levels in dB at [BAND_HZ], one row for each name of [NAMES] after Off. */
    private val CURVES_DB = arrayOf(
        doubleArrayOf(4.5, 4.5, 3.5, 1.0, 1.5, 1.5, 3.0, 3.5, 3.0, 2.0), // Acoustic
        doubleArrayOf(5.5, 4.5, 3.5, 2.5, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0), // Bass Booster
        doubleArrayOf(-5.5, -4.5, -3.5, -2.5, -1.0, 0.0, 0.0, 0.0, 0.0, 0.0), // Bass Reducer
        doubleArrayOf(4.5, 3.5, 3.0, 2.5, -1.5, -1.5, 0.0, 2.0, 3.0, 3.5), // Classical
        doubleArrayOf(4.0, 3.5, 1.0, 0.0, -2.0, 2.0, 1.0, 1.0, 3.5, 4.5), // Electronic
        doubleArrayOf(5.0, 4.0, 1.5, 3.0, -1.0, -1.0, 1.5, -0.5, 2.0, 3.0), // Hip Hop
        doubleArrayOf(4.0, 3.0, 1.5, 2.0, -1.5, -1.5, 0.0, 1.5, 3.0, 3.5), // Jazz
        doubleArrayOf(4.5, 3.0, 0.0, 0.0, -1.5, -1.5, -1.5, 0.0, 3.0, 4.5), // Latin
        doubleArrayOf(6.0, 4.5, 2.0, 0.0, -1.0, -1.0, 0.0, 2.0, 4.0, 5.0), // Loudness
        doubleArrayOf(-1.5, -1.0, 0.0, 2.0, 4.0, 4.0, 2.0, 0.0, -1.0, -1.5), // Pop
        doubleArrayOf(3.0, 6.5, 5.5, 1.5, -2.0, -1.5, 2.0, 2.5, 3.0, 3.5), // R&B
        doubleArrayOf(5.0, 4.0, 3.0, 1.5, -0.5, -1.0, 0.5, 2.5, 3.5, 4.5), // Rock
        doubleArrayOf(-1.5, -3.0, -3.0, 1.5, 3.5, 3.5, 3.0, 1.5, 0.0, -1.5), // Vocal Booster
    )

    /** The levels in millibels of preset [index] at [BAND_HZ]; Off and an unknown index are flat. */
    fun levels(index: Int): IntArray {
        val curve = CURVES_DB.getOrNull(index - 1) ?: return IntArray(BAND_HZ.size)
        return IntArray(BAND_HZ.size) { Math.round(curve[it] * 100).toInt() }
    }

    /**
     * The level of the curve [levels] (millibels at [BAND_HZ]) at [hz]: on a log-frequency axis, a straight line
     * between the two nearest bands; below the first or above the last band, the level of that band.
     */
    fun levelAt(levels: IntArray, hz: Int): Int {
        if (hz <= BAND_HZ.first()) return levels.first()
        if (hz >= BAND_HZ.last()) return levels.last()
        val i = BAND_HZ.indexOfLast { it <= hz }
        val f = (ln(hz.toDouble()) - ln(BAND_HZ[i].toDouble())) / (ln(BAND_HZ[i + 1].toDouble()) - ln(BAND_HZ[i].toDouble()))
        return Math.round(levels[i] + f * (levels[i + 1] - levels[i])).toInt()
    }
}
