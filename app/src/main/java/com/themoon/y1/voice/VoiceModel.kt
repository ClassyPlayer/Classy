package com.themoon.y1.voice

import java.io.File

/**
 * The speech models that Classy offers for a download: their files, and where the download gets them. The models that
 * are on the player, also the ones of the user, are in [VoiceModels].
 * The releases are immutable (github.com/ClassyPlayer/voice-models), so their files always have these checksums. A new
 * model gets a new release there, then new values here.
 */
enum class VoiceModel(
    /** The model, and what languages it is for. */
    override val label: String,
    /** Each model has its own, because both have a `tokens.txt`. */
    override val folder: String,
    release: String,
    /** True when the model writes the sounds that it hears (IPA), not words: the library is then compared by sound ([VoiceSounds]). */
    val bySound: Boolean,
    val format: VoiceFormat,
    files: List<ModelFile>
) : VoiceDownload {
    /** Moonshine tiny, English. */
    ENGLISH(
        "Moonshine (English)", "voice", "moonshine-tiny-en-2026-02-27", false, VoiceFormat.MOONSHINE,
        listOf(
            ModelFile("encoder_model.ort", 13_281_600L, "94e90a4654fc45cdfedb77c4c08e1739f48862998e58fada384b25118134f221"),
            ModelFile("decoder_model_merged.ort", 30_412_256L, "cf524c4862d36e9e5ab032eddc73637efd822d70e868ac575cf1a46e1e4708a0"),
            ModelFile("tokens.txt", 549_350L, "2870d843e14c1e187bf1913a521562a63b53933814bd7f2145120468f494a049"),
        )
    ),

    /** ZIPA small (CR-CTC, int8): the sounds of any language. */
    ANY_LANGUAGE(
        "ZIPA (Any Language)", "voice-zipa", "zipa-small-crctc-int8-2026-02-12", true, VoiceFormat.ZIPFORMER_CTC,
        listOf(
            ModelFile("model.int8.onnx", 70_677_867L, "d22fa851fccab37d19dd04f3adf40bbccd984cba66efffbe1d29c431ce24e61a"),
            ModelFile("tokens.txt", 769L, "f8e042a0c9130532b22d03ec7cae2f75a23fbec70c450c31a8efb51787b2b8fe"),
        )
    );

    /** [url] is set by the model that has the file. [size] and [sha256] are of the download; with [gzip], the file on the player is unpacked. */
    class ModelFile(val name: String, val size: Long, val sha256: String, val url: String = name, val gzip: Boolean = false) {
        fun at(url: String) = ModelFile(name, size, sha256, url, gzip)
    }

    override val files: List<ModelFile> = files.map { it.at("$RELEASES/$release/${it.name}") }

    /** True when the files in [dir] have the sizes of this model: a folder of the user can have another model with the same file names. */
    fun isIn(dir: File): Boolean = files.all { File(dir, it.name).length() == it.size }

    private companion object {
        const val RELEASES = "https://github.com/ClassyPlayer/voice-models/releases/download"
    }
}
