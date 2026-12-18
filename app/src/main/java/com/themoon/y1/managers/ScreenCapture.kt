package com.themoon.y1.managers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaScannerConnection
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.themoon.y1.MainActivity
import com.themoon.y1.StoragePaths
import com.themoon.y1.photos.PhotoLibrary
import com.themoon.y1.views.Notice
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Captures the screen as a lossless PNG after the Power menu closes.
 *
 * Uses `su -c "screencap -p"` first so SurfaceFlinger composites every layer generically (UI, status bar, and
 * [SurfaceView] layers such as videos and games). Falls back to drawing the app content view on unrooted devices
 * (rejecting active [SurfaceView] screens rather than saving an incomplete black frame).
 */
object ScreenCapture {

    private const val TAG = "ScreenCapture"
    private const val FLASH_ALPHA = 0.65f
    private const val FLASH_DURATION_MS = 150L
    /** Delay after layout settles so SurfaceFlinger commits the restored frame before `screencap` reads it. */
    private const val FRAME_SETTLE_MS = 150L
    private const val VIEW_CAPTURE_TIMEOUT_MS = 2000L

    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var inProgress = false

    /**
     * Schedules a capture right after the Power menu pops off the back stack.
     * Finishes any active [com.themoon.y1.views.MenuSlide] and waits for layout,
     * [com.themoon.y1.views.ListRows.select], and a frame commit before capturing.
     */
    fun captureAfterClose(activity: MainActivity, localize: (String) -> String) {
        if (inProgress) return
        val contentHost = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val contentRoot = contentHost.getChildAt(0) as? ViewGroup ?: return

        inProgress = true
        activity.finishMenuSlide()

        // Wait for layout pass + ListRows.select (2 posted frames) + SurfaceFlinger commit.
        contentRoot.post {
            contentRoot.post {
                contentRoot.post {
                    activity.finishMenuSlide()
                    contentRoot.postDelayed({
                        startCapture(activity, contentHost, contentRoot, localize)
                    }, FRAME_SETTLE_MS)
                }
            }
        }
    }

    private fun startCapture(
        activity: MainActivity,
        contentHost: ViewGroup,
        contentRoot: ViewGroup,
        localize: (String) -> String
    ) {
        if (activity.isFinishing || activity.isFakeScreenOff) {
            inProgress = false
            return
        }
        activity.finishMenuSlide()

        val app = activity.applicationContext
        val savedMsg = localize("Screenshot saved")
        val failedMsg = localize("Screenshot failed")
        val timestamp = System.currentTimeMillis()

        Thread({
            var targetPath: String? = null
            val ok = try {
                // 1. Prefer generic SurfaceFlinger capture via root `screencap -p`.
                val pngBytes = captureViaScreencap()
                if (pngBytes != null) {
                    main.post { if (!activity.isFinishing) showFlash(contentHost) }
                    saveBytes(timestamp) { out ->
                        out.write(pngBytes)
                        true
                    }?.also { targetPath = it } != null
                } else {
                    // 2. Fallback for unrooted devices: draw the View hierarchy (skip if SurfaceView is active).
                    val bitmap = captureViaViewSync(activity, contentRoot)
                    if (bitmap == null) {
                        false
                    } else {
                        main.post { if (!activity.isFinishing) showFlash(contentHost) }
                        try {
                            saveBytes(timestamp) { out ->
                                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                            }?.also { targetPath = it } != null
                        } finally {
                            bitmap.recycle()
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to capture screenshot", e)
                false
            } finally {
                inProgress = false
            }

            if (ok) {
                onSaved(app, targetPath, savedMsg)
            } else {
                Notice.error(app, failedMsg)
            }
        }, "y1-screenshot").start()
    }

    private fun saveBytes(timestamp: Long, write: (OutputStream) -> Boolean): String? {
        val dir = StoragePaths.getScreenshotsDir()
        val target = ScreenshotFiles.nextFile(dir, timestamp)
        return if (ScreenshotFiles.writeAtomic(target, write)) target.absolutePath else null
    }

    private fun onSaved(app: Context, path: String?, savedMsg: String) {
        path?.let {
            try {
                MediaScannerConnection.scanFile(app, arrayOf(it), arrayOf("image/png"), null)
            } catch (_: Exception) {
            }
        }
        main.post { PhotoLibrary.onCardReady() }
        Notice.show(app, savedMsg)
    }

    /**
     * Runs `su -c "screencap -p"` and returns the raw PNG bytes when valid, or null if root/screencap fails.
     * Reading stdout avoids PTY newline mangling, shell quoting issues, and root-owned temp files.
     */
    private fun captureViaScreencap(): ByteArray? {
        var proc: Process? = null
        return try {
            proc = Runtime.getRuntime().exec(arrayOf("su", "-c", "screencap -p"))
            try {
                proc.outputStream.close()
            } catch (_: Exception) {
            }
            val buffer = ByteArrayOutputStream(128 * 1024)
            proc.inputStream.use { input ->
                val chunk = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(chunk)
                    if (read <= 0) break
                    buffer.write(chunk, 0, read)
                }
            }
            val exit = proc.waitFor()
            val bytes = buffer.toByteArray()
            if (exit == 0 && ScreenshotFiles.isPng(bytes)) bytes else null
        } catch (e: Exception) {
            Log.w(TAG, "screencap failed, falling back to View capture: ${e.message}")
            null
        } finally {
            try {
                proc?.destroy()
            } catch (_: Exception) {
            }
        }
    }

    /** Captures [contentRoot] on the main thread; returns null if a visible [SurfaceView] is present. */
    private fun captureViaViewSync(activity: MainActivity, contentRoot: ViewGroup): Bitmap? {
        var result: Bitmap? = null
        val latch = CountDownLatch(1)
        main.post {
            try {
                if (!activity.isFinishing && !activity.isFakeScreenOff && !hasVisibleSurfaceView(contentRoot)) {
                    result = grabBitmap(contentRoot)
                }
            } finally {
                latch.countDown()
            }
        }
        latch.await(VIEW_CAPTURE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        return result
    }

    private fun hasVisibleSurfaceView(view: View): Boolean {
        if (view.visibility != View.VISIBLE) return false
        if (view is SurfaceView) return true
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                if (hasVisibleSurfaceView(view.getChildAt(i))) return true
            }
        }
        return false
    }

    private fun grabBitmap(root: View): Bitmap? {
        val w = root.width
        val h = root.height
        if (w <= 0 || h <= 0) return null
        val bmp = try {
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "OOM creating screenshot bitmap (${w}x${h})", e)
            return null
        }
        return try {
            val canvas = Canvas(bmp)
            root.draw(canvas)
            bmp
        } catch (e: Exception) {
            Log.w(TAG, "Failed to draw view hierarchy", e)
            bmp.recycle()
            null
        }
    }

    /** Brief white flash over the activity window to confirm the frame was captured. */
    private fun showFlash(host: ViewGroup) {
        val flash = View(host.context).apply {
            setBackgroundColor(Color.WHITE)
            alpha = FLASH_ALPHA
            isClickable = false
            isFocusable = false
        }
        host.addView(
            flash,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        flash.animate()
            .alpha(0f)
            .setDuration(FLASH_DURATION_MS)
            .withEndAction {
                try {
                    host.removeView(flash)
                } catch (_: Exception) {
                }
            }
            .start()
    }
}
