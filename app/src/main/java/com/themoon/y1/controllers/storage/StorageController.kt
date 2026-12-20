package com.themoon.y1.controllers.storage

import android.app.Activity
import android.os.Build
import android.os.StatFs
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import com.themoon.y1.R
import com.themoon.y1.StoragePaths
import com.themoon.y1.ThemeManager
import com.themoon.y1.controllers.ScreenController
import com.themoon.y1.models.AlbumKey
import com.themoon.y1.models.SongItem
import com.themoon.y1.navigation.ScreenState
import com.themoon.y1.navigation.WheelKind
import com.themoon.y1.views.AboutPagesView
import java.io.File
import java.util.HashSet

/**
 * Controller for Settings → About → Library & Storage: the About pages of the iPod classic ([AboutPagesView]).
 * The centre button shows the next page; the wheel goes to the next page or back.
 */
class StorageController(
    private val activity: Activity,
    override val rootView: ViewGroup,
    private val songsProvider: () -> List<SongItem>,
    private val videosProvider: () -> List<File>,
    private val clickFeedback: () -> Unit,
    private val localize: (String) -> String
) : ScreenController {

    private val layoutStorage: View = rootView.findViewById(R.id.layout_storage_mode)
    private val pages: AboutPagesView = rootView.findViewById(R.id.view_about_pages)

    private var page = AboutPages.CAPACITY

    /** The folder sizes of the last measure (the measure takes some seconds on a full card). */
    private var measured: Measured? = null
    private var isShown = false
    private var isMeasuring = false

    private class Measured(val audio: Long, val video: Long, val photos: Long, val photoFiles: Int, val podcastFiles: Int)

    override fun onEnter(state: ScreenState) {
        isShown = true
        page = AboutPages.CAPACITY
        show()
        measure()
    }

    override fun onExit() {
        isShown = false
        layoutStorage.visibility = View.GONE
    }

    override fun onLibraryLoaded() = show()

    override fun onThemeChanged() = show()

    override fun wheelKind(): WheelKind = WheelKind.VALUE

    override fun onWheel(delta: Int, event: KeyEvent): Boolean {
        showPage(AboutPages.stepped(page, delta))
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_LEFT -> { showPage(AboutPages.stepped(page, -1)); true }
        KeyEvent.KEYCODE_DPAD_RIGHT -> { showPage(AboutPages.stepped(page, 1)); true }
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> true
        else -> false
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
            if (!event.isCanceled) showPage(AboutPages.next(page))
            true
        }
        else -> false
    }

    private fun showPage(target: Int) {
        if (target == page) return
        page = target
        clickFeedback()
        show()
    }

    private fun show() {
        layoutStorage.setBackgroundColor(ThemeManager.getOverlayBackgroundColor())
        pages.show(content(), page)
    }

    /** Measures the media folders on a thread of its own, then shows the pages again. */
    private fun measure() {
        if (isMeasuring) return
        isMeasuring = true
        Thread({
            val result = try {
                val podcasts = AboutPages.measure(listOf(StoragePaths.getPodcastsDir()), AboutPages.AUDIO_EXTENSIONS)
                val audio = AboutPages.measure(StoragePaths.getMusicDirs() + StoragePaths.getAudiobooksDirs() + StoragePaths.getPodcastsDir())
                val video = AboutPages.measure(StoragePaths.getVideosDirs())
                val photos = AboutPages.measure(StoragePaths.getPhotosDirs(), AboutPages.PHOTO_EXTENSIONS)
                Measured(audio.bytes, video.bytes, photos.bytes, photos.files, podcasts.files)
            } catch (_: Exception) {
                null
            }
            activity.runOnUiThread {
                isMeasuring = false
                if (result != null) measured = result
                if (isShown) show()
            }
        }, "about-measure").start()
    }

    private fun content(): AboutPagesView.Content {
        var capacity = 0L
        var free = 0L
        var card: String? = null
        try {
            val stat = StatFs(StoragePaths.getPrimaryRoot().absolutePath)
            capacity += stat.blockCount.toLong() * stat.blockSize
            free += stat.availableBlocks.toLong() * stat.blockSize
        } catch (_: Exception) {}
        if (StoragePaths.hasSecondaryStorage()) try {
            val stat = StatFs(StoragePaths.SECONDARY_PATH)
            val size = stat.blockCount.toLong() * stat.blockSize
            capacity += size
            free += stat.availableBlocks.toLong() * stat.blockSize
            card = AboutPages.formatSize(size)
        } catch (_: Exception) {}

        val m = measured
        val use = StorageUse(capacity, free, m?.audio ?: 0, m?.video ?: 0, m?.photos ?: 0)
        val legend = listOf(
            AboutPagesView.Part(localize("Audio"), AboutPagesView.AUDIO, use.audio),
            AboutPagesView.Part(localize("Video"), AboutPagesView.VIDEO, use.video),
            AboutPagesView.Part(localize("Photos"), AboutPagesView.PHOTOS, use.photos),
            AboutPagesView.Part(localize("Other"), AboutPagesView.OTHER, use.other)
        )

        val songs = songsProvider()
        val albums = HashSet<String>()
        val artists = HashSet<String>()
        for (song in songs) {
            if (song.album.isNotBlank()) albums.add(AlbumKey.of(song))
            if (song.albumArtist.isNotBlank()) artists.add(song.albumArtist)
        }
        val notYet = "–"
        return AboutPagesView.Content(
            name = "Classy",
            used = String.format(localize("%s Used"), AboutPages.formatSize(use.used)),
            free = String.format(localize("%s Free"), AboutPages.formatSize(use.free)),
            capacity = capacity, usedBytes = use.used, parts = if (m != null) legend else null, legend = legend,
            counts = listOf(
                localize("Songs") to songs.size.toString(),
                localize("Albums") to albums.size.toString(),
                localize("Artists") to artists.size.toString(),
                localize("Videos") to videosProvider().size.toString(),
                localize("Photos") to (m?.photoFiles?.toString() ?: notYet),
                localize("Podcasts") to (m?.podcastFiles?.toString() ?: notYet)
            ),
            info = listOf(
                localize("Model") to Build.MODEL,
                localize("Software Version") to versionName(),
                localize("SD Card") to (card ?: localize("Not Inserted"))
            )
        )
    }

    private fun versionName(): String = try {
        (activity.packageManager.getPackageInfo(activity.packageName, 0).versionName ?: "").removePrefix("v")
    } catch (_: Exception) {
        ""
    }
}
