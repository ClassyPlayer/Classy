package com.themoon.y1.migrations

import android.content.Context
import android.os.Build
import android.util.Log
import com.themoon.y1.DeviceModel
import com.themoon.y1.managers.RootFileInstall
import java.io.DataOutputStream
import java.io.File

/**
 * Migration 022: the wheel kernel modules (tools/y1_wheel: the Y1 pad mask; tools/y2_wheel: the Y2 wheel angle) on a
 * player that got Classy by an app update. A full flash of a Classy ROM installs them; an app update installs only the
 * APK.
 *
 * With root, it copies this player's modules (the flavor's assets, `wheel/` *.ko) into /system/lib/modules, adds its
 * boot block (`wheel/boot.sh`, the same file as in the ROM) to the end of /system/etc/install-recovery.sh when the block
 * is not there, and runs the block once now. The block puts the Classy wheel firmware into the wheel controller (the
 * flasher module checks the kernel and the stock firmware first, and writes nothing on another one) and loads the module,
 * so Wheel Mode gets the pads (Y1) or the angle (Y2) without a reboot. Without root it does nothing: Wheel Mode keeps
 * what the player has. On a player with the ROM's modules it changes nothing.
 */
class Migration022WheelModules : Migration {
    override val version: Int get() = VERSION
    override val id: String get() = ID
    override val description: String get() = "Install the wheel kernel modules and their boot block"

    override fun migrate(context: MigrationContext) {
        val appCtx = context.context ?: return
        if (!DeviceModel.isY1(Build.MODEL) && !DeviceModel.isY2(Build.MODEL)) return
        val modules = appCtx.assets.list(ASSET_DIR)?.filter { it.endsWith(".ko") }.orEmpty().sorted()
        if (modules.isEmpty()) return
        val block = appCtx.assets.open(BOOT_BLOCK).use { it.readBytes() }
        val changed = modules.filter { !File(MODULE_DIR, it).let { f -> f.isFile && f.readBytes().contentEquals(asset(appCtx, it)) } }
        val recovery = File(RECOVERY_SCRIPT)
        val addBlock = recovery.isFile && !hasBlock(recovery.readText(), String(block))
        if (changed.isEmpty() && !addBlock) {
            Log.i(TAG, "Wheel modules and boot block are there already")
            return
        }
        if (!BootScreenMigrator.isRootAvailable()) {
            Log.i(TAG, "Root not available; skipping $ID")
            return
        }
        check(install(appCtx, changed, block, addBlock)) { "Wheel module install failed" }
    }

    private fun install(context: Context, modules: List<String>, block: ByteArray, addBlock: Boolean): Boolean {
        val staged = modules.map { File(context.cacheDir, it).also { f -> f.writeBytes(asset(context, it)) } }
        val blockFile = File(context.cacheDir, "wheel_boot.sh").also { it.writeBytes(block) }
        try {
            val process = Runtime.getRuntime().exec("su")
            DataOutputStream(process.outputStream).use { os ->
                os.writeBytes("set -e\n")
                os.writeBytes("mount -o remount,rw /system 2>/dev/null || mount -o remount,rw /system\n")
                os.writeBytes("mkdir -p $MODULE_DIR\n")
                for (f in staged) RootFileInstall.lines(f.absolutePath, "$MODULE_DIR/${f.name}").forEach { os.writeBytes("$it\n") }
                if (addBlock) os.writeBytes("cat ${blockFile.absolutePath} >> $RECOVERY_SCRIPT\n")
                os.writeBytes("sync\n")
                // Now, as at the next boot: the firmware (one time) and the module. Its own checks decide; no exit on errors.
                os.writeBytes("set +e\n")
                os.writeBytes("sh ${blockFile.absolutePath}\n")
                os.writeBytes("exit 0\n")
            }
            val exitCode = process.waitFor()
            Log.i(TAG, "Wheel modules ${modules.joinToString()} installed, boot block ${if (addBlock) "added" else "there"}: su exit $exitCode")
            return exitCode == 0
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to install the wheel modules", e)
            return false
        } finally {
            staged.forEach { it.delete() }
            blockFile.delete()
        }
    }

    private fun asset(context: Context, name: String): ByteArray = context.assets.open("$ASSET_DIR/$name").use { it.readBytes() }

    companion object {
        const val VERSION: Int = 22
        const val ID: String = "022_wheel_modules"
        private const val TAG = "Classy"
        private const val ASSET_DIR = "wheel"
        private const val BOOT_BLOCK = "$ASSET_DIR/boot.sh"
        private const val MODULE_DIR = "/system/lib/modules"
        private const val RECOVERY_SCRIPT = "/system/etc/install-recovery.sh"

        /**
         * True when [script] already loads the module that [block] loads (its first `insmod` path): a ROM's own block, or
         * a block that this migration added before.
         */
        fun hasBlock(script: String, block: String): Boolean {
            val module = Regex("""insmod\s+(\S+\.ko)""").find(block)?.groupValues?.get(1) ?: return true
            return script.contains(module)
        }
    }
}
