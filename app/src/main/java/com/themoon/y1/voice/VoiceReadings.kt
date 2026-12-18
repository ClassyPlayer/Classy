package com.themoon.y1.voice

import java.io.File
import java.io.IOException

private const val READINGS_RELEASE = "https://github.com/ClassyPlayer/voice-models/releases/download/name-readings-2026-12-16"

/**
 * The dictionaries that Classy offers for a download (Settings > Voice Search > Name Readings): how names with Chinese
 * characters are said ([VoiceDictionary]). A search by sound finds such a name only with the dictionary of its language.
 * Made by `tools/voice_search/build_readings.py`; as for [VoiceModel], the releases are immutable.
 */
enum class VoiceReadings(override val label: String, private val japanese: Boolean, file: VoiceModel.ModelFile) : VoiceDownload {
    JAPANESE("Japanese", true, VoiceModel.ModelFile("ja.tsv", 3_324_568L, "d3a51d21010ec47ef3405693527daee9f5e4c3e79fded8f3aef5962d515a284c", gzip = true)),
    CHINESE("Chinese", false, VoiceModel.ModelFile("zh.tsv", 151_951L, "dc7ad292674a067a59a0166f33d312c629596b23ccdbb28abc3bdde06584b92a", gzip = true));

    override val folder: String get() = "voice-readings"
    override val files = listOf(file.at("$READINGS_RELEASE/${file.name}.gz"))

    private fun file(filesDir: File) = File(File(filesDir, folder), files[0].name)

    fun isInstalled(filesDir: File): Boolean = file(filesDir).isFile

    fun remove(filesDir: File) { file(filesDir).delete() }

    companion object {
        /** The dictionaries that were opened, with the [stamp] of those files. */
        class Opened(val stamp: String, val dictionaries: List<VoiceDictionary>)

        fun installed(filesDir: File): List<VoiceReadings> = values().filter { it.isInstalled(filesDir) }

        /** Another text: other dictionaries are on the player, so the names must be read again. */
        fun stamp(filesDir: File): String = stampOf(filesDir, installed(filesDir))

        private fun stampOf(filesDir: File, entries: List<VoiceReadings>): String =
            entries.joinToString(",") { "${it.files[0].name}:${it.file(filesDir).lastModified()}" }

        fun open(filesDir: File): Opened {
            val entries = installed(filesDir)
            val stamp = stampOf(filesDir, entries)
            val dictionaries = entries.map { VoiceDictionary.open(it.file(filesDir), it.japanese) }
            if (stamp(filesDir) != stamp) throw IOException("readings changed")
            return Opened(stamp, dictionaries)
        }
    }
}
