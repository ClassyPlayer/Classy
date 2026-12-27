package com.themoon.y1.voice

/** Something that [VoiceModelDownload] gets for Voice Search: a speech model or a dictionary. */
interface VoiceDownload {
    /** The name for the user (a text key). */
    val label: String

    /** The folder in the app's files. */
    val folder: String

    val files: List<VoiceModel.ModelFile>

    val totalBytes: Long get() = files.sumOf { it.size }

    /** [percent] of the size: "44 MB", or "152 KB" when all of it is less than 1 MB. */
    fun sizeText(percent: Int = 100): String =
        if (totalBytes < 1_000_000) "${totalBytes * percent / 100_000} KB" else "${totalBytes * percent / 100_000_000} MB"
}
