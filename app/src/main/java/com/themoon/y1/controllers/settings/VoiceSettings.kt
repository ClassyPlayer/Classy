package com.themoon.y1.controllers.settings

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.themoon.y1.AppPrefs
import com.themoon.y1.MainActivity
import com.themoon.y1.Prefs
import com.themoon.y1.StoragePaths
import com.themoon.y1.lists.Focus
import com.themoon.y1.lists.ListSpec
import com.themoon.y1.lists.RowLook
import com.themoon.y1.lists.RowSpec
import com.themoon.y1.navigation.NavigationManager
import com.themoon.y1.navigation.ScreenState
import com.themoon.y1.navigation.SettingsSubMode
import com.themoon.y1.sync.SyncLocks
import com.themoon.y1.views.Notice
import com.themoon.y1.voice.VoiceDownload
import com.themoon.y1.voice.VoiceEngine
import com.themoon.y1.voice.VoiceModel
import com.themoon.y1.voice.VoiceModelDownload
import com.themoon.y1.voice.VoiceModels
import com.themoon.y1.voice.VoiceReadings
import com.themoon.y1.voice.VoiceSearch

/**
 * The rows of Settings → Voice Search: the Voice Search switch, and the list of speech models (select, download, copy from
 * the storage, remove), and the dictionaries of Name Readings (download, remove). The models stay on the player, so a change needs no new download. The download can end after the activity was made again, so this takes the activity of now
 * ([MainActivity.instance]) each time. All of it is for the main thread.
 */
internal object VoiceSettings {
    /** The title of the group (SettingsController): its page shows the progress. */
    const val GROUP = "Voice Search"
    /** The page with the list of models. With an argument, a model that is selected there turns Voice Search on. */
    const val MODELS = "SpeechModel"
    /** The page with the list of dictionaries for names with Chinese characters. */
    const val READINGS = "NameReadings"

    private const val TAG = "VoiceSettings"
    private const val SPACE_MARGIN = 10_000_000L
    private const val MAX_LOCK_MS = 10 * 60_000L

    /** Voice Search goes on when the download ends: the download was started from the switch. */
    private var turnOnAfter = false
    /** The id of the model that is copied from the storage now, or null. */
    private var copying: String? = null
    private var progressKey: Int? = null
    /** Counts the models that the user selected: a download or a copy that ends after a newer selection does not take its place. */
    private var requests = 0
    private var downloadRequest = 0

    /** True while a model is copied from the storage. */
    val isCopying: Boolean get() = copying != null || VoiceEngine.readsStorage

    init {
        // The switch went on with a Voice folder: the Speech Model row changes when the copy ends
        VoiceEngine.onCopied = { MainActivity.instance?.runOnUiThread { refreshPage() } }
    }

    /** The Voice Search switch. On with no model: the one of the storage, or the list to select one; the switch goes on when the model is there. */
    fun setVoiceSearch(main: MainActivity, on: Boolean) {
        if (!on) return turnOff(main)
        if (VoiceEngine.active(main) != null) return turnOn(main)
        if (VoiceModelDownload.what is VoiceModel) {
            turnOnAfter = true
            return openProgress(main)
        }
        val sources = VoiceModels.inStorage(StoragePaths.getAllRoots())
        if (sources.size == 1) copy(main, sources[0], turnOn = true)
        else main.changeScreen(ScreenState.Settings(SettingsSubMode.Page(MODELS, "on")))
    }

    /** The value of the Speech Model row. */
    fun modelValue(context: Context, localize: (String) -> String): String {
        val percent = percentOf { it is VoiceModel }
        return when {
            percent != null -> percentText(percent, localize)
            copying != null -> localize("Copying...")
            else -> VoiceEngine.active(context)?.let { name(it.builtIn, it.name, localize) } ?: localize("Not Downloaded")
        }
    }

    /** The progress of the download that runs, if it is the one that is asked for. */
    private fun percentOf(wanted: (VoiceDownload) -> Boolean): Int? = VoiceModelDownload.what?.takeIf(wanted)?.let { VoiceModelDownload.percent }

    private fun percentText(percent: Int, localize: (String) -> String) =
        if (percent == VoiceModelDownload.CONNECTING) localize("Downloading...") else "$percent%"

    /** A model of the user has the name of its folder, in all languages. */
    private fun name(builtIn: VoiceModel?, name: String, localize: (String) -> String) = if (builtIn != null) localize(name) else name

    /**
     * Settings → Voice Search → Speech Model. The tick is at the model that Voice Search uses. A push selects a model, after
     * its download or its copy from the storage when it is not on the player. A hold removes it.
     */
    fun modelList(main: MainActivity, turnOn: Boolean): ListSpec {
        val active = VoiceEngine.active(main)?.id
        val choices = VoiceModels.choices(main.filesDir, StoragePaths.getAllRoots())
        val rows = ArrayList<RowSpec>()
        // A model of the storage needs no download
        if (active == null) rows += RowSpec(main.t(if (choices.any { it.source != null }) "Which language do you say names in?" else "Which language do you say names in? Wi-Fi is needed."), RowLook.INFO)
        for (choice in choices) {
            val installed = choice.installed
            val source = choice.source
            val builtIn = choice.builtIn
            val percent = percentOf { it == builtIn }
            val value = when {
                percent != null -> percentText(percent) { main.t(it) }
                copying == choice.id -> main.t("Copying...")
                installed != null -> ""
                source != null -> main.t(if (StoragePaths.isOnSecondary(source.dir)) "MicroSD Card" else "Internal Storage")
                builtIn != null -> builtIn.sizeText()
                else -> main.t("Files Missing")
            }
            rows += RowSpec(
                name(builtIn, choice.name) { main.t(it) }, RowLook.CHOICE, value = value, checked = choice.id == active, key = choice.id,
                enabled = installed != null || source != null || builtIn != null,
                onClick = {
                    when {
                        percent != null -> {
                            downloadRequest = ++requests
                            openProgress(main)
                        }
                        installed != null -> {
                            requests++
                            use(main, choice.id, turnOn)
                        }
                        source != null -> copy(main, source, turnOn)
                        builtIn != null -> download(main, builtIn, turnOn)
                    }
                },
                onHold = installed?.let { { remove(main, it) } }
            )
        }
        return ListSpec(main.t("Speech Model"), rows, focus = Focus.CHECKED)
    }

    /** The value of the Name Readings row. */
    fun readingsValue(context: Context, localize: (String) -> String): String {
        val percent = percentOf { it is VoiceReadings }
        if (percent != null) return percentText(percent, localize)
        return VoiceReadings.installed(context.filesDir).joinToString(", ") { localize(it.label) }.ifEmpty { localize("None") }
    }

    /** Settings → Voice Search → Name Readings. The ticks are at the dictionaries on the player. A push downloads one, a hold removes it. */
    fun readingsList(main: MainActivity): ListSpec {
        val rows = arrayListOf(RowSpec(main.t("For names in Chinese characters, such as 米津玄師."), RowLook.INFO))
        // A model that writes words has nothing to compare the readings with
        if (VoiceEngine.active(main)?.bySound != true) rows += RowSpec(main.t("Works only with ZIPA (Any Language)."), RowLook.INFO)
        for (readings in VoiceReadings.values()) {
            val installed = readings.isInstalled(main.filesDir)
            val percent = percentOf { it == readings }
            rows += RowSpec(
                main.t(readings.label), RowLook.CHOICE, value = if (percent != null) percentText(percent) { main.t(it) } else if (installed) "" else readings.sizeText(),
                checked = installed, key = readings.name,
                onClick = {
                    when {
                        percent != null -> openProgress(main)
                        installed -> removeReadings(main, readings)
                        else -> download(main, readings, turnOn = false)
                    }
                },
                onHold = if (installed) ({ removeReadings(main, readings) }) else null
            )
        }
        return ListSpec(main.t("Name Readings"), rows)
    }

    private fun removeReadings(main: MainActivity, readings: VoiceReadings) =
        // No row is selected at the start: one centre push must not remove it
        ActionScreens.open(ActionScreens.Spec(
            main.t(readings.label), listOf(main.t("Remove these name readings?")),
            listOf(ActionScreens.Action(main.t("Remove")) {
                readings.remove(main.filesDir)
                VoiceSearch.onLibraryChanged(main)
                refreshPage()
            }),
            selectAction = false
        ))

    /** Selects the model [id], which is on the player. */
    private fun use(main: MainActivity, id: String, turnOn: Boolean) {
        Prefs.VOICE_MODEL.set(main.prefs, id)
        when {
            !VoiceSearch.isEnabled(main) -> if (turnOn) turnOn(main)
            // Also while another model loads
            VoiceEngine.current?.id != id || VoiceEngine.state !in listOf(VoiceEngine.State.READY, VoiceEngine.State.LOADING) -> {
                VoiceSearch.onModelChanged(main)
                Notice.show(main, main.t("Voice Search is getting ready..."))
            }
        }
        refreshPage()
    }

    /** Copies a model of the storage to the player, then selects it. */
    private fun copy(main: MainActivity, source: VoiceModels.Model, turnOn: Boolean) {
        val usb = main.usbStorageManager
        if (copying != null || usb.usbStorageBusy || usb.isStorageOverlayActive) return Notice.show(main, main.t("Please wait a moment..."))
        if (main.filesDir.usableSpace < source.totalBytes + SPACE_MARGIN) return Notice.error(main, main.t("Not enough space"))
        copying = source.id
        val request = ++requests
        Notice.show(main, main.t("Copying..."))
        refreshPage()
        val app = main.applicationContext
        Thread({
            val done = try {
                SyncLocks.hold(app, "Classy:VoiceModelCopy", MAX_LOCK_MS) { VoiceEngine.copyModel(app, source) }
                true
            } catch (t: Throwable) {
                Log.w(TAG, "copy of ${source.dir}: $t")
                false
            }
            Handler(Looper.getMainLooper()).post {
                copying = null
                val now = MainActivity.instance
                when {
                    done -> whenReady(app, source.id, turnOn, request)
                    now != null -> Notice.error(now, now.t("Could not copy the model."))
                }
                refreshPage()
            }
        }, "VoiceModelCopy").start()
    }

    /** The model [id] came to the player: Voice Search uses it now, if the user selected no other one after [request]. */
    private fun whenReady(app: Context, id: String, turnOn: Boolean, request: Int) {
        // The only model is used in each case
        if (request != requests && VoiceEngine.active(app)?.id != id) return
        val main = MainActivity.instance
        if (main != null) return use(main, id, turnOn)
        // No window now: the next start of the app loads the model
        val prefs = AppPrefs.get(app)
        Prefs.VOICE_MODEL.set(prefs, id)
        if (turnOn) Prefs.VOICE_SEARCH.set(prefs, true)
    }

    private fun turnOn(main: MainActivity) {
        Prefs.VOICE_SEARCH.set(main.prefs, true)
        VoiceSearch.onSettingChanged(main, true)
        // The label does not name the button, and the hold is no longer Stop
        Notice.show(main, main.t("Hold Play/Pause and say a song, an album or an artist."), long = true)
    }

    private fun turnOff(main: MainActivity) {
        turnOnAfter = false
        Prefs.VOICE_SEARCH.set(main.prefs, false)
        VoiceSearch.onSettingChanged(main, false)
    }

    private fun download(main: MainActivity, what: VoiceDownload, turnOn: Boolean) {
        val app = main.applicationContext
        if (!VoiceModelDownload.start(app, what, onProgress = { onProgress() }, onEnd = { onEnd(app, what, it) })) {
            // A cancelled download can still wait for its server
            Notice.show(main, main.t("Please wait a moment..."))
            return
        }
        turnOnAfter = turnOn
        if (what is VoiceModel) downloadRequest = ++requests
        openProgress(main)
        refreshPage()
    }

    /** Back only closes the screen: the download goes on. */
    private fun openProgress(main: MainActivity) {
        val percent = VoiceModelDownload.percent ?: return
        val spec = ActionScreens.Spec(
            main.t(VoiceModelDownload.what?.label ?: "Speech Model"),
            progressInfo(main, percent),
            listOf(ActionScreens.Action(main.t("Cancel Download")) {
                turnOnAfter = false
                VoiceModelDownload.cancel()
                refreshPage()
            }),
            selectAction = false,
            progress = progressBar(percent)
        )
        progressKey = ActionScreens.open(spec)
    }

    private fun progressInfo(main: MainActivity, percent: Int): List<String> {
        if (percent == VoiceModelDownload.CONNECTING) return listOf(main.t("Connecting to server..."))
        val what = VoiceModelDownload.what ?: return emptyList()
        return listOf("$percent%   (${what.sizeText(percent)} / ${what.sizeText()})")
    }

    private fun progressBar(percent: Int): List<Int?> = listOf(percent.coerceAtLeast(0))

    private fun onProgress() {
        val main = MainActivity.instance ?: return
        val percent = VoiceModelDownload.percent ?: return
        progressKey?.let { ActionScreens.update(it, progressInfo(main, percent), progressBar(percent)) }
        refreshPage()
    }

    private fun onEnd(app: Context, what: VoiceDownload, result: VoiceModelDownload.Result) {
        val turnOn = turnOnAfter
        turnOnAfter = false
        val key = progressKey
        progressKey = null
        val progressShows = key != null && NavigationManager.getInstance().currentState == ActionScreens.route(key)
        key?.let { ActionScreens.close(it) }

        val main = MainActivity.instance
        if (main == null) {
            if (result == VoiceModelDownload.Result.DONE && what is VoiceModel) whenReady(app, what.name, turnOn, downloadRequest)
            return
        }
        when (result) {
            VoiceModelDownload.Result.DONE -> if (what is VoiceModel) {
                whenReady(app, what.name, turnOn, downloadRequest)
                if (!VoiceSearch.isEnabled(main) || VoiceEngine.active(main)?.id != what.name) Notice.show(main, main.t("Speech model downloaded."))
            } else {
                // The names are read again
                VoiceSearch.onLibraryChanged(main)
                Notice.show(main, main.t("Name readings downloaded."))
            }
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

    /** Asks, then removes [model]. When it is the one in use, another model of the player takes its place; with no other, Voice Search turns off. */
    private fun remove(main: MainActivity, model: VoiceModels.Model) {
        fun next() = VoiceModels.installed(main.filesDir).firstOrNull { it.id != model.id }
        val info = arrayListOf(main.t(if (next() == null) "Remove the speech model? Voice Search turns off." else "Remove this speech model?"))
        if (VoiceModels.inStorage(StoragePaths.getAllRoots()).any { it.id == model.id }) info += main.t("The files in the Voice folder stay on the storage.")
        // No row is selected at the start: one centre push must not remove it
        ActionScreens.open(ActionScreens.Spec(
            name(model.builtIn, model.name) { main.t(it) }, info,
            listOf(ActionScreens.Action(main.t("Remove")) {
                // Read again: a download can end while this screen shows
                val next = next()
                if (next == null) turnOff(main) else if (VoiceEngine.active(main)?.id == model.id) use(main, next.id, turnOn = false)
                Thread({
                    VoiceEngine.removeModel(model)
                    MainActivity.instance?.runOnUiThread { refreshPage() }
                }, "VoiceModelRemove").start()
            }),
            selectAction = false
        ))
    }

    /** Settings → Voice Search or one of its lists shows the new values, if it is the screen that shows. */
    private fun refreshPage() {
        val nav = NavigationManager.getInstance()
        val page = (nav.currentState as? ScreenState.Settings)?.subMode
        if (page == SettingsSubMode.Group(GROUP) || (page as? SettingsSubMode.Page)?.id.let { it == MODELS || it == READINGS }) nav.activeController?.onRefreshUI()
    }
}
