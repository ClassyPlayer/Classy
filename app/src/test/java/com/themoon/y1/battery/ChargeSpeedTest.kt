package com.themoon.y1.battery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ChargeSpeedTest {
    @Test
    fun eachValueHasALimitAndAStrangeValueMeansNone() {
        assertEquals(listOf(-1, 500, 300), ChargeSpeed.LABELS.indices.map(ChargeSpeed::limit))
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
        val lines = ChargeMonitorView.format(ChargeMonitorView.Values("Charging", 4948, 4350, 4030, 250, 73, 300), same).lines()
        assertTrue(lines[4].endsWith("320 mV"))
        assertTrue(lines[5].endsWith("25.0 C"))
        assertTrue(lines[7].endsWith("300 mA"))
    }

    @Test
    fun anUnreadableValueIsAQuestionMark() {
        val lines = ChargeMonitorView.format(ChargeMonitorView.Values(null, null, null, null, null, null, -1), same).lines()
        assertTrue(lines[4].endsWith("?"))
        assertTrue(lines[7].endsWith("none"))
    }
}
