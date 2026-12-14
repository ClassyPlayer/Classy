package com.themoon.y1.voice

import com.themoon.y1.LanguageFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class VoiceModelTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun aModelIsCompleteOnlyWithAllItsFiles() {
        val dir = tmp.newFolder()
        assertFalse(VoiceModel.isComplete(File(dir, "none")))
        for (file in VoiceModel.FILES) {
            assertFalse(VoiceModel.isComplete(dir))
            File(dir, file.name).writeText("x")
        }
        assertTrue(VoiceModel.isComplete(dir))
    }

    /** One fixed release: "latest" would give an old app the files of a new model, with other checksums. */
    @Test
    fun theFilesComeFromOneFixedRelease() {
        for (file in VoiceModel.FILES) {
            assertTrue(file.url, file.url.startsWith("https://github.com/ClassyPlayer/voice-models/releases/download/moonshine-tiny-en-2026-02-27/"))
            assertTrue(file.sha256, Regex("[0-9a-f]{64}").matches(file.sha256))
        }
    }

    /** The question before the download says 44 MB. */
    @Test
    fun theSizeInTheTextIsTheSizeOfTheFiles() {
        assertEquals(44L, VoiceModel.TOTAL_BYTES / 1_000_000)
    }

    @Test
    fun eachLanguageFileTranslatesTheVoiceTexts() {
        LanguageFiles.assertEachFileTranslates(listOf(
            "Voice", "Voice Search", "Speech Model", "Not Downloaded", "English, 44 MB. Wi-Fi is needed.", "Cancel Download",
            "Speech model downloaded.", "Hold Play/Pause and say the artist and the title.",
            "Download the speech model in Settings > Voice.", "Remove the speech model? Voice Search turns off.",
            "The files in the Voice folder stay on the storage."
        ))
    }
}
