package com.themoon.y1.battery

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import com.themoon.y1.DeviceModel
import com.themoon.y1.AppPrefs
import com.themoon.y1.Prefs
import java.io.File
import java.util.concurrent.Executors

/**
 * Settings → Battery → Charge Speed (Y2): a wall charger charges the Y2 (1300 mAh) at 1100 mA (0.85 C), which heats it. The kernel module
 * y2_chargelimit (tools/y2_wheel) takes a limit in mA in [PARAM]; this writes it (with root) at each app start and
 * each time a charger comes, and when the setting changes (Auto: also every [ChargeAuto.UPDATE_MS], by the PMIC temperature). The kernel keeps the
 * limit until the next boot. Auto and Off keep the CPU awake (a timed wake lock) while a charger is in, so the limit follows the temperature also
 * with the screen off.
 */
object ChargeSpeed {
    private const val TAG = "ChargeSpeed"
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "ChargeSpeed").apply { isDaemon = true } }
    private const val REAPPLY_MS = 3_000L
    private const val PARAM = "/sys/module/y2_chargelimit/parameters/ma"

    /** The limit the app wrote last (mA, -1 = none); null before the first write. */
    @Volatile var applied: Int? = null
        private set

    /** The last write failed (no root, or an error): the tick tries again, also in a fixed mode. */
    @Volatile private var failed = false

    /** The labels of the values (translation keys). */
    val LABELS = arrayOf("Fast", "Gentle (500 mA)", "Slow (300 mA)", "Auto (by temperature)", "Off (no charging)")
    const val AUTO = 3
    /**
     * No charging: the limit is [OFF_MA], and [applied] is that then. Safeguard: see [holds]. (The kernel's hold mode,
     * Charging_CallState, did not stop a USB charge on the Y2; a limit of 1 mA does: no current.)
     */
    const val OFF = 4
    const val OFF_MA = 1
    /** Off holds charging only from this level; below [FLOOR] it charges again, until [FLOOR] + [BACK] (no flicker at the edge). */
    const val FLOOR = 20
    private const val BACK = 5

    /**
     * Off: whether charging is held, from the gauge in % and the battery voltage in mV (null = unreadable) and whether it is
     * held now. The lower of the two levels counts: the Y2's gauge stays too high while the battery empties (BatteryGuardLogic),
     * so the voltage gives the level too. Nothing readable: charge.
     */
    fun holds(gauge: Int?, mV: Int?, holding: Boolean): Boolean {
        val level = listOfNotNull(gauge?.toFloat(), mV?.let { BatteryGuardLogic.percentAt(it.toFloat()) }).minOrNull() ?: return false
        return level >= if (holding) FLOOR else FLOOR + BACK
    }
    private const val AUTO_TICK_MS = ChargeAuto.UPDATE_MS

    /** The limit in mA of a stored value (not Auto, see [ChargeAuto]); -1 = none. */
    fun limit(value: Int): Int = when (value) {
        1 -> 500
        2 -> 300
        else -> -1
    }

    /** The module is loaded (the Y2 with Classy's modules). */
    fun available(): Boolean = DeviceModel.isY2(Build.MODEL) && File(PARAM).exists()

    /** Auto's limit [ma]: a limit under [ChargeAuto.MIN_MA] (down to a pause) is for a battery that can wait, see [holds]. */
    fun autoLimit(ma: Int, gauge: Int?, mV: Int?, paused: Boolean): Int =
        if (ma in 0 until ChargeAuto.MIN_MA && !holds(gauge, mV, paused)) ChargeAuto.MIN_MA else ma

    fun start(context: Context) {
        if (!DeviceModel.isY2(Build.MODEL)) return
        val c = context.applicationContext
        c.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_POWER_DISCONNECTED) {
                    holdAwake(context)
                    return
                }
                ChargeAuto.plugged()
                apply(context)
                // The kernel can set the current again while it identifies the charger
                Handler(Looper.getMainLooper()).postDelayed({ apply(context) }, REAPPLY_MS)
            }
        }, IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        })
        apply(c)
        // Auto: the temperature changes the step while the charger is in (no wake lock: it runs only while the CPU is awake)
        val main = Handler(Looper.getMainLooper())
        main.postDelayed(object : Runnable {
            override fun run() {
                val speed = Prefs.CHARGE_SPEED.get(AppPrefs.get(c))
                if (speed == AUTO || speed == OFF) apply(c, update = true) else if (failed) apply(c)
                main.postDelayed(this, AUTO_TICK_MS)
            }
        }, AUTO_TICK_MS)
    }

    /** Writes the chosen limit (on a thread, with root); nothing when the module is not loaded. */
    fun apply(context: Context, update: Boolean = false) {
        if (!available()) return
        holdAwake(context)
        // One worker, in order, and the setting is read when the job runs: an older request cannot write over a newer one
        worker.execute {
            try {
                val value = Prefs.CHARGE_SPEED.get(AppPrefs.get(context))
                // The kernel's limit is read one time (su): not at each tick
                if (value == AUTO && !ChargeAuto.isSeeded()) ChargeAuto.seed(kernelLimit())
                // The tick does nothing without a charger, so it never runs su for nothing
                if (update && (value == AUTO || value == OFF) && !charging()) return@execute
                var ma = when {
                    value == OFF -> if (holds(int("capacity"), int("batt_vol"), applied == OFF_MA)) OFF_MA else -1
                    value != AUTO -> limit(value)
                    // Auto: the controller moves its limit only at an update
                    update -> ChargeAuto.update(ChargeAuto.pmic(), ChargeTarget.clamp(Prefs.CHARGE_TARGET.get(AppPrefs.get(context))) * 10, ChargeAuto.measuredMa())
                    else -> ChargeAuto.current()
                }
                if (value == AUTO) ma = autoLimit(ma, int("capacity"), int("batt_vol"), applied?.let { it in 0 until ChargeAuto.MIN_MA } == true)
                // ...and writes only when the limit moved by a step or more (plug, start, setting change and module install
                // write always): the driver rounds to its steps, and su is not run for a few mA
                // (a limit that comes back over the floor of Auto is written too, even for a few mA)
                if (update && applied?.let { kotlin.math.abs(mA(ma) - mA(it)) < MIN_STEP_MA && !(it in 0 until ChargeAuto.MIN_MA && ma >= ChargeAuto.MIN_MA) } == true) return@execute
                failed = Runtime.getRuntime().exec(arrayOf("su", "-c", "echo $ma > $PARAM")).waitFor() != 0
                if (!failed) applied = ma
            } catch (e: Throwable) {
                failed = true
                Log.w(TAG, "Could not set the charge limit", e)
            }
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null

    /**
     * Auto and Off need a tick each [ChargeAuto.UPDATE_MS] while a charger is in, but the CPU sleeps with the screen off and the
     * handler does not run: a wake lock for a few ticks, taken again at each tick (so it ends by itself if the app stops, and it is
     * released when the setting is another or no charger is in).
     */
    @Synchronized private fun holdAwake(context: Context) {
        val value = Prefs.CHARGE_SPEED.get(AppPrefs.get(context))
        val lock = wakeLock ?: (context.applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "classy:charge").apply { setReferenceCounted(false) }.also { wakeLock = it }
        if ((value == AUTO || value == OFF) && charging()) lock.acquire(3 * ChargeAuto.UPDATE_MS)
        else if (lock.isHeld) lock.release()
    }

    /** The limit that the module has (root only: the file is 0600); -1 when it cannot be read. */
    private fun kernelLimit(): Int = try {
        Runtime.getRuntime().exec(arrayOf("su", "-c", "cat $PARAM")).inputStream.bufferedReader().use { it.readText() }.trim().toInt()
    } catch (_: Exception) {
        -1
    }

    /** A limit in mA for a comparison: -1 (none) is the charger's full [ChargeAuto.MAX_MA]. */
    private fun mA(limit: Int): Int = if (limit < 0) ChargeAuto.MAX_MA else limit

    private const val MIN_STEP_MA = 25

    private fun int(name: String): Int? = try {
        File("/sys/class/power_supply/battery/$name").readText().trim().toIntOrNull()
    } catch (_: Exception) {
        null
    }

    /** A charger is in. Unreadable status (null) is not "out" while a limit under [ChargeAuto.MIN_MA] holds: the floor check must go on. */
    fun chargerIn(ac: String?, usb: String?, restricted: Boolean): Boolean =
        ac == "1" || usb == "1" || (ac == null && usb == null && restricted)

    private fun online(name: String): String? = try {
        File("/sys/class/power_supply/$name/online").readText().trim()
    } catch (_: Exception) {
        null
    }

    private fun charging(): Boolean = chargerIn(online("ac"), online("usb"), applied?.let { it in 0 until ChargeAuto.MIN_MA } == true)
}
