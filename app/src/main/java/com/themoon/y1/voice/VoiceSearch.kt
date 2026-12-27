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
import com.themoon.y1.StoragePaths
import com.themoon.y1.controllers.coverflow.AudiobookSeriesIndex
import com.themoon.y1.controllers.playlists.PlaylistPaths
import com.themoon.y1.controllers.settings.ActionScreens
import com.themoon.y1.managers.AudioPlayerManager
import com.themoon.y1.managers.AudioSources
import com.themoon.y1.managers.FmRadioManager
import com.themoon.y1.models.AlbumKey
import com.themoon.y1.models.AlbumTrackOrder
import com.themoon.y1.models.SongItem
import com.themoon.y1.navigation.NavigationManager
import com.themoon.y1.navigation.ScreenState
import com.themoon.y1.views.Notice
import java.io.File
import java.util.concurrent.FutureTask

/**
 * Voice Search: hold Play/Pause, say an artist and a title ("Arctic Monkeys 505"), release: the track plays.
 * Settings > Voice Search > Search In tells what it finds: artists, albums, songs, playlists, audiobooks and books.
 * All of it runs on the player, with no network. The microphone is open only while the button is held.
 * Off by default (Settings > Voice Search); then the hold is Stop, as before.
 */
object VoiceSearch {
    private const val TAG = "VoiceSearch"
    /** After the app starts, the model loads when the first screen is ready (the load keeps a core busy for ~8 s). */
    private const val START_DELAY_MS = 20_000L
    private const val MAX_CHOICES = 5
    /** After a library change, the index waits for the other work of the change. */
    private const val INDEX_DELAY_MS = 3_000L
    /** In the app's files: the names that are already read ([VoiceNames]). */
    private const val NAMES_FILE = "voice-names.tsv"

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

    /** The matcher of one library version, with the lists of songs and of other things that its numbers are for. */
    private class Index(val songs: List<SongItem>, val targets: List<VoiceTarget>, val matcher: VoiceMatcher, val bySound: Boolean, val complete: Boolean)

    /** All that an index is made from: another value needs a new index. */
    private data class IndexKey(
        val version: Int, val size: Int, val bySound: Boolean, val albumsByArtist: Boolean, val searchIn: List<Boolean>,
        val audiobooks: Int, val playlists: List<File>, val books: Int, val readings: String
    )
    private var indexTask: FutureTask<Index>? = null
    private var indexKey: IndexKey? = null
    /** The model can load now (see [START_DELAY_MS]): before that, no index is made in the background. */
    private var started = false
    /** The list of close results that shows, if one does: its Back plays the paused music again. */
    private var chooserKey: Int? = null

    fun isEnabled(main: MainActivity): Boolean = Prefs.VOICE_SEARCH.get(main.prefs)

    /** True from the hold until the release: the release of Play/Pause then ends the recording. */
    val isHolding: Boolean get() = holding

    fun onAppStart(main: MainActivity) {
        handler.postDelayed({
            started = true
            if (isEnabled(main)) VoiceEngine.start(main)
            onLibraryChanged(main)
        }, START_DELAY_MS)
    }

    /** The library or Search In changed: the index is made now, so the next search does not wait for it. */
    fun onLibraryChanged(main: MainActivity) {
        handler.removeCallbacks(makeIndex)
        if (started && isEnabled(main)) handler.postDelayed(makeIndex, INDEX_DELAY_MS)
    }

    private val makeIndex = Runnable {
        val main = MainActivity.instance ?: return@Runnable
        val usb = main.usbStorageManager
        if (!isEnabled(main) || usb.usbStorageBusy || usb.isStorageOverlayActive) return@Runnable
        // With no model there is nothing to search with
        if ((VoiceEngine.model ?: VoiceEngine.active(main)) != null) prepareIndex(main)
    }

    /** The setting changed: load the model now, or free its memory. */
    fun onSettingChanged(main: MainActivity, on: Boolean) {
        if (on) {
            VoiceEngine.start(main)
            onLibraryChanged(main)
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

    /** Another model is selected: it takes the place of the loaded one. A search that runs gives no result. */
    fun onModelChanged(main: MainActivity) {
        if (!isEnabled(main)) return
        session++
        VoiceEngine.stop()
        VoiceEngine.start(main)
        onLibraryChanged(main)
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
                Notice.show(main, main.t(if (state == VoiceEngine.State.MISSING) "Download the speech model in Settings > Voice Search." else "Voice Search is getting ready..."))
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
        prepareIndex(main)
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
        val index = prepareIndex(main)
        val mine = session
        Thread({
            val result = try { search(main, samples, index.get(), screenOn) } catch (t: Throwable) { Log.w(TAG, "search: $t"); null }
            handler.post {
                try { act(main, result, screenOn, mine) } finally { searching = false; releaseWakeLock() }
            }
        }, "VoiceSearch").start()
    }

    /** [heard] is the text for the user: null when the model writes sounds, which nobody can read. */
    private class Result(val heard: String?, val decision: VoiceMatcher.Decision, val index: Index)

    private fun search(main: MainActivity, samples: ShortArray, index: Index, screenOn: Boolean): Result? {
        val t0 = System.currentTimeMillis()
        val speech = VoiceRecorder.trim(samples)
        if (speech.isEmpty()) {
            Log.i(TAG, "no speech in ${samples.size} samples")
            return Result("", VoiceMatcher.Decision.None, index)
        }
        val wav = File(main.cacheDir, "voice-search.wav")
        VoiceRecorder.writeWav(wav, speech)
        val heard = VoiceEngine.recognize(wav) ?: return null
        // The model changed during the recording: the index is for the other one
        if (heard.bySound != index.bySound) return null
        val t1 = System.currentTimeMillis()
        // With the screen off, opening a book has no use
        val hits = index.matcher.search(heard.text, MAX_CHOICES, books = screenOn)
        val decision = VoiceMatcher.decide(hits, index.bySound)
        Log.i(TAG, "heard \"${heard.text}\" (${speech.size * 1000L / VoiceRecorder.RATE} ms of speech, model ${t1 - t0} ms, match ${System.currentTimeMillis() - t1} ms): " +
            hits.joinToString(" | ") { "${it.kind} ${it.label} ${it.score}" })
        return Result(if (heard.bySound && heard.text.isNotEmpty()) null else heard.text, decision, index)
    }

    /**
     * The index of the library as it is now, made on a background thread. Call it on the main thread: the library
     * changes there (a scan empties and fills it in one step), so the copy that the index is made from is whole.
     * A new index is made when something that it is made from changed ([IndexKey]). The track numbers of its results
     * are positions in its own list of songs, not in the library of a later time.
     */
    private fun prepareIndex(main: MainActivity): FutureTask<Index> {
        val prefs = main.prefs
        val bySound = (VoiceEngine.model ?: VoiceEngine.active(main))?.bySound ?: indexKey?.bySound ?: false
        val artists = Prefs.VOICE_IN_ARTISTS.get(prefs)
        val songs = Prefs.VOICE_IN_SONGS.get(prefs)
        val albums = Prefs.VOICE_IN_ALBUMS.get(prefs)
        val audiobooks = Prefs.VOICE_IN_AUDIOBOOKS.get(prefs)
        val playlists = if (Prefs.VOICE_IN_PLAYLISTS.get(prefs)) PlaylistPaths.playlistsIn(StoragePaths.getPlaylistsDirs()) else emptyList()
        val bookList = if (Prefs.VOICE_IN_BOOKS.get(prefs)) main.booksControllerOrNull() else null
        // The first time, this search does not have the books yet: the next one has them
        bookList?.scanIfNeeded()
        val byArtist = AlbumKey.byArtist
        val key = IndexKey(
            MainActivity.musicLibraryVersion, MainActivity.customLibrary.size, bySound, byArtist, listOf(artists, songs, albums, audiobooks, bookList != null),
            if (audiobooks) MainActivity.audiobookLibraryVersion else 0, playlists, bookList?.booksVersion ?: 0,
            if (bySound) VoiceReadings.stamp(main.filesDir) else ""
        )
        indexTask?.let { if (indexKey == key && (!it.isDone || runCatching { it.get().complete }.getOrDefault(false))) return it }
        val library = synchronized(MainActivity.customLibrary) { ArrayList(MainActivity.customLibrary) }
        val spoken = if (audiobooks) synchronized(MainActivity.audiobookLibrary) { ArrayList(MainActivity.audiobookLibrary) } else emptyList<SongItem>()
        val trackNumbers = if (albums) HashMap(MainActivity.trackNumberMap) else emptyMap<String, Int>()
        val books = bookList?.books.orEmpty()
        val labels = PlaylistPaths.labels(playlists) { main.t(if (StoragePaths.isOnSecondary(it)) "MicroSD Card" else "Internal Storage") }
        val app = main.applicationContext
        val task = FutureTask {
            val t0 = System.currentTimeMillis()
            val targets = ArrayList<VoiceTarget>()
            if (albums) targets += VoiceTargets.albums(library, byArtist, AlbumTrackOrder.songs(trackNumbers), songsToo = songs)
            targets += VoiceTargets.playlists(playlists, labels)
            targets += VoiceTargets.audiobooks(spoken) { AudiobookSeriesIndex.orderedFiles(it, VoiceTargets.commonFolder(it)) }
            targets += books.map { VoiceTarget(VoiceMatcher.Item(VoiceMatcher.Kind.BOOK, it.title, it.author), listOf(it.file)) }
            val file = File(app.filesDir, NAMES_FILE)
            val opened = if (bySound) openReadings(app) else null
            val dictionaries = opened?.takeIf { it.stamp == key.readings }?.dictionaries
            val names = if (bySound) VoiceNames(true, loadNames(app, file, key.readings), dictionaries.orEmpty()) else VoiceNames()
            val tracks = library.map { VoiceMatcher.Track(it.artist, it.title, it.getArtists()) }
            val made = Index(library, targets, VoiceMatcher(tracks, bySound, targets.map { it.item }, artists, songs, names), bySound, !bySound || dictionaries != null)
            Log.i(TAG, "index of ${library.size} songs and ${targets.size} others in ${System.currentTimeMillis() - t0} ms, ${names.newNames} new names")
            // With dictionaries that did not open or changed during indexing, the names are not saved under this stamp
            if (dictionaries != null && names.newNames > 0) synchronized(NAMES_FILE) {
                if (VoiceReadings.stamp(app.filesDir) == key.readings) {
                    try { names.save(file, namesStamp(app, key.readings)) } catch (t: Throwable) { Log.w(TAG, "names: $t") }
                }
            }
            made
        }
        indexTask = task
        indexKey = key
        Thread(task, "VoiceIndex").start()
        return task
    }

    /** The dictionaries on the player with their stamp, or null when one does not open. */
    private fun openReadings(context: Context): VoiceReadings.Companion.Opened? =
        try { VoiceReadings.open(context.filesDir) } catch (t: Throwable) { Log.w(TAG, "name readings: $t"); null }

    private fun loadNames(context: Context, file: File, readings: String): Map<String, VoiceNames.Name> = synchronized(NAMES_FILE) {
        try { VoiceNames.load(file, namesStamp(context, readings)) } catch (t: Throwable) { Log.w(TAG, "names: $t"); emptyMap() }
    }

    /** Another build of the app, or other dictionaries ([readings]), can read a name in another way: the saved names are for these only. */
    private fun namesStamp(context: Context, readings: String): String = context.packageManager.getPackageInfo(context.packageName, 0).let { "${it.versionCode} ${it.lastUpdateTime} $readings" }

    private fun act(main: MainActivity, result: Result?, screenOn: Boolean, mine: Int) {
        if (mine != session || !isEnabled(main)) {
            // The setting went off, or another model was selected, during the search: no result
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
            is VoiceMatcher.Decision.Play -> play(main, result.index, d.hit)
            is VoiceMatcher.Decision.Choose -> {
                if (screenOn) {
                    choose(main, result, d.hits)
                } else {
                    // With the screen off nobody can choose: the best one plays when it is good enough
                    val hit = VoiceMatcher.blindChoice(d.hits, result.index.bySound)
                    if (hit != null) play(main, result.index, hit) else resume()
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

    /** A list of the close results: each track on its own row, and one row for an artist, an album and each other result. */
    private fun choose(main: MainActivity, result: Result, hits: List<VoiceMatcher.Hit>) {
        val rows = ArrayList<ActionScreens.Action>()
        val shown = HashSet<Int>()
        for (hit in hits) {
            if (rows.size >= MAX_CHOICES) break
            if (hit.kind == VoiceMatcher.Kind.ARTIST) {
                rows.add(ActionScreens.Action(hit.label, key = "artist:${hit.label}") { play(main, result.index, hit) })
                continue
            }
            if (hit.item >= 0) {
                // The kind at the right: a song and its album can have the same name
                rows.add(ActionScreens.Action(hit.label, value = main.t(kindName(hit.kind)), key = "item:${hit.item}") { play(main, result.index, hit) })
                continue
            }
            for (track in hit.tracks) {
                if (rows.size >= MAX_CHOICES || !shown.add(track)) continue
                val song = result.index.songs[track]
                rows.add(ActionScreens.Action("${song.artist} – ${song.title}", key = "track:$track") { play(main, result.index, hit, track) })
            }
        }
        chooserKey = ActionScreens.open(ActionScreens.Spec(result.heard?.let { "\"$it\"" } ?: main.t("Voice Search"), actions = rows, onCancel = { resume() }))
    }

    private fun kindName(kind: VoiceMatcher.Kind): String = when (kind) {
        VoiceMatcher.Kind.ALBUM -> "Album"
        VoiceMatcher.Kind.PLAYLIST -> "Playlist"
        VoiceMatcher.Kind.AUDIOBOOK -> "Audiobook"
        VoiceMatcher.Kind.BOOK -> "Book"
        else -> ""
    }

    /**
     * Plays [hit], or its song [track]. The queue: for an artist all the artist's songs, for a track its album or the
     * songs of its artist (Song Queue), from that track on. An album and a playlist play from their first song, an
     * audiobook from its saved place. A book opens.
     */
    private fun play(main: MainActivity, index: Index, hit: VoiceMatcher.Hit, track: Int = hit.tracks.firstOrNull() ?: -1) {
        // Also for a row of the list: a share can start while the list shows
        if (usbShare(main)) return
        if (hit.item >= 0) {
            val files = index.targets[hit.item].files
            when (hit.kind) {
                VoiceMatcher.Kind.BOOK -> {
                    if (files[0].isFile) main.changeScreen(ScreenState.BookReader(files[0]))
                    else Notice.show(main, String.format(main.t("Could not open %s"), files[0].name))
                    // To read does not stop the music
                    resume()
                }
                VoiceMatcher.Kind.AUDIOBOOK -> playAudiobook(main, files)
                VoiceMatcher.Kind.PLAYLIST -> playFiles(main, main.playlistController.parseM3uFile(files[0]).map { it.file })
                else -> playFiles(main, files)
            }
            return
        }
        val songs = index.songs
        val queue: List<Int> = if (hit.kind == VoiceMatcher.Kind.ARTIST) hit.tracks else {
            VoiceTargets.songQueue(songs, track, Prefs.VOICE_SONG_IN_ALBUM.get(main.prefs), AlbumKey.byArtist, AlbumTrackOrder.songs(MainActivity.trackNumberMap))
        }
        playFiles(main, queue.map { songs[it].file }, queue.indexOf(track).coerceAtLeast(0))
    }

    private fun playFiles(main: MainActivity, files: List<File>, index: Int = 0) {
        if (files.isEmpty()) {
            Notice.show(main, main.t("No Songs"))
            resume()
            return
        }
        wasPlaying = false
        radioWasOn = false
        // Else the music is saved as the audiobook that played last
        main.isAudiobookLibraryMode = false
        AudioPlayerManager.getInstance().playTrackList(files, index)
        main.changeScreen(MainActivity.STATE_PLAYER)
    }

    /** From the chapter and the place where this book was left, as in Audiobook Cover Flow: the bookmark of the book, of its series, then the last one. */
    private fun playAudiobook(main: MainActivity, files: List<File>) {
        val library = synchronized(MainActivity.audiobookLibrary) { ArrayList(MainActivity.audiobookLibrary) }
        val series = AudiobookSeriesIndex.seriesFolderForFile(library, StoragePaths.getAudiobooksDirs(), files[0])
        val saved = listOf(
            VoiceTargets.commonFolder(files)?.let { main.prefs.getString("audiobook_last_in_${it.absolutePath}", null) },
            series?.let { main.prefs.getString("audiobook_series_last_book_${it.absolutePath}", null) },
            main.prefs.getString("last_played_audiobook_path", null)
        )
        val index = saved.map { path -> files.indexOfFirst { it.absolutePath == path } }.firstOrNull { it >= 0 } ?: 0
        wasPlaying = false
        radioWasOn = false
        main.isAudiobookLibraryMode = true
        AudioPlayerManager.getInstance().playTrackListWithOffset(files, index, main.prefs.getInt("book_pos_${files[index].absolutePath}", 0))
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
