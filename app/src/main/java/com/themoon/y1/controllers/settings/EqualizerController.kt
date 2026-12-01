package com.themoon.y1.controllers.settings

import android.app.Activity
import com.themoon.y1.Prefs
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.themoon.y1.R
import com.themoon.y1.ThemeManager
import com.themoon.y1.controllers.ScreenController
import com.themoon.y1.lists.Focus
import com.themoon.y1.lists.ListScreen
import com.themoon.y1.lists.ListSpec
import com.themoon.y1.lists.RowLook
import com.themoon.y1.lists.RowSpec
import com.themoon.y1.managers.AudioEffectManager
import com.themoon.y1.managers.AudioEffectPlan
import com.themoon.y1.managers.EqPresets
import com.themoon.y1.navigation.RowFocus
import com.themoon.y1.navigation.ScreenState
import com.themoon.y1.navigation.WheelKind
import com.themoon.y1.views.EqSliderView
import com.themoon.y1.views.TablerIcons
import com.themoon.y1.views.ClassyTextView

/**
 * Settings → Playback → EQ, as the iPod: one list of the presets and the custom EQs, with a tick on the one that plays;
 * the custom EQ rows (new, edit, delete); and EQ Bands (the 5-band EQ of the effect bundle, or the 10-band EQ of the
 * app, which uses about 3 times the CPU). A change takes effect at once ([AudioEffectManager]), with no player restart.
 * Bass Boost, Virtualizer and Crossfeed are on Playback → Sound Effects.
 */
class EqualizerController(
    private val activity: Activity,
    override val rootView: ViewGroup,
    private val createCategoryHeader: (title: String) -> Unit,
    private val createListButton: (text: String) -> View,
    private val clickFeedback: () -> Unit,
    private val onNavigateBack: () -> Unit,
    private val localize: (String) -> String
) : ScreenController {

    private val containerSettingsItems: LinearLayout = rootView.findViewById(R.id.container_settings_items)
    private val prefs = activity.getSharedPreferences("AppPrefs", 0)
    private val screen = ListScreen(containerSettingsItems, clickFeedback = clickFeedback)

    var isSoftwareEqEnabled: Boolean
        get() = Prefs.SOFTWARE_EQ.get(prefs)
        set(value) = Prefs.SOFTWARE_EQ.setAsync(prefs, value)

    var currentEqProfile: String
        get() = Prefs.EQ_PROFILE.get(prefs)
        set(value) = Prefs.EQ_PROFILE.setAsync(prefs, value)

    private var currentAdjustingBand: Short = -1
    /** The sliders of the open Graphic Equalizer, one for each band. */
    private val bandSliders = ArrayList<EqSliderView>()
    /** The rows of the open Graphic Equalizer for the wheel: the bands, then the Back row. */
    private val graphicEqRows = ArrayList<View>()
    private var isGraphicEqOpen = false

    override fun onEnter(state: ScreenState) {
        buildEqualizerSettingsUI()
    }

    override fun onExit() {
        if (isGraphicEqOpen) saveEditedProfile()
        isGraphicEqOpen = false
        currentAdjustingBand = -1
        screen.clear()
    }

    override fun onThemeChanged() {
        // The graphic EQ keeps its colours until it closes (no lost band state)
        if (!isGraphicEqOpen) screen.update(settingsSpec())
    }

    override fun title(): String? = if (isGraphicEqOpen) null else screen.title

    /** The EQ list, at the EQ that plays (back from the editor: at the row that opened it). */
    fun buildEqualizerSettingsUI(back: Boolean = false) {
        if (isGraphicEqOpen) saveEditedProfile()
        isGraphicEqOpen = false
        currentAdjustingBand = -1
        AudioEffectManager.getInstance().loadAndSyncExternalEqProfiles()
        AudioEffectManager.getInstance().ensureAudioEffectsReady()
        screen.show(settingsSpec(if (back) Focus.LAST else Focus.CHECKED))
    }

    /** The edited custom EQ also goes to its file (the profiles that sync with the card). */
    private fun saveEditedProfile() {
        if (currentEqProfile.startsWith("custom_")) {
            AudioEffectManager.getInstance().saveCustomEqProfile(currentEqProfile.removePrefix("custom_"))
        }
    }

    /** Plays [id] at once and moves the tick to it. */
    private fun choose(id: String) {
        currentEqProfile = id
        AudioEffectManager.getInstance().applyEqProfile()
        screen.update(settingsSpec())
    }

    private fun settingsSpec(focus: Focus = Focus.CHECKED): ListSpec {
        val rows = ArrayList<RowSpec>()
        fun eq(id: String, name: String) {
            rows += RowSpec(name, RowLook.CHOICE, checked = currentEqProfile == id, key = id, onClick = { choose(id) })
        }
        for (i in EqPresets.NAMES.indices) eq("preset_$i", localize(EqPresets.NAMES[i]))

        val customs = Prefs.CUSTOM_EQ_LIST.get(prefs).split(",").filter { it.isNotBlank() }
        rows += RowSpec(localize("CUSTOM PROFILES"), RowLook.HEADER)
        for (name in customs) eq("custom_$name", name)
        if (currentEqProfile.startsWith("custom_")) {
            rows += RowSpec(localize("Edit Custom EQ"), opens = true, key = "edit", onClick = { buildGraphicEqualizerUI() })
            rows += RowSpec(localize("Delete Custom EQ"), color = 0xFFFF4444.toInt(), key = "delete", onClick = {
                AudioEffectManager.getInstance().deleteCustomEqProfile(currentEqProfile.removePrefix("custom_"))
                choose("preset_0")
            })
        }
        rows += RowSpec(localize("New Custom EQ"), opens = true, key = "new", onClick = {
            var count = 1
            while (customs.contains("User EQ $count")) count++
            val newName = "User EQ $count"
            Prefs.CUSTOM_EQ_LIST.setAsync(prefs, (customs + newName).joinToString(","))
            currentEqProfile = "custom_$newName"
            AudioEffectManager.getInstance().resetCustomEqProfile(newName)
            AudioEffectManager.getInstance().applyEqProfile()
            buildGraphicEqualizerUI()
        })

        // The 10-band EQ uses about 3 times the CPU of the 5-band EQ (records: +23 % against +7 % of one core on the Y2)
        rows += RowSpec(localize("EQ Bands"), RowLook.VALUE, value = if (isSoftwareEqEnabled) localize("10 (more battery)") else "5",
            key = "bands", onClick = {
                isSoftwareEqEnabled = !isSoftwareEqEnabled
                // A preset plays its curve in both; the bands of a custom EQ are for the other band count
                if (currentEqProfile.startsWith("custom_")) currentEqProfile = "preset_0"
                AudioEffectManager.getInstance().applyAudioEffects()
                screen.update(settingsSpec())
            })
        return ListSpec(localize("EQ"), rows, focus = focus, id = "eq")
    }

    fun buildGraphicEqualizerUI() {
        isGraphicEqOpen = true
        currentAdjustingBand = -1
        screen.clear()

        createCategoryHeader("━ " + localize("GRAPHIC EQUALIZER") + " ━")

        val tvTitle = ClassyTextView(activity).apply {
            text = "${localize("Editing: ")}${currentEqProfile.removePrefix("custom_")}"
            setTextColor(0xFFFF8800.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 10, 0, 20)
        }
        containerSettingsItems.addView(tvTitle)

        val d = activity.resources.displayMetrics.density
        val hsv = HorizontalScrollView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (280 * d).toInt())
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
        }

        val eqContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            gravity = Gravity.CENTER
        }

        val bands: Short = if (isSoftwareEqEnabled) 10 else 5
        val range: IntArray = intArrayOf(-1500, 1500)
        val centerFreqs: IntArray = if (isSoftwareEqEnabled) {
            intArrayOf(31000, 62000, 125000, 250000, 500000, 1000000, 2000000, 4000000, 8000000, 16000000)
        } else {
            intArrayOf(60000, 230000, 910000, 3600000, 14000000)
        }

        // The saved levels are the levels that play (AudioEffectManager reads the same prefs)
        val profileName = currentEqProfile.removePrefix("custom_")
        bandSliders.clear()
        graphicEqRows.clear()

        for (i in 0 until bands) {
            val bandIdx = i.toShort()
            val freq = centerFreqs[i.toInt()] / 1000
            val currentLevel = prefs.getInt(AudioEffectPlan.bandLevelKey(profileName, i), 0)

            val bandLayout = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                isFocusable = true
                gravity = Gravity.CENTER
                val marginDp = if (isSoftwareEqEnabled) 2 else 5
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.0f).apply {
                    if (i > 0) leftMargin = (marginDp * d).toInt()
                }
            }

            val slider = EqSliderView(activity).apply {
                setRange(range[0], range[1])
                setLevel(currentLevel)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f)
            }
            bandSliders.add(slider)

            val tvFreq = ClassyTextView(activity).apply {
                text = if (freq >= 1000) "${freq / 1000}k" else "$freq"
                setTextColor(ThemeManager.getTextColorPrimary())
                textSize = 14.5f
                typeface = ThemeManager.getCustomFontBold()
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, 10)
            }

            bandLayout.addView(slider)
            bandLayout.addView(tvFreq)

            bandLayout.onFocusChangeListener = View.OnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    bandLayout.setBackgroundColor(ThemeManager.getListButtonFocusedBg() and 0x66FFFFFF)
                } else {
                    bandLayout.setBackgroundColor(0)
                    if (currentAdjustingBand == bandIdx) {
                        currentAdjustingBand = -1
                        slider.setAdjusting(false)
                    }
                }
                slider.setFocused(hasFocus)
            }

            bandLayout.setOnClickListener {
                clickFeedback()
                if (currentAdjustingBand == bandIdx) {
                    currentAdjustingBand = -1
                    slider.setAdjusting(false)
                } else {
                    currentAdjustingBand = bandIdx
                    slider.setAdjusting(true)
                }
            }

            eqContainer.addView(bandLayout)
            graphicEqRows += bandLayout
        }

        hsv.addView(eqContainer)
        containerSettingsItems.addView(hsv)

        val btnBack = createListButton(localize("Back to EQ Settings"))
        btnBack.setOnClickListener {
            clickFeedback()
            buildEqualizerSettingsUI(back = true)
        }
        containerSettingsItems.addView(btnBack)
        graphicEqRows += btnBack

        if (eqContainer.childCount > 0) {
            eqContainer.postDelayed({
                eqContainer.getChildAt(0).requestFocus()
            }, 50)
        }
    }

    // The band edit is a wheel step (onWheel), so a general wheel step of the router does not take it first
    // The wheel moves the level of the band that is edited
    override fun wheelKind(): WheelKind = if (isGraphicEqOpen && currentAdjustingBand >= 0) WheelKind.VALUE else WheelKind.LIST

    override fun onWheel(delta: Int, event: KeyEvent): Boolean {
        if (!isGraphicEqOpen) return screen.wheel(delta)
        if (currentAdjustingBand < 0) return stepGraphicEq(delta)
        val idx = currentAdjustingBand.toInt()
        if (idx in bandSliders.indices) {
            val name = currentEqProfile.removePrefix("custom_")
            // CCW (up) raises the band, CW (down) lowers it
            val level = AudioEffectPlan.stepBandLevel(prefs.getInt(AudioEffectPlan.bandLevelKey(name, idx), 0), -100 * delta)
            AudioEffectManager.getInstance().setCustomBandLevel(name, idx, level)
            // Update the slider in place: a rebuild would end the band edit and move the focus to the first band
            bandSliders[idx].setLevel(level)
        }
        clickFeedback()
        return true
    }

    /** One wheel step in the Graphic Equalizer: from band to band, and from the last band to the Back row. */
    private fun stepGraphicEq(delta: Int): Boolean {
        val current = graphicEqRows.indexOfFirst { it.hasFocus() }
        val i = RowFocus.next(graphicEqRows.size, current, delta, RowFocus.isLoopOn(activity)) { true } ?: return true
        graphicEqRows[i].requestFocus()
        clickFeedback()
        return true
    }

    override fun onBackPressed(): Boolean {
        if (isGraphicEqOpen) {
            buildEqualizerSettingsUI(back = true)
            return true
        }
        onNavigateBack()
        return true
    }
}
