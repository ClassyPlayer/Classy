package com.themoon.y1.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class VoiceNamesTest {
    private val file = File.createTempFile("voice-names", ".tsv").apply { deleteOnExit() }

    @Test
    fun savedNamesAreNotReadAgain() {
        val names = VoiceNames(bySound = true)
        val read = listOf("Taco Hemingway", "米津玄師", "Björk", "(…)", "two\tparts").map { names.of(it) }
        assertEquals(5, names.newNames)
        names.save(file, "1")
        val again = VoiceNames(bySound = true, known = VoiceNames.load(file, "1"))
        for ((name, n) in listOf("Taco Hemingway", "米津玄師", "Björk", "(…)").zip(read)) {
            assertEquals(n.plain, again.of(name).plain)
            assertEquals(n.sounds, again.of(name).sounds)
        }
        assertEquals(0, again.newNames)
        again.of("Muse")
        assertEquals(1, again.newNames)
    }

    @Test
    fun namesOfAnotherBuildAreNotUsed() {
        VoiceNames(bySound = true).also { it.of("Muse") }.save(file, "1")
        assertTrue(VoiceNames.load(file, "2").isEmpty())
        assertTrue(VoiceNames.load(File(file.path + ".none"), "1").isEmpty())
    }
}
