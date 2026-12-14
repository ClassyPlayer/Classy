package com.themoon.y1.voice

import java.io.File

/**
 * The speech models of Voice Search: their files, and where the download gets them. One is on the player at a time.
 * The releases are immutable (github.com/ClassyPlayer/voice-models), so their files always have these checksums. A new
 * model gets a new release there, then new values here.
 */
enum class VoiceModel(
    /** The name for the user (a text key). */
    val label: String,
    /** The folder in the app's files. Each model has its own, because both have a `tokens.txt`. */
    val folder: String,
    release: String,
    /** True when the model writes the sounds that it hears (IPA), not words: the library is then compared by sound ([VoiceSounds]). */
    val bySound: Boolean,
    files: List<ModelFile>,
    /** The options of the recogniser for the files of this model: the option, then the name of the file. */
    private val options: List<Pair<String, String>>
) {
    /** Moonshine tiny, English. */
    ENGLISH(
        "English", "voice", "moonshine-tiny-en-2026-02-27", false,
        listOf(
            ModelFile("encoder_model.ort", 13_281_600L, "94e90a4654fc45cdfedb77c4c08e1739f48862998e58fada384b25118134f221"),
            ModelFile("decoder_model_merged.ort", 30_412_256L, "cf524c4862d36e9e5ab032eddc73637efd822d70e868ac575cf1a46e1e4708a0"),
            ModelFile("tokens.txt", 549_350L, "2870d843e14c1e187bf1913a521562a63b53933814bd7f2145120468f494a049"),
        ),
        listOf(
            "moonshine-encoder" to "encoder_model.ort",
            "moonshine-merged-decoder" to "decoder_model_merged.ort",
            "tokens" to "tokens.txt"
        )
    ),

    /** ZIPA small (CR-CTC, int8): the sounds of any language. */
    ANY_LANGUAGE(
        "Any Language (Beta)", "voice-zipa", "zipa-small-crctc-int8-2026-02-12", true,
        listOf(
            ModelFile("model.int8.onnx", 70_677_867L, "d22fa851fccab37d19dd04f3adf40bbccd984cba66efffbe1d29c431ce24e61a"),
            ModelFile("tokens.txt", 769L, "f8e042a0c9130532b22d03ec7cae2f75a23fbec70c450c31a8efb51787b2b8fe"),
        ),
        listOf("zipformer-ctc-model" to "model.int8.onnx", "tokens" to "tokens.txt")
    );

    /** [url] is set by the model that has the file. */
    class ModelFile(val name: String, val size: Long, val sha256: String, val url: String = name)

    val files: List<ModelFile> = files.map { ModelFile(it.name, it.size, it.sha256, "$RELEASES/$release/${it.name}") }

    val totalBytes: Long = files.sumOf { it.size }

    val megabytes: Long get() = totalBytes / 1_000_000

    /** True when [dir] has all files of the model (their content is not read: a model copied by hand can be another one). */
    fun isComplete(dir: File): Boolean = files.all { File(dir, it.name).isFile }

    /** The arguments of the recogniser for this model in [dir]. */
    fun arguments(dir: File): List<String> = options.map { (option, name) -> "--$option=${File(dir, name).absolutePath}" }

    private companion object {
        const val RELEASES = "https://github.com/ClassyPlayer/voice-models/releases/download"
    }
}
