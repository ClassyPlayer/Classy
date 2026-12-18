package com.themoon.y1.managers

import org.junit.Assert.assertEquals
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
        // Y2: two known kernels, each with its marker. The loader module compares it and gives "classy 0" or "classy 1"
        // as words 17 and 18 of /proc/tpd_y2_regs; the flasher puts the same markers into the firmware (MOV A,#marker)
        assertTrue(File("src/y2/assets/wheel/boot.sh").readText().contains("""[ "${'$'}{17}" = classy ] && [ "${'$'}{18}" = 0 ]"""))
        val loader = File("../tools/y2_wheel/y2_wheelangle.c").readText()
        val flasher = File("../tools/y2_wheel/y2_wheelfw.c").readText()
        assertTrue(loader.contains("""sprintf(text + len, "classy %d\n", has_classy())"""))
        for ((reg, marker) in listOf(9 to "a6", 11 to "a7")) {
            assertTrue(loader.contains(", $reg, 0x$marker },"))
            assertTrue(flasher.contains("0x74, 0x$marker,"))
        }
    }

    @Test
    fun bootScriptsGuardReloadAndSleep() {
        data class FlavorSpec(
            val path: String,
            val awakeReg0: String,
            val loaderMod: String,
            val loaderKo: String,
            val flasherKo: String,
            val selfHealCondition: String
        )
        val specs = listOf(
            FlavorSpec(
                path = "src/y2/assets/wheel/boot.sh",
                awakeReg0 = "aa",
                loaderMod = "y2_wheelangle",
                loaderKo = "/system/lib/modules/y2_wheelangle.ko",
                flasherKo = "/system/lib/modules/y2_wheelfw.ko",
                selfHealCondition = """{ [ "${'$'}{17}" = classy ] && [ "${'$'}{18}" = 1 ] && [ ! -e /proc/tpd_wheelAngle ]; }"""
            ),
            FlavorSpec(
                path = "src/y1/assets/wheel/boot.sh",
                awakeReg0 = "55",
                loaderMod = "y1_testadc",
                loaderKo = "/system/lib/modules/y1_testadc.ko",
                flasherKo = "/system/lib/modules/y1_wheelfw.ko",
                selfHealCondition = """{ [ "${'$'}{10}" = a5 ] && [ ! -e /proc/tpd_testAdcCh ]; }"""
            )
        )
        for (spec in specs) {
            val script = File(spec.path).readText()
            assertFalse("${spec.path} must use LF", script.contains('\r'))
            assertFalse("${spec.path} must not use printf", script.contains("printf"))
            val modeIdx = script.indexOf("""mode="${'$'}1"""")
            val setIdx = script.indexOf("set -- ")
            assertTrue("${spec.path} saves mode before set --", modeIdx >= 0 && modeIdx < setIdx)
            assertTrue("${spec.path} checks reload mode", script.contains("""[ "${'$'}mode" = reload ]"""))
            assertTrue("${spec.path} gates self-heal on marker and missing node", script.contains(spec.selfHealCondition))
            val awakeGuard = """[ "${'$'}1" = ${spec.awakeReg0} ] || exit 2"""
            val guardCount = script.split(awakeGuard).size - 1
            assertEquals("${spec.path} checks awake before and after reload", 2, guardCount)
            assertTrue("${spec.path} fails closed on rmmod", script.contains("rmmod ${spec.loaderMod} || exit 3"))
            assertTrue("${spec.path} fails closed on insmod", script.contains("insmod ${spec.loaderKo} || exit 3"))
            val flashLine = script.lineSequence().firstOrNull { it.contains(spec.flasherKo) }
            assertTrue("${spec.path} has flasher line", flashLine != null)
            assertFalse("${spec.path} must never guard wheelfw insmod with ||", flashLine!!.contains("||"))
        }
    }

    @Test
    fun installAndReloadScriptsPropagateBootExitCode() {
        val install = WheelModules.installScript(
            staged = listOf("/cache/wheel_y2_wheelangle.ko" to "/system/lib/modules/y2_wheelangle.ko"),
            addHook = true,
            hookPath = "/cache/wheel_hook.sh"
        )
        assertFalse("install script must not unconditionally rmmod modules", install.contains("rmmod"))
        assertFalse("install script must not force exit 0", install.contains("exit 0"))
        assertTrue(install.contains("trap - EXIT\n"))
        assertTrue(install.endsWith("sh ${WheelModules.BOOT_SCRIPT} reload; exit \$?\n"))

        val reload = WheelModules.reloadScript()
        assertEquals("sh ${WheelModules.BOOT_SCRIPT} reload; exit \$?\n", reload)
        assertFalse(reload.contains("mount"))
        assertFalse(reload.contains("rmmod"))
    }

    @Test
    fun reloadStateMachineTracksPendingAndBoundedRetries() {
        val state = WheelModules.ReloadState()
        assertEquals(WheelModules.PendingWork.NONE, state.pending)
        assertFalse(state.hasPending)

        // Deferred while screen off: no writes yet, pending INSTALL
        state.onDeferredAsleep()
        assertEquals(WheelModules.PendingWork.INSTALL, state.pending)
        assertTrue(state.hasPending)

        // Files written, boot.sh exits 2 while screen is on: switch to RELOAD and schedule retry
        assertEquals(
            WheelModules.RetryDecision.SCHEDULE_RETRY,
            state.onBootResult(WheelModules.EXIT_ASLEEP, interactive = true, retriesRemaining = 2)
        )
        assertEquals(WheelModules.PendingWork.RELOAD, state.pending)

        // Retry 1 still exits 2 while awake: one retry left
        assertEquals(
            WheelModules.RetryDecision.SCHEDULE_RETRY,
            state.onBootResult(WheelModules.EXIT_ASLEEP, interactive = true, retriesRemaining = 1)
        )
        assertEquals(WheelModules.PendingWork.RELOAD, state.pending)

        // Retry 2 still exits 2 while awake: retries exhausted, wait for next ACTION_SCREEN_ON
        assertEquals(
            WheelModules.RetryDecision.WAIT_FOR_SCREEN_ON,
            state.onBootResult(WheelModules.EXIT_ASLEEP, interactive = true, retriesRemaining = 0)
        )
        assertEquals(WheelModules.PendingWork.RELOAD, state.pending)

        // Exit 2 when screen turned off: wait for ACTION_SCREEN_ON even with retries left
        assertEquals(
            WheelModules.RetryDecision.WAIT_FOR_SCREEN_ON,
            state.onBootResult(WheelModules.EXIT_ASLEEP, interactive = false, retriesRemaining = 2)
        )
        assertEquals(WheelModules.PendingWork.RELOAD, state.pending)

        // Reload succeeds on wake
        assertEquals(
            WheelModules.RetryDecision.SUCCEEDED,
            state.onBootResult(WheelModules.EXIT_OK, interactive = true, retriesRemaining = 2)
        )
        assertEquals(WheelModules.PendingWork.NONE, state.pending)
        assertFalse(state.hasPending)

        // Non-asleep failures (exit 3 / exit 1) must NOT stay pending
        state.onDeferredAsleep()
        assertEquals(
            WheelModules.RetryDecision.STOP,
            state.onBootResult(WheelModules.EXIT_MODULE_ERROR, interactive = true, retriesRemaining = 2)
        )
        assertEquals(WheelModules.PendingWork.NONE, state.pending)
        assertFalse(state.hasPending)

        state.onDeferredAsleep()
        assertEquals(
            WheelModules.RetryDecision.STOP,
            state.onBootResult(1, interactive = true, retriesRemaining = 2)
        )
        assertEquals(WheelModules.PendingWork.NONE, state.pending)
    }
}
