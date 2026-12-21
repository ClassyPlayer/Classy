package com.themoon.y1.managers

import android.content.Context
import android.os.Build
import android.util.Log
import com.themoon.y1.DeviceModel
import com.themoon.y1.core.ApiCompat
import com.themoon.y1.migrations.BootScreenMigrator
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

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
 * and renamed), puts /system back to read-only, and runs the boot script with `reload`. The boot script checks that the
 * wheel controller is awake before reloading the loader module (reloading while asleep drops /proc/tpd_wheelAngle or
 * /proc/tpd_testAdcCh until reboot) and exits [EXIT_ASLEEP] when it is not; otherwise it reloads the module and flashes
 * the Classy wheel firmware when its marker is missing, so Wheel Mode gets the pads (Y1) or the angle (Y2) without a
 * reboot.
 *
 * When the screen is off at [ensure], nothing is written and the work waits for [onScreenOn]. When the boot script
 * reports [EXIT_ASLEEP] after the files are written, only `sh $BOOT_SCRIPT reload` is retried (up to [MAX_AWAKE_RETRIES]
 * times while the screen stays on, then on the next [onScreenOn]). When all is there already, [ensure] only compares
 * the files (no root). Without root it does nothing: Wheel Mode keeps what the player has.
 */
object WheelModules {
    internal enum class PendingWork { NONE, INSTALL, RELOAD }

    internal enum class RetryDecision {
        /** Install/reload succeeded: notify caller ([com.themoon.y1.navigation.PadWheel.reopen]). */
        SUCCEEDED,
        /** Controller asleep while the screen is still on and retries remain: schedule another retry. */
        SCHEDULE_RETRY,
        /** Controller asleep with screen off or retries exhausted: stay pending for [onScreenOn]. */
        WAIT_FOR_SCREEN_ON,
        /** Non-retryable failure (e.g. [EXIT_MODULE_ERROR]) or nothing to do: stop retrying. */
        STOP
    }

    /** Pure state machine for pending wheel module install/reload work (tested on the JVM). */
    internal class ReloadState {
        var pending: PendingWork = PendingWork.NONE
            private set

        /** True when a `.ko` changed and a deferred [PendingWork.RELOAD] must pass `reload` to [BOOT_SCRIPT]. */
        var reloadModule: Boolean = false
            private set

        val hasPending: Boolean get() = pending != PendingWork.NONE

        fun onDeferredAsleep() {
            pending = PendingWork.INSTALL
        }

        fun onBootResult(
            exitCode: Int,
            interactive: Boolean,
            retriesRemaining: Int,
            forceReload: Boolean = reloadModule
        ): RetryDecision = when (exitCode) {
            EXIT_OK -> {
                pending = PendingWork.NONE
                reloadModule = false
                RetryDecision.SUCCEEDED
            }
            EXIT_ASLEEP -> {
                pending = PendingWork.RELOAD
                reloadModule = reloadModule || forceReload
                if (interactive && retriesRemaining > 0) RetryDecision.SCHEDULE_RETRY
                else RetryDecision.WAIT_FOR_SCREEN_ON
            }
            else -> {
                pending = PendingWork.NONE
                reloadModule = false
                RetryDecision.STOP
            }
        }

        fun clear() {
            pending = PendingWork.NONE
            reloadModule = false
        }
    }

    private data class EnsureSnapshot(val needsReloadOnly: Boolean, val forceReload: Boolean, val genBefore: Long)
    private data class RetrySnapshot(val work: PendingWork, val forceReload: Boolean, val genBefore: Long, val isCurrent: Boolean)

    private val execLock = Any()
    private val stateLock = Any()
    private val state = ReloadState()
    private var screenOnGen = 0L
    private var scheduleToken = 0L
    private var scheduledTask: ScheduledFuture<*>? = null
    private var pendingCallback: (() -> Unit)? = null

    private val scheduler: ScheduledExecutorService by lazy {
        Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "WheelModules").apply { isDaemon = true } }
    }

    /**
     * True when it installed or reloaded something immediately (the wheel's files in /proc can have changed); false
     * when all was there, it deferred because the screen or controller was asleep, or it could not (no root, or the
     * install failed). When a deferred awake retry succeeds later, invokes [onChanged]. Not on the main thread.
     */
    fun ensure(appCtx: Context, onChanged: (() -> Unit)? = null): Boolean {
        val ctx = appCtx.applicationContext
        synchronized(execLock) {
            if (!DeviceModel.isY1(Build.MODEL) && !DeviceModel.isY2(Build.MODEL)) return false
            val modules = ctx.assets.list(ASSET_DIR)?.filter { it.endsWith(".ko") }.orEmpty().sorted()
            if (modules.isEmpty()) return false
            val diff = findDiff(ctx, modules)
            val snap = synchronized(stateLock) {
                EnsureSnapshot(state.pending == PendingWork.RELOAD, state.reloadModule, screenOnGen)
            }
            if (diff == null && !snap.needsReloadOnly) return false

            if (!ApiCompat.isInteractive(ctx)) {
                synchronized(stateLock) {
                    if (diff != null) state.onDeferredAsleep()
                    if (onChanged != null) pendingCallback = onChanged
                    if (screenOnGen != snap.genBefore) scheduleLocked(ctx, MAX_AWAKE_RETRIES)
                }
                Log.i(TAG, "Screen is off: deferring wheel module ${if (diff != null) "install" else "reload"} until wake")
                return false
            }

            if (!BootScreenMigrator.isRootAvailable()) {
                Log.i(TAG, "Root not available: the wheel modules stay as they are")
                synchronized(stateLock) { clearPendingLocked() }
                return false
            }

            if (diff != null && !ApiCompat.isInteractive(ctx)) {
                synchronized(stateLock) {
                    state.onDeferredAsleep()
                    if (onChanged != null) pendingCallback = onChanged
                    if (screenOnGen != snap.genBefore) scheduleLocked(ctx, MAX_AWAKE_RETRIES)
                }
                Log.i(TAG, "Screen turned off during root check: deferring wheel module install until wake")
                return false
            }

            val forceReload = if (diff != null) hasModuleChange(diff.changed.values) else snap.forceReload
            val exitCode = if (diff != null) install(ctx, diff.changed, diff.addHook) else reloadOnly(forceReload)
            val genAfter = synchronized(stateLock) { screenOnGen }
            val interactiveNow = ApiCompat.isInteractive(ctx)
            val decision = synchronized(stateLock) {
                val d = state.onBootResult(exitCode, interactiveNow, MAX_AWAKE_RETRIES, forceReload)
                when (d) {
                    RetryDecision.SUCCEEDED, RetryDecision.STOP -> clearPendingLocked()
                    RetryDecision.SCHEDULE_RETRY -> {
                        if (onChanged != null) pendingCallback = onChanged
                        scheduleLocked(ctx, MAX_AWAKE_RETRIES - 1)
                    }
                    RetryDecision.WAIT_FOR_SCREEN_ON -> {
                        if (onChanged != null) pendingCallback = onChanged
                        if (screenOnGen != genAfter || (interactiveNow && screenOnGen != snap.genBefore)) {
                            scheduleLocked(ctx, MAX_AWAKE_RETRIES)
                        }
                    }
                }
                d
            }
            return decision == RetryDecision.SUCCEEDED
        }
    }

    /**
     * Screen woke up: returns immediately when nothing is pending, otherwise schedules a debounced delayed retry on
     * the background thread and invokes [onChanged] if it succeeds. Safe to call on the main thread.
     */
    fun onScreenOn(appCtx: Context, onChanged: () -> Unit) {
        val ctx = appCtx.applicationContext
        synchronized(stateLock) {
            screenOnGen++
            if (!state.hasPending) return
            pendingCallback = onChanged
            scheduleLocked(ctx, MAX_AWAKE_RETRIES)
        }
    }

    private fun scheduleLocked(appCtx: Context, retriesRemaining: Int) {
        cancelScheduledLocked()
        val token = ++scheduleToken
        scheduledTask = scheduler.schedule(
            { runPendingRetry(appCtx, retriesRemaining, token) },
            RETRY_DELAY_MS,
            TimeUnit.MILLISECONDS
        )
    }

    private fun cancelScheduledLocked() {
        scheduledTask?.cancel(false)
        scheduledTask = null
    }

    private fun clearPendingLocked() {
        scheduleToken++
        cancelScheduledLocked()
        state.clear()
        pendingCallback = null
    }

    private fun runPendingRetry(appCtx: Context, retriesRemaining: Int, token: Long) {
        var callbackToRun: (() -> Unit)? = null
        synchronized(execLock) {
            val snap = synchronized(stateLock) {
                RetrySnapshot(state.pending, state.reloadModule, screenOnGen, token == scheduleToken)
            }
            if (!snap.isCurrent || snap.work == PendingWork.NONE) return

            if (!ApiCompat.isInteractive(appCtx)) {
                synchronized(stateLock) {
                    if (screenOnGen != snap.genBefore) scheduleLocked(appCtx, MAX_AWAKE_RETRIES)
                }
                return
            }

            var forceReload = snap.forceReload
            val exitCode = when (snap.work) {
                PendingWork.INSTALL -> {
                    if (!DeviceModel.isY1(Build.MODEL) && !DeviceModel.isY2(Build.MODEL)) {
                        synchronized(stateLock) { clearPendingLocked() }
                        return
                    }
                    val modules = appCtx.assets.list(ASSET_DIR)?.filter { it.endsWith(".ko") }.orEmpty().sorted()
                    val diff = if (modules.isNotEmpty()) findDiff(appCtx, modules) else null
                    if (diff == null) {
                        synchronized(stateLock) { clearPendingLocked() }
                        return
                    }
                    if (!BootScreenMigrator.isRootAvailable()) {
                        Log.i(TAG, "Root not available: the wheel modules stay as they are")
                        synchronized(stateLock) { clearPendingLocked() }
                        return
                    }
                    if (!ApiCompat.isInteractive(appCtx)) {
                        synchronized(stateLock) {
                            if (screenOnGen != snap.genBefore) scheduleLocked(appCtx, MAX_AWAKE_RETRIES)
                        }
                        return
                    }
                    forceReload = hasModuleChange(diff.changed.values)
                    install(appCtx, diff.changed, diff.addHook)
                }
                PendingWork.RELOAD -> {
                    if (!BootScreenMigrator.isRootAvailable()) {
                        synchronized(stateLock) { clearPendingLocked() }
                        return
                    }
                    reloadOnly(forceReload)
                }
                PendingWork.NONE -> return
            }

            val genAfter = synchronized(stateLock) { screenOnGen }
            val interactiveNow = ApiCompat.isInteractive(appCtx)
            synchronized(stateLock) {
                val decision = state.onBootResult(exitCode, interactiveNow, retriesRemaining, forceReload)
                when (decision) {
                    RetryDecision.SUCCEEDED -> {
                        callbackToRun = pendingCallback
                        clearPendingLocked()
                    }
                    RetryDecision.SCHEDULE_RETRY -> scheduleLocked(appCtx, retriesRemaining - 1)
                    RetryDecision.WAIT_FOR_SCREEN_ON -> {
                        if (screenOnGen != genAfter || (interactiveNow && screenOnGen != snap.genBefore)) {
                            scheduleLocked(appCtx, MAX_AWAKE_RETRIES)
                        }
                    }
                    RetryDecision.STOP -> clearPendingLocked()
                }
            }
        }
        callbackToRun?.invoke()
    }

    private data class Diff(val changed: Map<String, String>, val addHook: Boolean)

    private fun findDiff(appCtx: Context, modules: List<String>): Diff? {
        // Asset name to the file in /system
        val files = modules.associate { "$ASSET_DIR/$it" to "$MODULE_DIR/$it" } + (BOOT_ASSET to BOOT_SCRIPT)
        val changed = files.filter { (asset, target) ->
            File(target).let { !it.isFile || !it.readBytes().contentEquals(asset(appCtx, asset)) }
        }
        val recovery = File(RECOVERY_SCRIPT)
        val addHook = recovery.isFile && !hasHook(recovery.readText())
        return if (changed.isEmpty() && !addHook) null else Diff(changed, addHook)
    }

    private fun install(context: Context, changed: Map<String, String>, addHook: Boolean): Int {
        val staged = changed.map { (asset, target) ->
            File(context.cacheDir, "wheel_" + asset.substringAfterLast('/')).also { it.writeBytes(asset(context, asset)) } to target
        }
        val hook = File(context.cacheDir, "wheel_hook.sh").also { it.writeText(HOOK_LINES) }
        try {
            val script = installScript(staged.map { it.first.absolutePath to it.second }, addHook, hook.absolutePath)
            val exitCode = runSu(script)
            Log.i(TAG, "Wheel files ${changed.values.joinToString()} installed, hook ${if (addHook) "added" else "there"}: su exit $exitCode")
            return exitCode
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to install the wheel modules", e)
            return 1
        } finally {
            staged.forEach { it.first.delete() }
            hook.delete()
        }
    }

    private fun reloadOnly(forceReload: Boolean): Int = try {
        val exitCode = runSu(reloadScript(forceReload))
        Log.i(TAG, "Wheel module reload: su exit $exitCode")
        exitCode
    } catch (e: Throwable) {
        Log.e(TAG, "Failed to reload the wheel modules", e)
        1
    }

    private fun hasModuleChange(targets: Collection<String>): Boolean = targets.any { it.endsWith(".ko") }

    private fun runSu(script: String): Int {
        val process = ProcessBuilder("su").redirectErrorStream(true).start()
        DataOutputStream(process.outputStream).use { os ->
            os.writeBytes(script)
        }
        val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
        val exitCode = process.waitFor()
        if (exitCode != 0 && output.isNotEmpty()) {
            Log.w(TAG, "Wheel su output (exit $exitCode): $output")
        }
        return exitCode
    }

    internal fun installScript(
        staged: List<Pair<String, String>>,
        addHook: Boolean,
        hookPath: String
    ): String = buildString {
        append("set -e\n")
        append("mount -o remount,rw /system 2>/dev/null || mount -o remount,rw /system\n")
        // Read-only again also when a write fails (set -e exits here with 1 so only boot.sh can exit 2)
        append("trap 'rc=\$?; mount -o remount,ro /system 2>/dev/null; [ \"\$rc\" = 0 ] || exit 1' EXIT\n")
        append("mkdir -p $MODULE_DIR\n")
        for ((filePath, target) in staged) {
            RootFileInstall.lines(filePath, target).forEach { append("$it\n") }
        }
        if (addHook) {
            // A whole new script next to the old one, then a rename: a failed write leaves the old script as it was
            val next = "$RECOVERY_SCRIPT.classy_tmp"
            append("cat $RECOVERY_SCRIPT $hookPath > $next\n")
            append("chmod 755 $next\n")
            append("chown root:root $next\n")
            append("mv $next $RECOVERY_SCRIPT\n")
        }
        append("sync\n")
        append("set +e\n")
        append("if mount -o remount,ro /system 2>/dev/null; then\n")
        append("  trap - EXIT\n")
        append("else\n")
        append("  trap 'rc=\$?; mount -o remount,ro /system 2>/dev/null; exit \$rc' EXIT\n")
        append("fi\n")
        // Now, as at the next boot: reload only when a .ko changed (otherwise keep a working loader and self-heal if missing)
        append(reloadScript(forceReload = hasModuleChange(staged.map { it.second })))
    }

    internal fun reloadScript(forceReload: Boolean = true): String =
        if (forceReload) "sh $BOOT_SCRIPT reload; exit \$?\n" else "sh $BOOT_SCRIPT; exit \$?\n"

    private fun asset(context: Context, name: String): ByteArray = context.assets.open(name).use { it.readBytes() }

    private const val TAG = "Classy"
    private const val ASSET_DIR = "wheel"
    private const val BOOT_ASSET = "$ASSET_DIR/boot.sh"
    private const val MODULE_DIR = "/system/lib/modules"
    private const val RECOVERY_SCRIPT = "/system/etc/install-recovery.sh"

    internal const val EXIT_OK = 0
    internal const val EXIT_ASLEEP = 2
    internal const val EXIT_MODULE_ERROR = 3
    internal const val RETRY_DELAY_MS = 3000L
    internal const val MAX_AWAKE_RETRIES = 2

    /** The boot script of the wheel modules (the asset `wheel/boot.sh`; scripts/build-rom.sh installs it too). */
    const val BOOT_SCRIPT = "/system/etc/classy_wheel.sh"

    /** The line of install-recovery.sh that runs [BOOT_SCRIPT] (the same in the ROM). */
    const val HOOK = "[ -f $BOOT_SCRIPT ] && sh $BOOT_SCRIPT"
    private const val HOOK_LINES = "\n# The wheel modules of Classy (tools/y1_wheel, tools/y2_wheel)\n$HOOK\n"

    /** True when [script] (install-recovery.sh) runs [BOOT_SCRIPT] already. */
    fun hasHook(script: String): Boolean = script.lineSequence().any { it.trim() == HOOK }
}
