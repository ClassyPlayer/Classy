package com.themoon.y1.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.themoon.y1.managers.WifiConnect
import com.themoon.y1.podcasts.PodcastHttp
import com.themoon.y1.sync.SyncLocks
import okhttp3.Call
import okhttp3.Request
import java.io.IOException
import java.io.InputStream

/**
 * The download of a speech model ([VoiceModel]) into the app's files. One at a time. It does not belong to a screen
 * or an activity: it goes on when the user leaves Settings, and with the screen off.
 * All functions and callbacks are for the main thread.
 */
object VoiceModelDownload {
    enum class Result { DONE, CANCELLED, NO_WIFI, NO_SPACE, FAILED }

    /** The value of [percent] until the first data comes (Wi-Fi starts, or the server answers). */
    const val CONNECTING = -1

    private const val TAG = "VoiceModelDownload"
    private const val SPACE_MARGIN = 10_000_000L
    /** The locks end by themselves after this time: a download that hangs must not empty the battery. */
    private const val MAX_LOCK_MS = 30 * 60_000L

    private class Run(val model: VoiceModel) {
        @Volatile var cancelled = false
        @Volatile var call: Call? = null
        var percent = CONNECTING
    }

    private val handler = Handler(Looper.getMainLooper())
    private var run: Run? = null

    /** The progress of the download (0 to 100, or [CONNECTING]), or null when none runs. */
    val percent: Int? get() = run?.takeIf { !it.cancelled }?.percent

    /** The model that downloads, or null when none does. */
    val model: VoiceModel? get() = run?.takeIf { !it.cancelled }?.model

    /** Starts the download of [model]. False when one still runs (also a cancelled one that did not end yet). */
    fun start(context: Context, model: VoiceModel, onProgress: () -> Unit, onEnd: (Result) -> Unit): Boolean {
        if (run != null) return false
        val app = context.applicationContext
        val mine = Run(model)
        run = mine
        Thread({
            val result = try {
                SyncLocks.hold(app, "Classy:VoiceModel", MAX_LOCK_MS) {
                    download(app, mine) { percent ->
                        handler.post {
                            mine.percent = percent
                            if (!mine.cancelled) onProgress()
                        }
                    }
                }
            } catch (t: Throwable) {
                if (!mine.cancelled) Log.w(TAG, "download: $t")
                Result.FAILED
            }
            handler.post {
                run = null
                onEnd(if (mine.cancelled && result != Result.DONE) Result.CANCELLED else result)
            }
        }, "VoiceModelDownload").start()
        return true
    }

    fun cancel() {
        val r = run ?: return
        r.cancelled = true
        // Also a read that waits for the server stops now. Not on the main thread: it can close a TLS socket
        val call = r.call ?: return
        Thread({ call.cancel() }, "VoiceModelCancel").start()
    }

    private fun download(app: Context, run: Run, onProgress: (Int) -> Unit): Result {
        if (app.filesDir.usableSpace < run.model.totalBytes + SPACE_MARGIN) return Result.NO_SPACE
        if (!WifiConnect.await(app) { run.cancelled }) return Result.NO_WIFI
        val fetcher = VoiceModelFetcher(run.model.files, VoiceEngine.modelDir(app, run.model), { run.cancelled }) { url -> open(run, url) }
        fetcher.fetch(onProgress)
        VoiceEngine.replaceModel(app, run.model) { fetcher.install() }
        return Result.DONE
    }

    private fun open(run: Run, url: String): InputStream {
        val call = PodcastHttp.client.newCall(
            Request.Builder().url(url).header("User-Agent", "Classy").header("Accept-Encoding", "identity").build()
        )
        run.call = call
        // A cancel just before the line above did not see this call
        if (run.cancelled) call.cancel()
        val response = call.execute()
        val body = response.body()
        if (!response.isSuccessful || body == null) {
            response.close()
            throw IOException("HTTP ${response.code()}")
        }
        return body.byteStream()
    }
}
