package com.themoon.y1.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.KeyEvent
import android.view.ViewConfiguration
import com.themoon.y1.MainActivity
import com.themoon.y1.Prefs
import com.themoon.y1.controllers.settings.ActionScreens
import com.themoon.y1.managers.AudioPlayerManager
import com.themoon.y1.managers.AudioSources
import com.themoon.y1.managers.FmRadioManager
import com.themoon.y1.models.SongItem
import com.themoon.y1.navigation.NavigationManager
import com.themoon.y1.views.Notice
import java.io.File
import java.util.concurrent.FutureTask

/**
 * Voice Search: hold Play/Pause, say an artist and a title ("Arctic Monkeys 505"), release: the track plays.
 * All of it runs on the player, with no network. The microphone is open only while the button is held.
 * Off by default (Settings > Voice > Voice Search); then the hold is Stop, as before.
 */
object VoiceSearch {
    private const val TAG = "VoiceSearch"
    /** After the app starts, the model loads when the first screen is ready (the load keeps a core busy for ~8 s). */
    private const val START_DELAY_MS = 20_000L
    private const val MAX_CHOICES = 5

    private val handler = Handler(Looper.getMainLooper())
    private val recorder = VoiceRecorder()
    @Volatile private var holding = false
    /** From the release until the result is shown or played: a new hold must wait, or two results mix. */
    private var searching = false
    private var holdScreenOn = true
    /** Counts the times the setting went off: a search from before that time gives no result. */
    private var session = 0
    private var wasPlaying = false
    private var radioWasOn = false
    private var wakeLock: PowerManager.WakeLock? = null

    /** The matcher of one library version, with the list of songs that its track numbers are for. */
    private class Index(val songs: List<SongItem>, val matcher: VoiceMatcher, val bySound: Boolean)
    private var indexTask: FutureTask<Index>? = null
    private var indexVersion = -1
    private var indexSize = -1
    private var indexBySound = false
    /** The list of close results that shows, if one does: its Back plays the paused music again. */
    private var chooserKey: Int? = null

    fun isEnabled(main: MainActivity): Boolean = Prefs.VOICE_SEARCH.get(main.prefs)

    /** True from the hold until the release: the release of Play/Pause then ends the recording. */
    val isHolding: Boolean get() = holding

    fun onAppStart(main: MainActivity) {
        handler.postDelayed({ if (isEnabled(main)) VoiceEngine.start(main) }, START_DELAY_MS)
    }

    /** The setting changed: load the model now, or free its memory. */
    fun onSettingChanged(main: MainActivity, on: Boolean) {
        if (on) {
            VoiceEngine.start(main)
            return
        }
        // Off: a recording ends with no search, and a search that runs gives no result (also when the setting goes On again before it ends)
        session++
        if (holding) {
            holding = false
            handler.removeCallbacks(holdTimeout)
            recorder.stop()
            releaseWakeLock()
            resume()
        }
        VoiceEngine.stop()
    }

    /**
     * Play/Pause is held. False when Voice Search is off (the hold then does Stop). [screenOn] false: no screen
     * shows, so a result plays at once and a notice has no use.
     */
    fun holdStart(main: MainActivity, screenOn: Boolean = true): Boolean {
        if (!isEnabled(main)) return false
        if (holding || searching) return true
        when (val state = VoiceEngine.state) {
            VoiceEngine.State.READY -> {}
            VoiceEngine.State.LOADING -> {
                Notice.show(main, main.t("Voice Search is getting ready..."))
                return true
            }
            else -> {
                // Not started yet, stopped by Android, or the files are new: try again. The state before the
                // try tells what to show (the try sets it to "loading" at once).
                VoiceEngine.start(main)
                Notice.show(main, main.t(if (state == VoiceEngine.State.MISSING) "Download the speech model in Settings > Voice." else "Voice Search is getting ready..."))
                return true
            }
        }
        // The music or the radio must not be in the recording (the speaker is next to the microphone)
        // A hold on the list of the last search takes the place of that list, and keeps what it has to play again
        val key = chooserKey
        chooserKey = null
        val overChooser = key != null && NavigationManager.getInstance().currentState == ActionScreens.route(key)
        if (key != null && overChooser) ActionScreens.close(key)
        val player = AudioPlayerManager.getInstance()
        val playing = try { player.isPlaying() } catch (_: Throwable) { false }
        if (playing) player.pauseMusic()
        wasPlaying = playing || (overChooser && wasPlaying)
        val radioOn = try { FmRadioManager.getInstance()?.isPowerUp == true } catch (_: Throwable) { false }
        if (radioOn) AudioSources.app.pauseRadio()
        radioWasOn = radioOn || (overChooser && radioWasOn)
        if (!recorder.start()) {
            Notice.show(main, main.t("No microphone."))
            resume()
            return true
        }
        holding = true
        holdScreenOn = screenOn
        acquireWakeLock(main)
        // A release that never comes (the key went to another screen or app) must not keep the microphone open
        handler.postDelayed(holdTimeout, VoiceRecorder.MAX_SAMPLES * 1000L / VoiceRecorder.RATE + 500L)
        // The index of the library is made while the user speaks (the first time, and after a library change)
        prepareIndex()
        main.clickFeedback()
        if (screenOn) Notice.show(main, main.t("Listening..."), long = true)
        return true
    }

    private val holdTimeout = Runnable { MainActivity.instance?.let { holdEnd(it, holdScreenOn) } }

    private var screenOffDown = false
    private var screenOffHeld = false

    /** A Play/Pause press that started with the screen off waits for its release. */
    val hasScreenOffPress: Boolean get() = screenOffDown

    /**
     * Play/Pause is released on a screen (the key came to the activity): ends the recording. Also ends a press
     * that started with the screen off, when the screen came on before the release: a short one plays or pauses
     * here, because the key handling of the screen did not see its start. True for such a press: it is complete,
     * and the screen must not get its release.
     */
    fun onPlayPauseUp(main: MainActivity, screenOn: Boolean, canceled: Boolean = false): Boolean {
        val fromScreenOff = screenOffDown
        if (fromScreenOff) {
            screenOffDown = false
            handler.removeCallbacks(screenOffHold)
            if (!screenOffHeld && !canceled) AudioSources.app.playPauseKey()
        }
        if (holding) holdEnd(main, screenOn)
        return fromScreenOff
    }
    private val screenOffHold = Runnable {
        val main = MainActivity.instance
        if (screenOffDown && main != null) {
            screenOffHeld = true
            holdStart(main, screenOn = false)
        }
    }

    /**
     * The Y2's own Play/Pause with the screen off. These keys come as a broadcast with no key repeats, so the hold
     * is timed here: held for the long-press time = Voice Search (the vibration of the button tells that it
     * listens), released before it = play or pause.
     */
    fun onScreenOffPlayPause(main: MainActivity, event: KeyEvent) {
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (event.repeatCount != 0 || screenOffDown) return
            screenOffDown = true
            screenOffHeld = false
            // The player must stay awake until the hold time is over
            acquireWakeLock(main, 3_000L)
            handler.postDelayed(screenOffHold, ViewConfiguration.getLongPressTimeout().toLong())
        } else if (event.action == KeyEvent.ACTION_UP && screenOffDown) {
            screenOffDown = false
            handler.removeCallbacks(screenOffHold)
            if (screenOffHeld) holdEnd(main, screenOn = false)
            else if (!event.isCanceled) AudioSources.app.playPauseKey()
        }
    }

    /** Play/Pause is released: recognise the recording and act on it. */
    fun holdEnd(main: MainActivity, screenOn: Boolean = true) {
        if (!holding) return
        holding = false
        searching = true
        handler.removeCallbacks(holdTimeout)
        val samples = recorder.stop()
        if (screenOn) Notice.show(main, main.t("Searching..."), long = true)
        val index = prepareIndex()
        val mine = session
        Thread({
            val result = try { search(main, samples, index.get()) } catch (t: Throwable) { Log.w(TAG, "search: $t"); null }
            handler.post {
                try { act(main, result, screenOn, mine) } finally { searching = false; releaseWakeLock() }
            }
        }, "VoiceSearch").start()
    }

    /** [heard] is the text for the user: null when the model writes sounds, which nobody can read. */
    private class Result(val heard: String?, val decision: VoiceMatcher.Decision, val songs: List<SongItem>, val bySound: Boolean = false)

    private fun search(main: MainActivity, samples: ShortArray, index: Index): Result? {
        val t0 = System.currentTimeMillis()
        val speech = VoiceRecorder.trim(samples)
        if (speech.isEmpty()) {
            Log.i(TAG, "no speech in ${samples.size} samples")
            return Result("", VoiceMatcher.Decision.None, emptyList())
        }
        val wav = File(main.cacheDir, "voice-search.wav")
        VoiceRecorder.writeWav(wav, speech)
        val heard = VoiceEngine.recognize(wav) ?: return null
        // The model changed during the recording: the index is for the other one
        if (heard.model.bySound != index.bySound) return null
        val t1 = System.currentTimeMillis()
        val hits = index.matcher.search(heard.text, MAX_CHOICES)
        val decision = VoiceMatcher.decide(hits, index.bySound)
        Log.i(TAG, "heard \"${heard.text}\" (${speech.size * 1000L / VoiceRecorder.RATE} ms of speech, model ${t1 - t0} ms, match ${System.currentTimeMillis() - t1} ms): " +
            hits.joinToString(" | ") { "${it.kind} ${it.label} ${it.score}" })
        return Result(if (heard.model.bySound && heard.text.isNotEmpty()) null else heard.text, decision, index.songs, index.bySound)
    }

    /**
     * The index of the library as it is now, made on a background thread. Call it on the main thread: the library
     * changes there (a scan empties and fills it in one step), so the copy that the index is made from is whole.
     * A new index is made for each library version, and for a model that writes sounds in place of words. The track numbers of its results are positions in its own
     * list of songs, not in the library of a later time.
     */
    private fun prepareIndex(): FutureTask<Index> {
        val version = MainActivity.musicLibraryVersion
        val bySound = VoiceEngine.model?.bySound ?: indexBySound
        val songs = synchronized(MainActivity.customLibrary) {
            indexTask?.let { if (indexVersion == version && indexSize == MainActivity.customLibrary.size && indexBySound == bySound) return it }
            ArrayList(MainActivity.customLibrary)
        }
        val task = FutureTask {
            val t0 = System.currentTimeMillis()
            val made = Index(songs, VoiceMatcher(songs.map { VoiceMatcher.Track(it.artist, it.title, it.getArtists()) }, bySound), bySound)
            Log.i(TAG, "index of ${songs.size} songs in ${System.currentTimeMillis() - t0} ms")
            made
        }
        indexTask = task
        indexVersion = version
        indexSize = songs.size
        indexBySound = bySound
        Thread(task, "VoiceIndex").start()
        return task
    }

    private fun act(main: MainActivity, result: Result?, screenOn: Boolean, mine: Int) {
        if (mine != session || !isEnabled(main)) {
            // The setting went off during the search: no result, and the recogniser stays off
            resume()
            return
        }
        if (usbShare(main)) return
        if (result == null) {
            Notice.show(main, main.t("Voice Search is getting ready..."))
            VoiceEngine.start(main)
            resume()
            return
        }
        when (val d = result.decision) {
            is VoiceMatcher.Decision.Play -> play(main, result.songs, d.hit, d.hit.tracks.first())
            is VoiceMatcher.Decision.Choose -> {
                if (screenOn) {
                    choose(main, result, d.hits)
                } else {
                    // With the screen off nobody can choose: the best one plays when it is good enough
                    val hit = VoiceMatcher.blindChoice(d.hits, result.bySound)
                    if (hit != null) play(main, result.songs, hit, hit.tracks.first()) else resume()
                }
            }
            else -> {
                if (screenOn) {
                    Notice.show(main, when {
                        result.heard == null -> main.t("No match.")
                        result.heard.isEmpty() -> main.t("Nothing heard.")
                        else -> main.t("No match.") + " \"" + result.heard + "\""
                    }, long = true)
                }
                resume()
            }
        }
    }

    /** A list of the close results: each track on its own row, an artist as one row for all the artist's songs. */
    private fun choose(main: MainActivity, result: Result, hits: List<VoiceMatcher.Hit>) {
        val rows = ArrayList<ActionScreens.Action>()
        val shown = HashSet<Int>()
        for (hit in hits) {
            if (rows.size >= MAX_CHOICES) break
            if (hit.kind == VoiceMatcher.Kind.ARTIST) {
                rows.add(ActionScreens.Action(hit.label, key = "artist:${hit.label}") { play(main, result.songs, hit, hit.tracks.first()) })
                continue
            }
            for (track in hit.tracks) {
                if (rows.size >= MAX_CHOICES || !shown.add(track)) continue
                val song = result.songs[track]
                rows.add(ActionScreens.Action("${song.artist} – ${song.title}", key = "track:$track") { play(main, result.songs, hit, track) })
            }
        }
        chooserKey = ActionScreens.open(ActionScreens.Spec(result.heard?.let { "\"$it\"" } ?: main.t("Voice Search"), actions = rows, onCancel = { resume() }))
    }

    /**
     * Plays [track]. The queue: for an artist all the artist's songs, for a track the songs of its artist from that
     * track on, so the music continues after it.
     */
    private fun play(main: MainActivity, songs: List<SongItem>, hit: VoiceMatcher.Hit, track: Int) {
        // Also for a row of the list: a share can start while the list shows
        if (usbShare(main)) return
        val queue: List<Int> = if (hit.kind == VoiceMatcher.Kind.ARTIST) hit.tracks else {
            val artist = songs[track].artist
            songs.indices.filter { songs[it].artist == artist }
        }
        val files = queue.map { songs[it].file }
        val index = queue.indexOf(track).coerceAtLeast(0)
        wasPlaying = false
        radioWasOn = false
        AudioPlayerManager.getInstance().playTrackList(files, index)
        main.changeScreen(MainActivity.STATE_PLAYER)
    }

    /**
     * True during a USB share (also while it starts or ends): the storage is with the computer, so nothing must
     * open a file on it. Nothing plays, and the paused music stays paused.
     */
    private fun usbShare(main: MainActivity): Boolean {
        val usb = main.usbStorageManager
        if (!usb.usbStorageBusy && !usb.isStorageOverlayActive) return false
        wasPlaying = false
        radioWasOn = false
        return true
    }

    /** Nothing was played: the music that the hold paused plays again. */
    private fun resume() {
        if (radioWasOn) {
            radioWasOn = false
            // Paused radio has the Play/Pause button: it plays again as with a press
            try { if (AudioSources.app.isRadioPaused) AudioSources.app.playPauseKey() } catch (_: Throwable) {}
        }
        if (!wasPlaying) return
        wasPlaying = false
        val player = AudioPlayerManager.getInstance()
        try { if (!player.isPlaying()) player.playOrPauseMusic() } catch (_: Throwable) {}
    }

    /** With the screen off and no music, the player can sleep before the model answers. */
    private fun acquireWakeLock(context: Context, ms: Long = 40_000L) {
        try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            val lock = wakeLock ?: pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Classy:VoiceSearch").also { it.setReferenceCounted(false); wakeLock = it }
            lock.acquire(ms)
        } catch (t: Throwable) {
            Log.w(TAG, "wake lock: $t")
        }
    }

    private fun releaseWakeLock() {
        try { if (wakeLock?.isHeld == true) wakeLock?.release() } catch (_: Throwable) {}
    }
}
