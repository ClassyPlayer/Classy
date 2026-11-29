package com.themoon.y1.managers

import android.content.Context
import android.os.Build
import android.util.Log
import com.themoon.y1.DeviceModel
import com.themoon.y1.migrations.BootScreenMigrator
import java.io.DataOutputStream
import java.io.File

/**
 * The wheel kernel modules (tools/y1_wheel: the Y1 pad mask; tools/y2_wheel: the Y2 wheel angle) in /system, from the
 * APK: a full flash of a Classy ROM installs them, an app update installs only the APK. [ensure] runs at each app start
 * (after the migrations), so a player that got Classy by an app update gets them, and a new version of a module or of
 * the boot script arrives with the app update that has it.
 *
 * The files: this player's modules (the flavor's assets, `wheel/` *.ko) in /system/lib/modules, and its boot script
 * (`wheel/boot.sh`) as [BOOT_SCRIPT]; /system/etc/install-recovery.sh (init runs it as root at each boot) runs that script
 * from one fixed line ([HOOK]). The ROM build installs the same files. When a file differs from the APK's, or the line is
 * missing, [ensure] (with root) writes the changed files (each by a rename), adds the line (the script is written whole
 * and renamed), puts /system back to read-only, unloads the old loader module when it can (not while a file of it is
 * open: then the new one loads at the next boot), and runs the boot script once. The script puts the Classy wheel
 * firmware into the wheel controller when the controller does not report this version's marker (the flasher module
 * checks the kernel and the stock firmware first, and writes nothing on another one), and loads the module, so Wheel
 * Mode gets the pads (Y1) or the angle (Y2) without a reboot. When all is there already, it only compares the files (no
 * root). Without root it does nothing: Wheel Mode keeps what the player has.
 */
object WheelModules {
    /**
     * True when it installed something (the wheel's files in /proc can have changed); false when all was there, or it
     * could not (no root, or the install failed). Not on the main thread.
     */
    fun ensure(appCtx: Context): Boolean {
        if (!DeviceModel.isY1(Build.MODEL) && !DeviceModel.isY2(Build.MODEL)) return false
        val modules = appCtx.assets.list(ASSET_DIR)?.filter { it.endsWith(".ko") }.orEmpty().sorted()
        if (modules.isEmpty()) return false
        // Asset name to the file in /system
        val files = modules.associate { "$ASSET_DIR/$it" to "$MODULE_DIR/$it" } + (BOOT_ASSET to BOOT_SCRIPT)
        val changed = files.filter { (asset, target) ->
            File(target).let { !it.isFile || !it.readBytes().contentEquals(asset(appCtx, asset)) }
        }
        val recovery = File(RECOVERY_SCRIPT)
        val addHook = recovery.isFile && !hasHook(recovery.readText())
        if (changed.isEmpty() && !addHook) return false
        if (!BootScreenMigrator.isRootAvailable()) {
            Log.i(TAG, "Root not available: the wheel modules stay as they are")
            return false
        }
        return install(appCtx, changed, addHook)
    }

    private fun install(context: Context, changed: Map<String, String>, addHook: Boolean): Boolean {
        val staged = changed.map { (asset, target) ->
            File(context.cacheDir, "wheel_" + asset.substringAfterLast('/')).also { it.writeBytes(asset(context, asset)) } to target
        }
        val hook = File(context.cacheDir, "wheel_hook.sh").also { it.writeText(HOOK_LINES) }
        try {
            val process = Runtime.getRuntime().exec("su")
            DataOutputStream(process.outputStream).use { os ->
                os.writeBytes("set -e\n")
                os.writeBytes("mount -o remount,rw /system 2>/dev/null || mount -o remount,rw /system\n")
                // Read-only again also when a write fails (set -e then exits here)
                os.writeBytes("trap 'mount -o remount,ro /system 2>/dev/null' EXIT\n")
                os.writeBytes("mkdir -p $MODULE_DIR\n")
                for ((file, target) in staged) RootFileInstall.lines(file.absolutePath, target).forEach { os.writeBytes("$it\n") }
                if (addHook) {
                    // A whole new script next to the old one, then a rename: a failed write leaves the old script as it was
                    val next = "$RECOVERY_SCRIPT.classy_tmp"
                    os.writeBytes("cat $RECOVERY_SCRIPT ${hook.absolutePath} > $next\n")
                    os.writeBytes("chmod 755 $next\n")
                    os.writeBytes("chown root:root $next\n")
                    os.writeBytes("mv $next $RECOVERY_SCRIPT\n")
                }
                os.writeBytes("sync\n")
                os.writeBytes("set +e\n")
                os.writeBytes("mount -o remount,ro /system 2>/dev/null\n")
                // A new version of a loaded module: unload the old one first (it stays when one of its files is open)
                for ((file, target) in staged) {
                    if (target.endsWith(".ko")) os.writeBytes("rmmod ${File(target).name.removeSuffix(".ko")} 2>/dev/null\n")
                }
                // Now, as at the next boot: the firmware (when its marker is not this version's) and the module
                os.writeBytes("sh $BOOT_SCRIPT\n")
                os.writeBytes("exit 0\n")
            }
            val exitCode = process.waitFor()
            Log.i(TAG, "Wheel files ${changed.values.joinToString()} installed, hook ${if (addHook) "added" else "there"}: su exit $exitCode")
            return exitCode == 0
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to install the wheel modules", e)
            return false
        } finally {
            staged.forEach { it.first.delete() }
            hook.delete()
        }
    }

    private fun asset(context: Context, name: String): ByteArray = context.assets.open(name).use { it.readBytes() }

    private const val TAG = "Classy"
    private const val ASSET_DIR = "wheel"
    private const val BOOT_ASSET = "$ASSET_DIR/boot.sh"
    private const val MODULE_DIR = "/system/lib/modules"
    private const val RECOVERY_SCRIPT = "/system/etc/install-recovery.sh"

    /** The boot script of the wheel modules (the asset `wheel/boot.sh`; scripts/build-rom.sh installs it too). */
    const val BOOT_SCRIPT = "/system/etc/classy_wheel.sh"

    /** The line of install-recovery.sh that runs [BOOT_SCRIPT] (the same in the ROM). */
    const val HOOK = "[ -f $BOOT_SCRIPT ] && sh $BOOT_SCRIPT"
    private const val HOOK_LINES = "\n# The wheel modules of Classy (tools/y1_wheel, tools/y2_wheel)\n$HOOK\n"

    /** True when [script] (install-recovery.sh) runs [BOOT_SCRIPT] already. */
    fun hasHook(script: String): Boolean = script.lineSequence().any { it.trim() == HOOK }
}
