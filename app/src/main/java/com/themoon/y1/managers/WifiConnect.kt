package com.themoon.y1.managers

import android.content.Context
import android.net.ConnectivityManager
import android.net.wifi.WifiManager

/** A connection for a download that the user starts: Wi-Fi goes on when it is off. */
object WifiConnect {
    private const val STEP_MS = 500L
    private const val STEPS = 20

    fun isConnected(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        return cm.activeNetworkInfo?.isConnected == true
    }

    /**
     * Waits up to 10 s for a connection, and turns Wi-Fi on first when it is off. False: no connection, or
     * [isCancelled]. Not for the main thread.
     */
    fun await(context: Context, isCancelled: () -> Boolean): Boolean {
        if (isConnected(context)) return true
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        if (wm != null && !wm.isWifiEnabled) wm.isWifiEnabled = true
        repeat(STEPS) {
            if (isCancelled()) return false
            try {
                Thread.sleep(STEP_MS)
            } catch (_: InterruptedException) {
                return false
            }
            if (isConnected(context)) return true
        }
        return false
    }
}
