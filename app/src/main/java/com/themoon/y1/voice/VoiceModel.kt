package com.themoon.y1.voice

import java.io.File

/**
 * The speech model of Voice Search (Moonshine tiny, English): its files, and where the download gets them.
 * The release is immutable (github.com/ClassyPlayer/voice-models), so its files always have these checksums. A new
 * model gets a new release there, then new values here.
 */
object VoiceModel {

    class ModelFile(val name: String, val size: Long, val sha256: String) {
        val url: String get() = "$RELEASE_URL/$name"
    }

    const val RELEASE_URL = "https://github.com/ClassyPlayer/voice-models/releases/download/moonshine-tiny-en-2026-02-27"

    const val ENCODER = "encoder_model.ort"
    const val DECODER = "decoder_model_merged.ort"
    const val TOKENS = "tokens.txt"

    val FILES = listOf(
        ModelFile(ENCODER, 13_281_600L, "94e90a4654fc45cdfedb77c4c08e1739f48862998e58fada384b25118134f221"),
        ModelFile(DECODER, 30_412_256L, "cf524c4862d36e9e5ab032eddc73637efd822d70e868ac575cf1a46e1e4708a0"),
        ModelFile(TOKENS, 549_350L, "2870d843e14c1e187bf1913a521562a63b53933814bd7f2145120468f494a049"),
    )

    val TOTAL_BYTES: Long = FILES.sumOf { it.size }

    /** True when [dir] has all files of the model (their content is not read: a model copied by hand can be another one). */
    fun isComplete(dir: File): Boolean = FILES.all { File(dir, it.name).isFile }
}
