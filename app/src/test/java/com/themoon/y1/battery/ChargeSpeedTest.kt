package com.themoon.y1.battery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ChargeSpeedTest {
    @Test
    fun eachValueHasALimitAndAStrangeValueMeansNone() {
        // Auto (3) has no fixed limit: ChargeAuto gives it
        assertEquals(listOf(-1, 500, 300, -1, -1), ChargeSpeed.LABELS.indices.map(ChargeSpeed::limit))
        assertEquals(-1, ChargeSpeed.limit(7))
    }

    @Test
    fun theBootScriptLoadsTheModuleAndTheRomChecksIt() {
        // Unit tests run in app/
        assertTrue(File("src/y2/assets/wheel/boot.sh").readText().contains("y2_chargelimit.ko"))
        assertTrue(File("../scripts/build-rom.sh").readText().contains("y2_chargelimit.ko:\$Y2_CHARGELIMIT_SHA256"))
        assertTrue(File("../tools/y2_wheel/Makefile").readText().contains("y2_chargelimit.o"))
    }
}

class ChargeMonitorFormatTest {
    private val same = { key: String -> key }

    @Test
    fun theLinesShowTheNumbersAndTheSenseDifference() {
        val lines = ChargeMonitorView.format(ChargeMonitorView.Values("Charging", 4948, 4350, 4030, 425, 431, 73, 300, 68), same).lines()
        assertTrue(lines[4].endsWith("320 mV"))
        assertTrue(lines[5].endsWith("42.5 C"))
        assertTrue(lines[6].endsWith("43.1 C"))
        assertTrue(lines[8].endsWith("68 %"))
        assertTrue(lines[9].endsWith("300 mA"))
    }

    @Test
    fun anUnreadableValueIsAQuestionMark() {
        val lines = ChargeMonitorView.format(ChargeMonitorView.Values(null, null, null, null, null, null, null, -1), same).lines()
        assertTrue(lines[4].endsWith("?"))
        assertTrue(lines[9].endsWith("none"))
    }
}

class ChargeOffTest {
    @Test
    fun anUnreadableChargerIsNotOutWhileALimitUnderTheFloorHolds() {
        assertTrue(ChargeSpeed.chargerIn("1", null, false))
        assertTrue(ChargeSpeed.chargerIn("0", "1", false))
        assertFalse(ChargeSpeed.chargerIn("0", "0", true))
        assertFalse(ChargeSpeed.chargerIn(null, null, false))
        assertTrue(ChargeSpeed.chargerIn(null, null, true))
    }

    @Test
    fun itHoldsAboveTheFloorAndChargesBelowIt() {
        assertTrue(ChargeSpeed.holds(80, 4000, false))
        assertFalse(ChargeSpeed.holds(22, 4000, false)) // not held yet: needs FLOOR + 5
        assertTrue(ChargeSpeed.holds(22, 4000, true)) // held: stays down to FLOOR
        assertFalse(ChargeSpeed.holds(19, 4000, true))
    }

    @Test
    fun theLowerOfTheGaugeAndTheVoltageCounts() {
        // The gauge says 89 % but the voltage is that of ~5 %
        assertFalse(ChargeSpeed.holds(89, 3470, true))
    }

    @Test
    fun nothingReadableMeansCharge() {
        assertFalse(ChargeSpeed.holds(null, null, true))
        assertTrue(ChargeSpeed.holds(70, null, false))
    }
}

class ChargeAutoTest {
    @Test
    fun itRaisesUnderTheTargetAndLowersOverIt() {
        assertTrue(ChargeAuto.control(600f, 350, 350, 400) > 600f)
        assertTrue(ChargeAuto.control(600f, 450, 450, 400) < 600f)
        // The limit stays in its range, and the biggest change of one update is bounded
        assertEquals(1100f, ChargeAuto.control(1100f, 300, 300, 400), 0f)
        // Over the target the limit goes under 200 mA, down to a pause
        assertEquals(1f, ChargeAuto.control(5f, 600, 600, 400), 0f)
    }

    @Test
    fun aRisingTemperatureLowersTheLimitBeforeTheTarget() {
        // 1 C under the target and 1 C warmer than at the last update: down, not up
        assertTrue(ChargeAuto.control(800f, 390, 380, 400) < 800f)
        // The same temperature, steady: up
        assertTrue(ChargeAuto.control(800f, 390, 390, 400) > 800f)
    }

    @Test
    fun theLimitStaysNearTheCurrentThatTheChargerGives() {
        // A USB port gives 500 mA: from a limit of 1100 the next one starts from 650, so a warm PMIC acts at once
        assertEquals(650f, ChargeAuto.capped(1100f, 500), 0f)
        assertEquals(400f, ChargeAuto.capped(400f, 500), 0f)
        assertEquals(1100f, ChargeAuto.capped(1100f, null), 0f)
        // Never under the minimum (a measure of 0 at the end of the charge)
        assertEquals(200f, ChargeAuto.capped(1100f, 0), 0f)
        ChargeAuto.reset()
        // 1 C over the target with 500 mA from the charger: 650 - 8 (KI for 10 s), not 1100 - 8
        assertEquals(641, ChargeAuto.update(410, 400, 500))
        ChargeAuto.reset()
    }

    @Test
    fun aLowBatteryDoesNotPause() {
        // Enough charge: the pause (and what is under 200 mA) stays
        assertEquals(1, ChargeSpeed.autoLimit(1, 70, 3900, true))
        // Under the floor: 200 mA at least; unreadable: charge
        assertEquals(200, ChargeSpeed.autoLimit(1, 15, 3900, true))
        assertEquals(200, ChargeSpeed.autoLimit(50, 80, 3470, true))
        assertEquals(200, ChargeSpeed.autoLimit(1, null, null, false))
        // A limit in the normal range is not touched
        assertEquals(600, ChargeSpeed.autoLimit(600, 10, 3400, false))
    }

    @Test
    fun theMeasuredCurrentIsNotUsedRightAfterAPlug() {
        ChargeAuto.reset()
        ChargeAuto.plugged()
        // The charger has not come up (0 mA): the limit stays, for 2 updates
        assertEquals(-1, ChargeAuto.update(350, 400, 0))
        assertEquals(-1, ChargeAuto.update(350, 400, 0))
        // Then the measure counts: 0 mA holds the limit near 200 (200, and the biggest rise of one update)
        assertEquals(233, ChargeAuto.update(350, 400, 0))
        ChargeAuto.reset()
    }

    @Test
    fun theKernelLimitIsReadOnce() {
        ChargeAuto.reset()
        assertTrue(ChargeAuto.isSeeded())
    }

    @Test
    fun theCurrentIsFivefoldTheSenseDifference() {
        // From the calibration: 218 mV at 1100 mA
        assertEquals(1090, ChargeAuto.milliamps(4118, 3900))
        assertEquals(0, ChargeAuto.milliamps(3900, 3905))
        assertEquals(null, ChargeAuto.milliamps(-1, 3900))
    }

    @Test
    fun anUnknownTemperatureGivesAMiddleLimit() {
        assertEquals(400f, ChargeAuto.control(1100f, null, 400, 400), 0f)
    }

    @Test
    fun aPlugKeepsTheLimitAndTheKernelLimitIsTheStart() {
        ChargeAuto.reset() // seeded: the next seed does nothing
        ChargeAuto.update(450, 400) // over the target: the limit goes down
        val low = ChargeAuto.current()
        ChargeAuto.plugged()
        assertEquals(low, ChargeAuto.current())
        assertTrue(low in 1..1099)
        ChargeAuto.reset()
    }

    @Test
    fun theFirstUpdateAndTheLimitAfterAPlug() {
        ChargeAuto.reset()
        assertEquals(-1, ChargeAuto.current())
        // Cool: stays at no limit
        assertEquals(-1, ChargeAuto.update(350, 400))
        ChargeAuto.reset()
    }

    @Test
    fun aSlowPmicEndsNearTheTargetWithMostOfThePower() {
        // A toy PMIC: 32 C plus 0.015 C for each mA of the limit, with a 10 min lag; one update each UPDATE_MS
        ChargeAuto.reset()
        var temp = 300.0
        var ma = 1100
        var minMa = 1100
        for (tick in 1..(240 * 30_000 / ChargeAuto.UPDATE_MS).toInt()) {
            val steady = 320.0 + 0.15 * ma
            temp += (steady - temp) / (20.0 * 30_000 / ChargeAuto.UPDATE_MS)
            ma = ChargeAuto.update(temp.toInt(), 450).let { if (it < 0) 1100 else it }
            if (tick > 160 * 30_000 / ChargeAuto.UPDATE_MS) minMa = minOf(minMa, ma)
        }
        assertTrue("PMIC $temp", temp in 435.0..465.0)
        assertTrue("limit $minMa", minMa >= 500)
        ChargeAuto.reset()
    }

    @Test
    fun autoIsTheLastValue() {
        assertEquals(ChargeSpeed.OFF, ChargeSpeed.LABELS.size - 1)
        assertEquals(ChargeSpeed.AUTO, ChargeSpeed.OFF - 1)
    }
}

class ChargeAutoPickTest {
    @Test
    fun aBadReadingIsNotATemperature() {
        assertEquals(418, ChargeAuto.plausible(418))
        assertEquals(null, ChargeAuto.plausible(0))
        assertEquals(null, ChargeAuto.plausible(84))
        assertEquals(null, ChargeAuto.plausible(null))
    }
}

class ChargeTargetTest {
    @Test
    fun theTargetStaysInItsRangeAndMovesOneDegreeAStep() {
        assertEquals(36, ChargeTarget.step(35, 1))
        assertEquals(35, ChargeTarget.step(35, -1))
        assertEquals(55, ChargeTarget.step(55, 3))
        assertEquals(44, ChargeTarget.step(45, -2))
        assertEquals(35, ChargeTarget.clamp(10))
        assertEquals(55, ChargeTarget.clamp(90))
    }

    @Test
    fun theDefaultIs40() {
        assertEquals(40, ChargeTarget.DEFAULT)
    }
}
