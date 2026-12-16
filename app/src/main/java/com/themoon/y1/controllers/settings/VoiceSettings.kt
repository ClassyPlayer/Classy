package com.themoon.y1.controllers.settings

import android.content.Context
import com.themoon.y1.AppPrefs
import com.themoon.y1.MainActivity
import com.themoon.y1.Prefs
import com.themoon.y1.navigation.NavigationManager
import com.themoon.y1.navigation.ScreenState
import com.themoon.y1.navigation.SettingsSubMode
import com.themoon.y1.views.Notice
import com.themoon.y1.voice.VoiceEngine
import com.themoon.y1.voice.VoiceModel
import com.themoon.y1.voice.VoiceModelDownload
import com.themoon.y1.voice.VoiceSearch

/**
 * The rows of Settings → Voice Search: the Voice Search switch, and the speech model that it needs (download, progress,
 * remove). The download can end after the activity was made again, so this takes the activity of now
 * ([MainActivity.instance]) each time. All of it is for the main thread.
 */
internal object VoiceSettings {
    /** The title of the group (SettingsController): its page shows the progress. */
    const val GROUP = "Voice Search"

    /** Voice Search goes on when the download ends: the download was started from the switch. */
    private var turnOnAfter = false
    private var progressKey: Int? = null

    init {
        // The switch went on with a Voice folder: the Speech Model row changes when the copy ends
        VoiceEngine.onCopied = { MainActivity.instance?.runOnUiThread { refreshPage() } }
    }

    /** The Voice Search switch. On with no model: the question to download it; the switch goes on after the download. */
    fun setVoiceSearch(main: MainActivity, on: Boolean) {
        when {
            !on -> turnOff(main)
            VoiceEngine.installed(main) != null || VoiceEngine.storageFolder() != null -> turnOn(main)
            VoiceModelDownload.percent != null -> {
                turnOnAfter = true
                openProgress(main)
            }
            else -> askDownload(main, turnOn = true)
        }
    }

    /** The value of the Speech Model row. */
    fun modelValue(context: Context, localize: (String) -> String): String {
        val percent = VoiceModelDownload.percent
        return when {
            percent == VoiceModelDownload.CONNECTING -> localize("Downloading...")
            percent != null -> "$percent%"
            else -> localize(VoiceEngine.installed(context)?.label ?: "Not Downloaded")
        }
    }

    /** The Speech Model row: the progress, or the question to remove or to download the model. */
    fun openModel(main: MainActivity) {
        when {
            VoiceModelDownload.percent != null -> openProgress(main)
            VoiceEngine.installed(main) != null -> askRemove(main)
            else -> askDownload(main, turnOn = false)
        }
    }

    private fun turnOn(main: MainActivity) {
        Prefs.VOICE_SEARCH.set(main.prefs, true)
        VoiceSearch.onSettingChanged(main, true)
        // The label does not name the button, and the hold is no longer Stop
        Notice.show(main, main.t("Hold Play/Pause and say the artist and the title."), long = true)
    }

    private fun turnOff(main: MainActivity) {
        turnOnAfter = false
        Prefs.VOICE_SEARCH.set(main.prefs, false)
        VoiceSearch.onSettingChanged(main, false)
    }

    /** The choice of the model: each row downloads its model. */
    private fun askDownload(main: MainActivity, turnOn: Boolean) {
        ActionScreens.open(ActionScreens.Spec(
            main.t("Download"),
            listOf(main.t("Which language do you say names in? Wi-Fi is needed.")),
            // The progress takes the place of this screen. If this one closed first, the Settings list under it would
            // not have its selected row back yet when the progress opens, and Back would select the first row
            VoiceModel.values().map { model ->
                ActionScreens.Action(main.t(model.label), closes = false, value = "${model.megabytes} MB") { download(main, model, turnOn) }
            }
        ))
    }

    private fun download(main: MainActivity, model: VoiceModel, turnOn: Boolean) {
        val app = main.applicationContext
        if (!VoiceModelDownload.start(app, model, onProgress = { onProgress() }, onEnd = { onEnd(app, it) })) {
            // A cancelled download can still wait for its server
            Notice.show(main, main.t("Please wait a moment..."))
            return
        }
        turnOnAfter = turnOn
        openProgress(main, inPlace = true)
    }

    /** Back only closes the screen: the download goes on. [inPlace]: in place of the screen that shows (no entry for Back). */
    private fun openProgress(main: MainActivity, inPlace: Boolean = false) {
        val percent = VoiceModelDownload.percent ?: return
        val spec = ActionScreens.Spec(
            main.t(VoiceModelDownload.model?.label ?: "Speech Model"),
            progressInfo(main, percent),
            listOf(ActionScreens.Action(main.t("Cancel Download")) {
                turnOnAfter = false
                VoiceModelDownload.cancel()
                refreshPage()
            }),
            selectAction = false,
            progress = progressBar(percent)
        )
        progressKey = if (inPlace) {
            ActionScreens.add(spec).also { NavigationManager.getInstance().navigateTo(ActionScreens.route(it), addToBackStack = false) }
        } else ActionScreens.open(spec)
    }

    private fun progressInfo(main: MainActivity, percent: Int): List<String> {
        if (percent == VoiceModelDownload.CONNECTING) return listOf(main.t("Connecting to server..."))
        val totalMb = VoiceModelDownload.model?.megabytes ?: return emptyList()
        return listOf("$percent%   (${totalMb * percent / 100} MB / $totalMb MB)")
    }

    private fun progressBar(percent: Int): List<Int?> = listOf(percent.coerceAtLeast(0))

    private fun onProgress() {
        val main = MainActivity.instance ?: return
        val percent = VoiceModelDownload.percent ?: return
        progressKey?.let { ActionScreens.update(it, progressInfo(main, percent), progressBar(percent)) }
        refreshPage()
    }

    private fun onEnd(app: Context, result: VoiceModelDownload.Result) {
        val turnOn = turnOnAfter
        turnOnAfter = false
        val key = progressKey
        progressKey = null
        val progressShows = key != null && NavigationManager.getInstance().currentState == ActionScreens.route(key)
        key?.let { ActionScreens.close(it) }

        val main = MainActivity.instance
        if (main == null) {
            // No window now: the next start of the app loads the model
            if (result == VoiceModelDownload.Result.DONE && turnOn) Prefs.VOICE_SEARCH.set(AppPrefs.get(app), true)
            return
        }
        when (result) {
            VoiceModelDownload.Result.DONE ->
                // Already on with no model (Import Settings): the model loads now
                if (turnOn || VoiceSearch.isEnabled(main)) turnOn(main) else Notice.show(main, main.t("Speech model downloaded."))
            VoiceModelDownload.Result.CANCELLED -> {}
            VoiceModelDownload.Result.NO_WIFI -> {
                Notice.error(main, main.t("Wi-Fi connection required. Please connect."))
                // Not when the user went to another screen
                if (progressShows) main.changeScreen(MainActivity.STATE_WIFI)
            }
            VoiceModelDownload.Result.NO_SPACE -> Notice.error(main, main.t("Not enough space"))
            VoiceModelDownload.Result.FAILED -> Notice.error(main, main.t("The download did not finish. Check the Wi-Fi connection."))
        }
        refreshPage()
    }

    private fun askRemove(main: MainActivity) {
        val info = arrayListOf(main.t("Remove the speech model? Voice Search turns off."))
        if (VoiceEngine.storageFolder() != null) info += main.t("The files in the Voice folder stay on the storage.")
        // No row is selected at the start: one centre push must not remove it
        ActionScreens.open(ActionScreens.Spec(
            main.t("Speech Model"), info,
            listOf(ActionScreens.Action(main.t("Remove")) {
                turnOff(main)
                val app = main.applicationContext
                Thread({
                    VoiceEngine.removeModel(app)
                    MainActivity.instance?.runOnUiThread { refreshPage() }
                }, "VoiceModelRemove").start()
            }),
            selectAction = false
        ))
    }

    /** Settings → Voice Search shows the new values, if it is the screen that shows. */
    private fun refreshPage() {
        val nav = NavigationManager.getInstance()
        if (nav.currentState == ScreenState.Settings(SettingsSubMode.Group(GROUP))) nav.activeController?.onRefreshUI()
    }
}
