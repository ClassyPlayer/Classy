package com.themoon.y1.managers

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WheelModulesTest {
    @Test
    fun theHookIsOneExactLine() {
        val rom = "#!/system/bin/sh\nsetprop persist.bluetooth.on 0\n\n# The wheel modules\n${WheelModules.HOOK}\n"
        assertTrue(WheelModules.hasHook(rom))
        // An old ROM (also the Y1 ROMs of 20261129-beta, with their own inline block): no hook yet
        assertFalse(WheelModules.hasHook("#!/system/bin/sh\ninsmod /system/lib/modules/y1_testadc.ko\n"))
        assertFalse(WheelModules.hasHook("# ${WheelModules.HOOK}\n"))
    }

    @Test
    fun theRomUsesTheSameHookAndScript() {
        // scripts/build-rom.sh writes the same line and installs boot.sh as the same file (unit tests run in app/)
        val rom = File("../scripts/build-rom.sh").readText()
        assertTrue(rom.contains("WHEEL_HOOK='${WheelModules.HOOK}'"))
        assertTrue(rom.contains(WheelModules.BOOT_SCRIPT))
    }

    @Test
    fun eachBootScriptChecksItsMarker() {
        assertTrue(File("src/y1/assets/wheel/boot.sh").readText().contains("!= a5"))
        assertTrue(File("src/y2/assets/wheel/boot.sh").readText().contains("!= a6"))
        assertTrue(File("../tools/y2_wheel/y2_wheelangle.c").readText().contains("#define PATCH_MARKER 0xa6"))
    }
}
