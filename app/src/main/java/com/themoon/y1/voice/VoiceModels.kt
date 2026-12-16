package com.themoon.y1.voice

import java.io.File
import java.io.IOException

/**
 * The speech models on the player: the ones that Voice Search can use, in the app's files ([installed]), and the ones that the
 * user put on a storage, in `Voice` or in a folder in it ([inStorage]), which must be copied first (the storage can go
 * away, for example in USB storage mode).
 */
object VoiceModels {
    /** In the app's files: a folder for each model of the user. */
    private const val OWN_FOLDER = "voice-own"
    private const val OWN_ID = "own:"
    private const val STORAGE_FOLDER = "Voice"

    /** A whole model in [dir]. [builtIn]: one of the models that Classy offers; null: a model of the user, with the name of its folder. */
    class Model(val id: String, val name: String, val builtIn: VoiceModel?, val format: VoiceFormat, val dir: File) {
        /** True when the model writes the sounds that it hears (IPA), not words. */
        val bySound: Boolean by lazy { builtIn?.bySound ?: VoiceFormat.writesSounds(format, dir) }

        val totalBytes: Long get() = format.fileNames.sumOf { File(dir, it).length() }
    }

    /** One row of the list of models. With no [installed] and no [source], a model to download ([builtIn]) or a folder with missing files. */
    class Choice(val id: String, val name: String, val builtIn: VoiceModel?, val installed: Model?, val source: Model?)

    /** The models in the app's files: the ones of Classy, then the ones of the user by name. */
    fun installed(filesDir: File): List<Model> {
        val builtIn = VoiceModel.values().filter { it.format.isComplete(File(filesDir, it.folder)) }
            .map { Model(it.name, it.label, it, it.format, File(filesDir, it.folder)) }
        return builtIn + folders(File(filesDir, OWN_FOLDER)).mapNotNull { dir -> VoiceFormat.of(dir)?.let { own(dir, it) } }
    }

    /** The model to use: the [selected] one (its id), else the first one. */
    fun active(filesDir: File, selected: String): Model? = installed(filesDir).let { all -> all.firstOrNull { it.id == selected } ?: all.firstOrNull() }

    /** The whole models on the storages [roots]. Of two with one name, the first one. */
    fun inStorage(roots: List<File>): List<Model> = storageFolders(roots).mapNotNull { dir ->
        val builtIn = VoiceModel.values().firstOrNull { it.isIn(dir) }
        if (builtIn != null) Model(builtIn.name, builtIn.label, builtIn, builtIn.format, dir) else VoiceFormat.of(dir)?.let { own(dir, it) }
    }.distinctBy { it.id }

    /** Where [model] of a storage goes in the app's files. */
    fun target(filesDir: File, model: Model): File =
        if (model.builtIn != null) File(filesDir, model.builtIn.folder) else File(File(filesDir, OWN_FOLDER), model.name)

    /** The list of models: the ones of Classy, then the ones of the user by name. A model keeps its place when it is copied or downloaded. */
    fun choices(filesDir: File, roots: List<File>): List<Choice> {
        val here = installed(filesDir).associateBy { it.id }
        val sources = inStorage(roots).associateBy { it.id }
        val own = LinkedHashMap<String, String>()
        for (model in here.values + sources.values) if (model.builtIn == null) own[model.id] = model.name
        for (dir in storageFolders(roots)) {
            if (VoiceFormat.of(dir) != null) continue
            // "Voice" itself only when it has a file of a model: it can have only folders
            if (dir.name == STORAGE_FOLDER && VoiceFormat.values().none { format -> format.fileNames.any { File(dir, it).isFile } }) continue
            own.getOrPut(OWN_ID + dir.name) { dir.name }
        }
        return VoiceModel.values().map { Choice(it.name, it.label, it, here[it.name], sources[it.name]) } +
            own.entries.sortedBy { it.value.lowercase() }.map { (id, name) -> Choice(id, name, null, here[id], sources[id]) }
    }

    /**
     * Copies [model] of a storage into the app's files, when a file of it is new there. The files take their place when
     * all of them are copied: after an error, the model that was there before is still whole. Can take some ten seconds.
     */
    fun copyIn(filesDir: File, model: Model) {
        val dir = target(filesDir, model)
        val names = model.format.fileNames
        if (names.all { isSame(File(model.dir, it), File(dir, it)) }) return
        val fresh = File(dir.parentFile, ".${dir.name}.new")
        try {
            fresh.deleteRecursively()
            if (!fresh.mkdirs()) throw IOException("no folder $fresh")
            for (name in names) File(model.dir, name).copyTo(File(fresh, name))
            if (!model.format.isComplete(fresh)) throw IOException("an empty file in ${model.dir}")
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("no folder $dir")
            for (name in names) if (!File(fresh, name).renameTo(File(dir, name))) throw IOException("no rename to $dir/$name")
        } finally {
            fresh.deleteRecursively()
        }
    }

    private fun isSame(from: File, to: File): Boolean = to.isFile && to.length() == from.length() && to.lastModified() >= from.lastModified()

    fun copyWhenNewer(from: File, to: File) {
        if (isSame(from, to)) return
        val tmp = File(to.parentFile, to.name + ".tmp")
        try {
            from.copyTo(tmp, overwrite = true)
            if (!tmp.renameTo(to)) {
                to.delete()
                if (!tmp.renameTo(to)) throw IOException("no rename to $to")
            }
        } finally {
            tmp.delete()
        }
    }

    private fun own(dir: File, format: VoiceFormat) = Model(OWN_ID + dir.name, dir.name, null, format, dir)

    /** `Voice` of each root, then the folders in it. */
    private fun storageFolders(roots: List<File>): List<File> =
        roots.map { File(it, STORAGE_FOLDER) }.filter { it.isDirectory }.flatMap { listOf(it) + folders(it) }

    private fun folders(dir: File): List<File> =
        dir.listFiles { f -> f.isDirectory && !f.name.startsWith(".") }.orEmpty().sortedBy { it.name.lowercase() }
}
