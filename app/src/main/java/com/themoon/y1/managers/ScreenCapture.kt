package com.themoon.y1.managers

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaScannerConnection
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.themoon.y1.MainActivity
import com.themoon.y1.StoragePaths
import com.themoon.y1.views.Notice

/**
 * Captures the Classy UI window (including the status bar, excluding transient [Notice] overlays) as a lossless PNG
 * after the Power menu closes. Works on both Y1 (API 17) and Y2 (API 19) without root.
 */
object ScreenCapture {

    private const val TAG = "ScreenCapture"
    private const val FLASH_ALPHA = 0.65f
    private const val FLASH_DURATION_MS = 150L

    @Volatile
    private var inProgress = false

    /**
     * Schedules a capture right after the Power menu pops off the back stack.
     * Finishes any active [com.themoon.y1.views.MenuSlide] and waits 3 posted frames so layout and
     * [com.themoon.y1.views.ListRows.select] finish restoring the underlying screen before drawing.
     */
    fun captureAfterClose(activity: MainActivity, localize: (String) -> String) {
        if (inProgress) return
        val contentHost = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val contentRoot = contentHost.getChildAt(0) as? ViewGroup ?: return

        inProgress = true
        activity.finishMenuSlide()

        // Wait for layout pass + ListRows.select (which posts two frames after onGlobalLayout).
        contentRoot.post {
            contentRoot.post {
                contentRoot.post {
                    takeNow(activity, contentHost, contentRoot, localize)
                }
            }
        }
    }

    private fun takeNow(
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

        val bitmap = grabBitmap(contentRoot)
        if (bitmap == null) {
            inProgress = false
            Notice.error(activity, localize("Screenshot failed"))
            return
        }

        showFlash(contentHost)

        val app = activity.applicationContext
        val savedMsg = localize("Screenshot saved")
        val failedMsg = localize("Screenshot failed")
        val timestamp = System.currentTimeMillis()

        Thread({
            var targetPath: String? = null
            val ok = try {
                val dir = StoragePaths.getScreenshotsDir()
                val target = ScreenshotFiles.nextFile(dir, timestamp)
                val written = ScreenshotFiles.writeAtomic(target) { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                if (written) targetPath = target.absolutePath
                written
            } catch (e: Exception) {
                Log.w(TAG, "Failed to save screenshot", e)
                false
            } finally {
                bitmap.recycle()
                inProgress = false
            }

            if (ok) {
                targetPath?.let { path ->
                    try {
                        MediaScannerConnection.scanFile(app, arrayOf(path), arrayOf("image/png"), null)
                    } catch (_: Exception) {
                    }
                }
                Notice.show(app, savedMsg)
            } else {
                Notice.error(app, failedMsg)
            }
        }, "y1-screenshot").start()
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
