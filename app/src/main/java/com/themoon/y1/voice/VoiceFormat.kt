package com.themoon.y1.voice

import java.io.File
import java.io.IOException

private const val TOKENS = "tokens.txt"

/** A kind of speech model that the recogniser can load: the names of its files, and the options that take them. */
enum class VoiceFormat(
    /** The option of the recogniser, then the name of the file. */
    private val options: List<Pair<String, String>>
) {
    /** Moonshine v2: writes words. */
    MOONSHINE(listOf("moonshine-encoder" to "encoder_model.ort", "moonshine-merged-decoder" to "decoder_model_merged.ort", "tokens" to TOKENS)),

    /** Zipformer CTC: writes words, or sounds when its tokens are phonetic signs (ZIPA). */
    ZIPFORMER_CTC(listOf("zipformer-ctc-model" to "model.int8.onnx", "tokens" to TOKENS));

    val fileNames: List<String> = options.map { it.second }

    /** True when [dir] has all files of the format, none of them empty (their content is not read). */
    fun isComplete(dir: File): Boolean = fileNames.all { File(dir, it).length() > 0 }

    /** The arguments of the recogniser for the model in [dir]. */
    fun arguments(dir: File): List<String> = options.map { (option, name) -> "--$option=${File(dir, name).absolutePath}" }

    companion object {
        /** Letters of the phonetic alphabet that a written language does not have three of. */
        private const val PHONETIC = "\u0283\u0292\u0272\u027E\u0254\u025B\u0259\u028A\u026A\u0281\u0279\u0261"

        fun of(dir: File): VoiceFormat? = values().firstOrNull { it.isComplete(dir) }

        /** True when the model in [dir] writes sounds (IPA): its tokens have phonetic signs. */
        fun writesSounds(format: VoiceFormat, dir: File): Boolean {
            if (format != ZIPFORMER_CTC) return false
            return try {
                val text = File(dir, TOKENS).readText()
                PHONETIC.count { it in text } >= 3
            } catch (_: IOException) { false }
        }
    }
}
