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
        for (model in VoiceModel.values().map { it.format }) {
            val dir = tmp.newFolder()
            assertFalse(model.isComplete(File(dir, "none")))
            for (file in model.fileNames) {
                assertFalse(model.isComplete(dir))
                // An empty file: a copy that did not finish
                File(dir, file).createNewFile()
                assertFalse(model.isComplete(dir))
                File(dir, file).writeText("x")
            }
            assertEquals(model, VoiceFormat.of(dir))
        }
    }

    /** Both models have a tokens.txt: in one folder, one would overwrite the file of the other. */
    @Test
    fun eachModelHasItsOwnFolder() {
        assertEquals(VoiceModel.values().size, VoiceModel.values().map { it.folder }.toSet().size)
        // The folder of the first version with Voice Search: the model that is there stays in use
        assertEquals("voice", VoiceModel.ENGLISH.folder)
    }

    /** One fixed release: "latest" would give an old app the files of a new model, with other checksums. */
    @Test
    fun theFilesComeFromFixedReleases() {
        val releases = mapOf(VoiceModel.ENGLISH to "moonshine-tiny-en-2026-02-27", VoiceModel.ANY_LANGUAGE to "zipa-small-crctc-int8-2026-02-12")
        for (model in VoiceModel.values()) for (file in model.files) {
            assertEquals("https://github.com/ClassyPlayer/voice-models/releases/download/${releases[model]}/${file.name}", file.url)
            assertTrue(file.sha256, Regex("[0-9a-f]{64}").matches(file.sha256))
        }
    }

    @Test
    fun theRecogniserGetsTheFilesOfTheModel() {
        val dir = File("/data/voice").absoluteFile
        assertEquals(
            listOf("--moonshine-encoder=$dir/encoder_model.ort", "--moonshine-merged-decoder=$dir/decoder_model_merged.ort", "--tokens=$dir/tokens.txt"),
            VoiceModel.ENGLISH.format.arguments(dir)
        )
        assertEquals(listOf("--zipformer-ctc-model=$dir/model.int8.onnx", "--tokens=$dir/tokens.txt"), VoiceModel.ANY_LANGUAGE.format.arguments(dir))
    }

    /** The recogniser takes the files by the names of the format: the release must have them. */
    @Test
    fun eachReleaseHasTheFilesOfItsFormat() {
        for (model in VoiceModel.values()) assertEquals(model.format.fileNames.toSet(), model.files.map { it.name }.toSet())
    }

    /** The sizes in the choice of the model, and in the docs. */
    @Test
    fun theSizesForTheUser() {
        assertEquals(listOf("44 MB", "70 MB"), VoiceModel.values().map { it.sizeText() })
    }

    @Test
    fun eachLanguageFileTranslatesTheVoiceTexts() {
        LanguageFiles.assertEachFileTranslates(VoiceModel.values().map { it.label } + listOf(
            "Voice Search", "Song Queue", "Album", "Artist", "Speech Model", "Not Downloaded", "Which language do you say names in? Wi-Fi is needed.", "Which language do you say names in?", "Cancel Download",
            "Speech model downloaded.", "Hold Play/Pause and say a song, an album or an artist.",
            "Download the speech model in Settings > Voice Search.", "Remove the speech model? Voice Search turns off.",
            "The files in the Voice folder stay on the storage.", "Remove this speech model?",
            "Files Missing", "Copying...", "Could not copy the model."
        ))
    }
}
