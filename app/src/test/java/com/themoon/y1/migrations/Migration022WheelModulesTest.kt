package com.themoon.y1.migrations

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Migration022WheelModulesTest {
    // The boot blocks of the two flavors (unit tests run in app/)
    private val y1 = File("src/y1/assets/wheel/boot.sh").readText()
    private val y2 = File("src/y2/assets/wheel/boot.sh").readText()

    @Test
    fun aRomOrAnEarlierRunHasTheBlock() {
        val rom = "#!/system/bin/sh\nsetprop persist.bluetooth.on 0\n$y1"
        assertTrue(Migration022WheelModules.hasBlock(rom, y1))
        // The Y1 ROMs of 20261129-beta have the Y1 block but not the Y2 one
        assertFalse(Migration022WheelModules.hasBlock(rom, y2))
    }

    @Test
    fun anOldRomHasNoBlock() {
        val old = "#!/system/bin/sh\nsetprop persist.bluetooth.on 0\n"
        assertFalse(Migration022WheelModules.hasBlock(old, y1))
        assertFalse(Migration022WheelModules.hasBlock(old, y2))
    }

    @Test
    fun eachBlockLoadsItsOwnModuleFirst() {
        // The marker is the first insmod of the block: the module that gives the app its file in /proc
        assertTrue(y1.contains("insmod /system/lib/modules/y1_testadc.ko"))
        assertTrue(y2.contains("insmod /system/lib/modules/y2_wheelangle.ko"))
        assertEquals(22, Migration022WheelModules.VERSION)
    }
}
