package com.themoon.y1.battery

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.themoon.y1.DeviceModel
import com.themoon.y1.AppPrefs
import com.themoon.y1.Prefs
import java.io.File

/**
 * Settings → Battery → Charge Speed (Y2): a wall charger charges the Y2 at 1100 mA, which heats it. The kernel module
 * y2_chargelimit (tools/y2_wheel) takes a limit in mA in [PARAM]; this writes it (with root) at each app start and
 * each time a charger comes, and when the setting changes. The kernel keeps the limit until the next boot.
 */
object ChargeSpeed {
    private const val TAG = "ChargeSpeed"
    private const val REAPPLY_MS = 3_000L
    private const val PARAM = "/sys/module/y2_chargelimit/parameters/ma"

    /** The limit the app wrote last (mA, -1 = none); null before the first write. */
    @Volatile var applied: Int? = null
        private set

    /** The labels of the values (translation keys). */
    val LABELS = arrayOf("Fast", "Gentle (500 mA)", "Slow (300 mA)")

    /** The limit in mA of a stored value; -1 = none. */
    fun limit(value: Int): Int = when (value) {
        1 -> 500
        2 -> 300
        else -> -1
    }

    /** The module is loaded (the Y2 with Classy's modules). */
    fun available(): Boolean = DeviceModel.isY2(Build.MODEL) && File(PARAM).exists()

    fun start(context: Context) {
        if (!DeviceModel.isY2(Build.MODEL)) return
        val c = context.applicationContext
        c.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                apply(context)
                // The kernel can set the current again while it identifies the charger
                Handler(Looper.getMainLooper()).postDelayed({ apply(context) }, REAPPLY_MS)
            }
        }, IntentFilter(Intent.ACTION_POWER_CONNECTED))
        apply(c)
    }

    /** Writes the chosen limit (on a thread, with root); nothing when the module is not loaded. */
    fun apply(context: Context) {
        if (!available()) return
        val ma = limit(Prefs.CHARGE_SPEED.get(AppPrefs.get(context)))
        Thread {
            try {
                if (Runtime.getRuntime().exec(arrayOf("su", "-c", "echo $ma > $PARAM")).waitFor() == 0) applied = ma
            } catch (e: Throwable) {
                Log.w(TAG, "Could not set the charge limit", e)
            }
        }.start()
    }
}
