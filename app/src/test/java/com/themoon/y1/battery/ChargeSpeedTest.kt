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
