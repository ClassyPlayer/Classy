package com.themoon.y1.controllers.webradio

import android.app.Activity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ListView
import com.themoon.y1.MainActivity
import com.themoon.y1.StoragePaths
import com.themoon.y1.controllers.ScreenController
import com.themoon.y1.controllers.playlists.PlaylistPaths
import com.themoon.y1.lists.ListScreen
import com.themoon.y1.lists.ListSpec
import com.themoon.y1.lists.RowLook
import com.themoon.y1.lists.RowSpec
import com.themoon.y1.managers.AudioPlayerManager
import com.themoon.y1.navigation.ScreenState
import java.io.File

/** A web radio station of an M3U file in the Radio folder. */
data class WebRadioStation(val name: String, val url: String)

object WebRadioStations {

    fun dir(): File = File(StoragePaths.getPrimaryRoot(), "Radio")

    /** The stations of all .m3u/.m3u8 files of the Radio folder, A to Z. */
    fun load(): List<WebRadioStation> {
        val dir = dir()
        if (!dir.exists()) dir.mkdirs()
        val stations = ArrayList<WebRadioStation>()
        for (f in PlaylistPaths.playlistsIn(listOf(dir))) {
            try {
                stations += parse(f.readText(Charsets.UTF_8))
            } catch (_: Exception) {}
        }
        return stations.sortedBy { it.name.lowercase() }
    }

    /** "#EXTINF:-1,Name" names the web address on the next line; a bare address is named by its host. Files and comments are skipped. */
    fun parse(text: String): List<WebRadioStation> {
        val out = ArrayList<WebRadioStation>()
        var name: String? = null
        for (raw in text.lines()) {
            val line = raw.trim().removePrefix("\uFEFF")
            if (line.startsWith("#EXTINF", ignoreCase = true)) {
                name = line.substringAfter(',', "").trim().ifEmpty { null }
            } else if (line.startsWith("http://", ignoreCase = true) || line.startsWith("https://", ignoreCase = true)) {
                out += WebRadioStation(name ?: line.substringAfter("://").substringBefore('/'), line)
                name = null
            }
        }
        return out
    }
}

/** The Web Radio list: one row for each station; the centre button plays it as a stream. */
class WebRadioController(
    private val activity: Activity,
    override val rootView: ViewGroup,
    containerBrowserItems: LinearLayout,
    listVirtualSongs: ListView,
    private val clickFeedback: () -> Unit,
    private val localize: (String) -> String,
    private val onNavigateToPlayer: () -> Unit
) : ScreenController {

    private val screen = ListScreen(containerBrowserItems, listVirtualSongs, clickFeedback)

    override val listScreen: ListScreen get() = screen

    override fun onEnter(state: ScreenState) {
        val rows = ArrayList<RowSpec>()
        val stations = WebRadioStations.load()
        if (stations.isEmpty()) {
            rows += RowSpec("⚠️ " + localize("No stations found.") + "\n\n" +
                    localize("Put .m3u files with web addresses in the Radio folder.") + "\n" +
                    localize("Name: #EXTINF:-1,Name on the line before the address"), RowLook.INFO)
        }
        for (s in stations) {
            rows += RowSpec(s.name, onClick = {
                AudioPlayerManager.getInstance().playPodcastStream(s.url, s.name, localize("Web Radio"), 0)
                onNavigateToPlayer()
            })
        }
        screen.show(ListSpec(localize("Web Radio"), rows))
    }

    override fun onExit() {
        screen.clear()
    }

    override fun onThemeChanged() {
        onEnter(ScreenState.WebRadio)
    }
}
