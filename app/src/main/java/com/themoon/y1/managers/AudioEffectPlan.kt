package com.themoon.y1.managers

/**
 * The sound settings that decide which audio effects run.
 *
 * @param eqProfile "preset_N" or "custom_<name>" (pref "eq_profile_id").
 * @param eqBandLevels levels of the profile in millibels: a preset gives its curve at the 10 bands of [EqPresets],
 *   a custom profile its saved bands (5 or 10).
 */
data class AudioEffectSettings(
    val softwareEq: Boolean,
    val eqProfile: String,
    val eqBandLevels: IntArray,
    val bassBoostStep: Int,
    val virtualizerStep: Int,
    val crossfeedStep: Int,
    val soundCheck: Boolean,
    val monoAudio: Boolean
)

/**
 * Which audio effects must run. An effect with a neutral setting does not run: each running effect of the
 * platform effect bundle uses CPU time for each buffer, also at zero strength or with a flat curve.
 */
data class AudioEffectPlan(
    val hardwareEq: Boolean,
    val softwareEq: Boolean,
    val bassBoost: Boolean,
    val virtualizer: Boolean,
    val crossfeed: Boolean,
    val loudnessEnhancer: Boolean,
    val mono: Boolean
) {
    companion object {
        const val HARDWARE_EQ_BANDS = 5
        const val SOFTWARE_EQ_BANDS = 10

        /** Preset 0 is "Off" in the preset list. */
        const val PRESET_OFF = 0

        fun from(s: AudioEffectSettings): AudioEffectPlan {
            val eqAudible = isEqAudible(s)
            return AudioEffectPlan(
                hardwareEq = eqAudible && !s.softwareEq,
                softwareEq = eqAudible && s.softwareEq,
                bassBoost = s.bassBoostStep > 0,
                // The platform Virtualizer runs after the mono mix and makes the two channels different again
                virtualizer = s.virtualizerStep > 0 && !s.monoAudio,
                crossfeed = s.crossfeedStep > 0,
                loudnessEnhancer = s.soundCheck,
                mono = s.monoAudio
            )
        }

        /** A curve that is not flat changes the sound (preset Off is flat). The same rule for both engines. */
        private fun isEqAudible(s: AudioEffectSettings): Boolean = s.eqBandLevels.any { it != 0 }

        /** The preset number of a "preset_N" profile, or null for a custom profile. 0 if N is not a number. */
        fun presetIndex(profile: String): Int? =
            if (profile.startsWith("preset_")) profile.removePrefix("preset_").toIntOrNull()?.takeIf { it >= 0 } ?: PRESET_OFF
            else null

        /** The name of the stored band levels of a custom profile, or null for a preset ([EqPresets] gives its curve). */
        fun levelsName(profile: String): String? = if (presetIndex(profile) == null) profile.removePrefix("custom_") else null

        /**
         * The levels for the 5-band EQ of the effect bundle, at its band centres [centerHz], in [minLevel]..[maxLevel].
         * A preset: its curve ([EqPresets.levelAt]), so it sounds as in the 10-band EQ. A custom profile: its saved bands.
         */
        fun hardwareLevels(s: AudioEffectSettings, centerHz: IntArray, minLevel: Int, maxLevel: Int): IntArray =
            IntArray(centerHz.size) { i ->
                val level = if (presetIndex(s.eqProfile) != null) EqPresets.levelAt(s.eqBandLevels, centerHz[i])
                else s.eqBandLevels.getOrElse(i) { 0 }
                level.coerceIn(minLevel, maxLevel)
            }

        fun bandCount(softwareEq: Boolean): Int = if (softwareEq) SOFTWARE_EQ_BANDS else HARDWARE_EQ_BANDS

        /**
         * The bands to write to the file of a custom profile: those of the EQ that plays, and also the saved bands above
         * them ([hasBand]): a 10-band profile saved while the 5-band EQ plays keeps its upper bands.
         */
        fun savedBandCount(softwareEq: Boolean, hasBand: (Int) -> Boolean): Int {
            val highest = (SOFTWARE_EQ_BANDS - 1 downTo 0).firstOrNull(hasBand) ?: -1
            return maxOf(bandCount(softwareEq), highest + 1)
        }

        /** Highest band level in millibels (+15 dB). The lowest level is -[MAX_BAND_LEVEL]. */
        const val MAX_BAND_LEVEL = 1500

        /** The pref key of one band level of the stored levels [name] (see [levelsName]). */
        fun bandLevelKey(name: String, band: Int): String = "eq_custom_" + name + "_band_" + band

        /** [level] moved by [delta] millibels, in the band range. */
        fun stepBandLevel(level: Int, delta: Int): Int = (level + delta).coerceIn(-MAX_BAND_LEVEL, MAX_BAND_LEVEL)

        /** Strength (0–1000) of the Bass Boost and Virtualizer steps Off, Weak, Normal, Strong. */
        fun strengthForStep(step: Int): Short = when {
            step <= 0 -> 0
            step >= 3 -> 1000
            else -> (step * 333).toShort()
        }
    }
}
