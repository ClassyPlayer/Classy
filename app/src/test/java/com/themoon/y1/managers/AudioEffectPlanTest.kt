package com.themoon.y1.managers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioEffectPlanTest {

    private fun settings(
        softwareEq: Boolean = false,
        eqProfile: String = "preset_0",
        eqBandLevels: IntArray = IntArray(0),
        bassBoostStep: Int = 0,
        virtualizerStep: Int = 0,
        crossfeedStep: Int = 0,
        soundCheck: Boolean = false,
        monoAudio: Boolean = false
    ) = AudioEffectSettings(softwareEq, eqProfile, eqBandLevels, bassBoostStep, virtualizerStep, crossfeedStep, soundCheck, monoAudio)

    private val none = AudioEffectPlan(
        hardwareEq = false, softwareEq = false, bassBoost = false,
        virtualizer = false, crossfeed = false, loudnessEnhancer = false, mono = false
    )

    @Test
    fun defaultSettings_needNoEffect() {
        assertEquals(none, AudioEffectPlan.from(settings()))
    }

    @Test
    fun hardwarePresetOff_needsNoEqualizer() {
        assertFalse(AudioEffectPlan.from(settings(eqProfile = "preset_0")).hardwareEq)
        assertFalse(AudioEffectPlan.from(settings(eqProfile = "preset_x")).hardwareEq)
    }

    @Test
    fun hardwarePreset_needsEqualizer() {
        val plan = AudioEffectPlan.from(settings(eqProfile = "preset_3", eqBandLevels = EqPresets.levels(3)))
        assertTrue(plan.hardwareEq)
        assertFalse(plan.softwareEq)
    }

    @Test
    fun hardwareCustomProfile_needsEqualizerOnlyWhenNotFlat() {
        assertFalse(AudioEffectPlan.from(settings(eqProfile = "custom_A", eqBandLevels = IntArray(5))).hardwareEq)
        val plan = AudioEffectPlan.from(settings(eqProfile = "custom_A", eqBandLevels = intArrayOf(0, 0, -300, 0, 0)))
        assertTrue(plan.hardwareEq)
        assertFalse(plan.softwareEq)
    }

    @Test
    fun softwareEq_neverNeedsHardwareEqualizer() {
        val flat = AudioEffectPlan.from(settings(softwareEq = true, eqProfile = "preset_5", eqBandLevels = IntArray(10)))
        assertEquals(none, flat)
        val shaped = AudioEffectPlan.from(settings(softwareEq = true, eqProfile = "custom_A", eqBandLevels = intArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 200)))
        assertTrue(shaped.softwareEq)
        assertFalse(shaped.hardwareEq)
    }

    @Test
    fun softwareEqPreset_playsItsCurve() {
        // Before, a preset played the levels of a "Flat" profile in the 10-band EQ: nothing
        assertTrue(AudioEffectPlan.from(settings(softwareEq = true, eqProfile = "preset_2", eqBandLevels = EqPresets.levels(2))).softwareEq)
        assertFalse(AudioEffectPlan.from(settings(softwareEq = true, eqProfile = "preset_0", eqBandLevels = EqPresets.levels(0))).softwareEq)
    }

    @Test
    fun hardwareLevels_ofAPresetFollowItsCurveAtTheBundleBands() {
        val bassBooster = settings(eqProfile = "preset_2", eqBandLevels = EqPresets.levels(2))
        val centers = intArrayOf(60, 230, 910, 3600, 14000)
        val levels = AudioEffectPlan.hardwareLevels(bassBooster, centers, -1500, 1500)
        for (i in centers.indices) assertEquals(EqPresets.levelAt(EqPresets.levels(2), centers[i]), levels[i])
        assertTrue(levels[0] > levels[2])
        assertEquals(0, levels[4])
    }

    @Test
    fun hardwareLevels_ofACustomProfileAreItsBands_inTheRange() {
        val custom = settings(eqProfile = "custom_A", eqBandLevels = intArrayOf(100, -2000, 0, 2000, 300))
        val levels = AudioEffectPlan.hardwareLevels(custom, intArrayOf(60, 230, 910, 3600, 14000), -1500, 1500)
        assertEquals(listOf(100, -1500, 0, 1500, 300), levels.toList())
    }

    @Test
    fun steps_needEffectOnlyAboveZero() {
        for (step in 1..3) {
            assertEquals(none.copy(bassBoost = true), AudioEffectPlan.from(settings(bassBoostStep = step)))
            assertEquals(none.copy(virtualizer = true), AudioEffectPlan.from(settings(virtualizerStep = step)))
            assertEquals(none.copy(crossfeed = true), AudioEffectPlan.from(settings(crossfeedStep = step)))
        }
    }

    @Test
    fun soundCheck_needsOnlyLoudnessEnhancer() {
        assertEquals(none.copy(loudnessEnhancer = true), AudioEffectPlan.from(settings(soundCheck = true)))
    }

    @Test
    fun presetIndexAndLevelsName() {
        assertEquals(4, AudioEffectPlan.presetIndex("preset_4"))
        assertEquals(0, AudioEffectPlan.presetIndex("preset_"))
        assertNull(AudioEffectPlan.presetIndex("custom_User EQ 1"))
        assertEquals("User EQ 1", AudioEffectPlan.levelsName("custom_User EQ 1"))
        assertNull(AudioEffectPlan.levelsName("preset_4"))
        assertEquals(5, AudioEffectPlan.bandCount(false))
        assertEquals(10, AudioEffectPlan.bandCount(true))
    }

    @Test
    fun savedBandCount_keepsTheUpperBandsOfA10BandProfile() {
        // A 10-band profile saved while the 5-band EQ plays: all 10 bands
        assertEquals(10, AudioEffectPlan.savedBandCount(false) { it < 10 })
        // A 5-band profile: 5 bands, or 10 with the 10-band EQ
        assertEquals(5, AudioEffectPlan.savedBandCount(false) { it < 5 })
        assertEquals(10, AudioEffectPlan.savedBandCount(true) { it < 5 })
        // A new profile with no saved bands
        assertEquals(5, AudioEffectPlan.savedBandCount(false) { false })
        assertEquals(7, AudioEffectPlan.savedBandCount(false) { it == 6 })
    }

    @Test
    fun bandLevelKey_isTheSavedProfileKey() {
        // Saved profiles use this pref key: do not change it
        assertEquals("eq_custom_User EQ 1_band_0", AudioEffectPlan.bandLevelKey("User EQ 1", 0))
        assertEquals("eq_custom_Flat_band_9", AudioEffectPlan.bandLevelKey("Flat", 9))
    }

    @Test
    fun stepBandLevel_staysInRange() {
        assertEquals(100, AudioEffectPlan.stepBandLevel(0, 100))
        assertEquals(-100, AudioEffectPlan.stepBandLevel(0, -100))
        assertEquals(1500, AudioEffectPlan.stepBandLevel(1500, 100))
        assertEquals(-1500, AudioEffectPlan.stepBandLevel(-1450, -100))
    }

    @Test
    fun strengthForStep_matchesOldMapping() {
        assertEquals(0.toShort(), AudioEffectPlan.strengthForStep(0))
        assertEquals(333.toShort(), AudioEffectPlan.strengthForStep(1))
        assertEquals(666.toShort(), AudioEffectPlan.strengthForStep(2))
        assertEquals(1000.toShort(), AudioEffectPlan.strengthForStep(3))
    }

    @Test
    fun monoAudio_needsMonoMix() {
        assertEquals(none.copy(mono = true), AudioEffectPlan.from(settings(monoAudio = true)))
    }

    @Test
    fun monoAudio_stopsVirtualizer_keepsOtherEffects() {
        val plan = AudioEffectPlan.from(settings(
            eqProfile = "preset_3", eqBandLevels = EqPresets.levels(3), bassBoostStep = 2, virtualizerStep = 3, crossfeedStep = 1, soundCheck = true, monoAudio = true
        ))
        assertFalse(plan.virtualizer)
        assertTrue(plan.mono)
        assertTrue(plan.hardwareEq)
        assertTrue(plan.bassBoost)
        assertTrue(plan.crossfeed)
        assertTrue(plan.loudnessEnhancer)
        assertTrue(AudioEffectPlan.from(settings(virtualizerStep = 3)).virtualizer)
    }
}
