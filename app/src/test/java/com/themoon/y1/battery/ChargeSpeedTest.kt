package com.themoon.y1.battery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ChargeSpeedTest {
    @Test
    fun eachValueHasALimitAndAStrangeValueMeansNone() {
        // Auto (3) has no fixed limit: ChargeAuto gives it
        assertEquals(listOf(-1, 500, 300, -1), ChargeSpeed.LABELS.indices.map(ChargeSpeed::limit))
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
        val lines = ChargeMonitorView.format(ChargeMonitorView.Values("Charging", 4948, 4350, 4030, 425, 431, 73, 300), same).lines()
        assertTrue(lines[4].endsWith("320 mV"))
        assertTrue(lines[5].endsWith("42.5 C"))
        assertTrue(lines[6].endsWith("43.1 C"))
        assertTrue(lines[8].endsWith("300 mA"))
    }

    @Test
    fun anUnreadableValueIsAQuestionMark() {
        val lines = ChargeMonitorView.format(ChargeMonitorView.Values(null, null, null, null, null, null, null, -1), same).lines()
        assertTrue(lines[4].endsWith("?"))
        assertTrue(lines[8].endsWith("none"))
    }
}

class ChargeAutoTest {
    @Test
    fun theStepGoesDownWithTheTemperatureAndBackOnlyWithTheHysteresis() {
        assertEquals(0, ChargeAuto.stepFor(0, 250, 300))
        assertEquals(1, ChargeAuto.stepFor(0, 300, 300))
        assertEquals(3, ChargeAuto.stepFor(0, 450, 300))
        // 29 C: still step 1 (it came from 30 C); 27.9 C: back to 0
        assertEquals(1, ChargeAuto.stepFor(1, 290, 300))
        assertEquals(0, ChargeAuto.stepFor(1, 279, 300))
        assertEquals(3, ChargeAuto.stepFor(3, 385, 300))
        assertEquals(2, ChargeAuto.stepFor(3, 375, 300))
        assertEquals(2, ChargeAuto.stepFor(0, null, 300))
    }

    @Test
    fun theLimitsAreNoneThenFallingAndAutoIsTheLastValue() {
        assertEquals(listOf(-1, 650, 400, 200), ChargeAuto.LIMITS.toList())
        assertEquals(ChargeSpeed.AUTO, ChargeSpeed.LABELS.size - 1)
    }
}

class ChargeSpeedY2OnlyTest {
    @Test
    fun itIsNotAvailableOffAY2() {
        // Unit tests run on the JVM: Build.MODEL is not "Y2"
        assertTrue(!ChargeSpeed.available())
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
    fun theStepsMoveWithTheTarget() {
        // 40 C: 650 mA from 40 C, 400 from 45, 200 from 50
        assertEquals(0, ChargeAuto.stepFor(0, 399, 400))
        assertEquals(1, ChargeAuto.stepFor(0, 400, 400))
        assertEquals(2, ChargeAuto.stepFor(0, 450, 400))
        assertEquals(3, ChargeAuto.stepFor(0, 500, 400))
        // 55 C, the highest target: the first limit is at 55 C
        assertEquals(0, ChargeAuto.stepFor(0, 549, 550))
        assertEquals(1, ChargeAuto.stepFor(0, 550, 550))
        assertEquals(40, ChargeTarget.DEFAULT)
    }
}
