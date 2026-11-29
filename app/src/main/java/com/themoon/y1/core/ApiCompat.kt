package com.themoon.y1.core

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import android.view.View
import java.util.zip.ZipFile

/**
 * Fallbacks for Android versions before 4.4 (API 19), for the Y1 (Android 4.2, API 17).
 * On API 19 and later, each call does the same as the plain API call.
 */
object ApiCompat {
    /**
     * [View.isInLayout] (API 18). Before API 18, Android cannot tell if the view tree is in a layout pass:
     * then the value is [selfInLayout], which the caller sets while its own onLayout runs.
     */
    fun isInLayout(view: View, selfInLayout: Boolean): Boolean =
        if (Build.VERSION.SDK_INT >= 18) view.isInLayout else selfInLayout

    /** [View.isAttachedToWindow] (API 19). Before API 19: the view has a window token. */
    fun isAttachedToWindow(view: View): Boolean =
        if (Build.VERSION.SDK_INT >= 19) view.isAttachedToWindow else view.windowToken != null

    /** The screen is on: [PowerManager.isInteractive] (API 20), before it isScreenOn. True without a PowerManager. */
    @Suppress("DEPRECATION")
    fun isInteractive(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return if (Build.VERSION.SDK_INT >= 20) pm.isInteractive else pm.isScreenOn
    }

    /** The free bytes for apps. Before API 18, StatFs has only the Int forms of the block counts. */
    @Suppress("DEPRECATION")
    fun availableBytes(stat: StatFs): Long =
        if (Build.VERSION.SDK_INT >= 18) stat.availableBlocksLong * stat.blockSizeLong
        else stat.availableBlocks.toLong() * stat.blockSize.toLong()

    /**
     * An alarm at [triggerAt] exactly: [AlarmManager.set] is inexact from API 19 on, setExact came in API 19.
     * The exact-alarm permission is from API 31 on; the players run API 17 and 19.
     */
    @SuppressLint("MissingPermission")
    fun setExactAlarm(am: AlarmManager, type: Int, triggerAt: Long, operation: PendingIntent) {
        if (Build.VERSION.SDK_INT >= 19) am.setExact(type, triggerAt, operation) else am.set(type, triggerAt, operation)
    }
}

/**
 * [use] for a [ZipFile] or a [java.util.jar.JarFile]: ZipFile is a Closeable only from API 19 on Android, so
 * `ZipFile(f).use {}` fails before it (IncompatibleClassChangeError, an Error that `catch (e: Exception)` does not get).
 * Closes the file at the end, also when [block] returns from the calling function; when [block] fails, a close
 * failure does not hide the first exception.
 */
inline fun <Z : ZipFile, R> Z.useZip(block: (Z) -> R): R {
    var failure: Throwable? = null
    try {
        return block(this)
    } catch (e: Throwable) {
        failure = e
        throw e
    } finally {
        // finally: a return from inside [block] leaves this function without passing the lines after the try
        if (failure == null) {
            close()
        } else {
            try { close() } catch (_: Throwable) {}
        }
    }
}
