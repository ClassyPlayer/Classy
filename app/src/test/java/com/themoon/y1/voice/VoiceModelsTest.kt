package com.themoon.y1.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile

class VoiceModelsTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var app: File
    private lateinit var phone: File
    private lateinit var card: File

    @Before
    fun folders() {
        app = tmp.newFolder("files")
        phone = tmp.newFolder("sdcard0")
        card = tmp.newFolder("sdcard1")
    }

    private fun put(dir: File, format: VoiceFormat, tokens: String = "a b c") {
        dir.mkdirs()
        for (name in format.fileNames) File(dir, name).writeText(if (name == "tokens.txt") tokens else "model")
    }

    /** Files with the sizes of a release (with no content: the file system keeps them small). */
    private fun putRelease(dir: File, model: VoiceModel) {
        dir.mkdirs()
        for (file in model.files) RandomAccessFile(File(dir, file.name), "rw").use { it.setLength(file.size) }
    }

    private fun roots() = listOf(phone, card)

    @Test
    fun theSelectedModelIsUsedAndElseTheFirstOne() {
        assertEquals(null, VoiceModels.active(app, ""))
        put(File(app, "voice-zipa"), VoiceFormat.ZIPFORMER_CTC)
        assertEquals("ANY_LANGUAGE", VoiceModels.active(app, "")?.id)
        put(File(app, "voice"), VoiceFormat.MOONSHINE)
        put(File(app, "voice-own/Polski"), VoiceFormat.MOONSHINE)
        assertEquals(listOf("ENGLISH", "ANY_LANGUAGE", "own:Polski"), VoiceModels.installed(app).map { it.id })
        assertEquals("ANY_LANGUAGE", VoiceModels.active(app, "ANY_LANGUAGE")?.id)
        assertEquals("own:Polski", VoiceModels.active(app, "own:Polski")?.id)
        // Removed, or from the settings backup of another player
        assertEquals("ENGLISH", VoiceModels.active(app, "own:Gone")?.id)
    }

    @Test
    fun eachFolderInVoiceIsAModel() {
        putRelease(File(card, "Voice"), VoiceModel.ENGLISH)
        putRelease(File(card, "Voice/Sounds"), VoiceModel.ANY_LANGUAGE)
        put(File(card, "Voice/My Model"), VoiceFormat.MOONSHINE)
        put(File(phone, "Voice/My Model"), VoiceFormat.MOONSHINE)
        put(File(card, "Voice/.trash"), VoiceFormat.MOONSHINE)
        val found = VoiceModels.inStorage(roots())
        assertEquals(listOf("own:My Model", "ENGLISH", "ANY_LANGUAGE"), found.map { it.id })
        assertEquals(File(phone, "Voice/My Model"), found[0].dir)
    }

    /** It had the name "English" before, whatever it was. */
    @Test
    fun anotherModelWithTheFileNamesOfClassyIsTheOneOfTheUser() {
        put(File(phone, "Voice"), VoiceFormat.MOONSHINE)
        assertEquals("Voice" to null, VoiceModels.inStorage(roots()).single().let { it.name to it.builtIn })
    }

    /** One tokens.txt for two models: its size tells which model is whole. */
    @Test
    fun theFilesOfTwoModelsInOneFolder() {
        putRelease(File(phone, "Voice"), VoiceModel.ENGLISH)
        putRelease(File(phone, "Voice"), VoiceModel.ANY_LANGUAGE)
        assertEquals(listOf("ANY_LANGUAGE"), VoiceModels.inStorage(roots()).map { it.id })
    }

    @Test
    fun theListHasAllModelsAndTheFoldersWithMissingFiles() {
        put(File(app, "voice-zipa"), VoiceFormat.ZIPFORMER_CTC)
        put(File(app, "voice-own/Zulu"), VoiceFormat.MOONSHINE)
        put(File(card, "Voice/German"), VoiceFormat.MOONSHINE)
        File(card, "Voice/half").mkdirs()
        File(card, "Voice/half/tokens.txt").writeText("x")
        val list = VoiceModels.choices(app, roots())
        assertEquals(listOf("Moonshine (English)", "ZIPA (Any Language)", "German", "half", "Zulu"), list.map { it.name })
        assertEquals(listOf(false, true, false, false, true), list.map { it.installed != null })
        assertEquals(listOf(false, false, true, false, false), list.map { it.source != null })
    }

    @Test
    fun aModelKeepsItsPlaceInTheListAfterTheCopy() {
        put(File(card, "Voice/German"), VoiceFormat.ZIPFORMER_CTC, tokens = "\u0283 1\n\u0292 2\n\u0259 3")
        val before = VoiceModels.choices(app, roots()).map { it.id }
        VoiceModels.copyIn(app, VoiceModels.inStorage(roots()).single())
        val after = VoiceModels.choices(app, roots())
        assertEquals(before, after.map { it.id })
        val model = after.last().installed!!
        assertEquals(File(app, "voice-own/German"), model.dir)
        assertTrue(model.bySound)
    }

    /** A Zipformer model can write words: then the library is compared by its text. */
    @Test
    fun theTokensTellIfAModelWritesSounds() {
        put(File(card, "Voice/Words"), VoiceFormat.ZIPFORMER_CTC, tokens = "\u2581the 1\n\u0259 2")
        assertFalse(VoiceModels.inStorage(roots()).single().bySound)
    }

    @Test
    fun aModelOfClassyInAFolderGoesToItsOwnPlace() {
        putRelease(File(card, "Voice/Sounds"), VoiceModel.ANY_LANGUAGE)
        val model = VoiceModels.inStorage(roots()).single()
        assertEquals(File(app, "voice-zipa"), VoiceModels.target(app, model))
    }

    @Test
    fun aCopyThatFailsLeavesNothing() {
        put(File(card, "Voice/German"), VoiceFormat.MOONSHINE)
        val model = VoiceModels.inStorage(roots()).single()
        File(model.dir, "tokens.txt").delete()
        try {
            VoiceModels.copyIn(app, model)
            fail("copied")
        } catch (_: Exception) {}
        assertFalse(File(app, "voice-own/German").exists())
    }

    @Test
    fun aModelWithAnEmptyFileIsNotCopied() {
        put(File(card, "Voice/German"), VoiceFormat.MOONSHINE)
        val model = VoiceModels.inStorage(roots()).single()
        File(model.dir, "tokens.txt").writeText("")
        try {
            VoiceModels.copyIn(app, model)
            fail("copied")
        } catch (_: Exception) {}
        assertEquals(emptyList<VoiceModels.Model>(), VoiceModels.installed(app))
    }

    /** A new encoder must not come together with an old decoder. */
    @Test
    fun aNewCopyThatFailsKeepsTheWholeOldModel() {
        put(File(card, "Voice/German"), VoiceFormat.MOONSHINE)
        val model = VoiceModels.inStorage(roots()).single()
        VoiceModels.copyIn(app, model)
        for (name in VoiceFormat.MOONSHINE.fileNames) File(model.dir, name).writeText("new model")
        File(model.dir, "tokens.txt").delete()
        try {
            VoiceModels.copyIn(app, model)
            fail("copied")
        } catch (_: Exception) {}
        val here = File(app, "voice-own/German")
        assertEquals("model", File(here, "encoder_model.ort").readText())
        File(model.dir, "tokens.txt").writeText("new tokens")
        VoiceModels.copyIn(app, model)
        assertEquals(listOf("new model", "new model", "new tokens"), VoiceFormat.MOONSHINE.fileNames.map { File(here, it).readText() })
        assertEquals(listOf("German"), File(app, "voice-own").list()?.toList())
    }
}
