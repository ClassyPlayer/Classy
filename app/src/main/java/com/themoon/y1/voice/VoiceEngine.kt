package com.themoon.y1.voice

import android.content.Context
import android.util.Log
import com.themoon.y1.StoragePaths
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * The speech recogniser: a separate program (`classy-asr`, a static build of sherpa-onnx) that stays loaded with its
 * model, because the load of the English model takes about 8 s on the Y2 and one phrase about 1.5 s.
 * The program is in the APK, with the native libraries (`libclassy_asr.so`; source and build: `tools/voice_search`),
 * so nothing on the storage can take its place. The models ([VoiceModel]) are not in the APK: Settings > Voice Search
 * downloads it to the app's own files ([VoiceModelDownload]), or the user puts it in a `Voice` folder of the storage,
 * and [start] copies it from there (the storage can go away, for example in USB storage mode).
 * A crash of the program cannot stop the app. The program ends by itself when the app ends (its input closes).
 */
object VoiceEngine {
    enum class State { OFF, MISSING, LOADING, READY, FAILED }

    private const val TAG = "VoiceSearch"
    private const val PROGRAM = "classy-asr"
    private const val PROGRAM_LIB = "libclassy_asr.so"

    @Volatile var state: State = State.OFF
        private set

    /** What the recogniser heard: words, or sounds when [VoiceModel.bySound]. */
    class Heard(val text: String, val model: VoiceModel)

    /** The model that is loaded, or null. */
    @Volatile var model: VoiceModel? = null
        private set

    /** Runs after the model was copied from a `Voice` folder (not on the main thread). */
    @Volatile var onCopied: (() -> Unit)? = null

    private val lock = Any()
    /** One load, download or removal at a time changes the files: two loads (Off and On again) must not use the same temporary file. */
    private val installLock = Any()
    /** Counts the starts and stops: a load that is not the last one must not change the state. */
    private var generation = 0
    /** The program of a load that is not ready yet, so that [stop] can end it. */
    private var loading: Process? = null
    private var process: Process? = null
    private var input: OutputStream? = null
    private var lines: LinkedBlockingQueue<String>? = null

    /** Starts the program in the background when it does not run. Safe to call again. */
    fun start(context: Context) {
        val app = context.applicationContext
        val mine: Int
        synchronized(lock) {
            if (state == State.LOADING || state == State.READY) return
            state = State.LOADING
            mine = ++generation
        }
        Thread({ load(app, mine) }, "VoiceEngine").start()
    }

    fun stop() {
        synchronized(lock) {
            state = State.OFF
            generation++
            try { input?.write("QUIT\n".toByteArray()); input?.flush() } catch (_: Throwable) {}
            try { process?.destroy() } catch (_: Throwable) {}
            try { loading?.destroy() } catch (_: Throwable) {}
            loading = null
            process = null
            input = null
            lines = null
            model = null
        }
    }

    /** Sets [to] when this load is still the last one. */
    private fun finish(mine: Int, to: State) {
        synchronized(lock) { if (mine == generation && state == State.LOADING) state = to }
    }

    private fun load(context: Context, mine: Int) {
        try {
            val files = synchronized(installLock) {
                // Stopped while it waited for the lock: after a removal, a copy of the Voice folder would bring the model back
                if (synchronized(lock) { mine != generation }) return
                installModel(context)?.let { it to program(context, modelDir(context, it)) }
            }
            val found = files?.first
            val program = files?.second
            if (found == null || program == null) {
                finish(mine, State.MISSING)
                Log.w(TAG, if (found == null) "model files not found" else "no recogniser program in this build")
                return
            }
            val t0 = System.currentTimeMillis()
            val dir = modelDir(context, found)
            val p = ProcessBuilder(listOf(program.absolutePath, "--num-threads=2") + found.arguments(dir)).directory(dir).start()
            synchronized(lock) {
                if (mine != generation) {
                    // Stopped (or stopped and started again) during the start of the program
                    try { p.destroy() } catch (_: Throwable) {}
                    return
                }
                loading = p
            }
            val queue = LinkedBlockingQueue<String>()
            // Set (with the lock) when the output of the program ends: a program that ended must not become READY
            val ended = java.util.concurrent.atomic.AtomicBoolean(false)
            // The program writes its log to the error stream: read it, or the program stops when the pipe is full
            Thread({ try { p.errorStream.use { s -> val b = ByteArray(4096); while (s.read(b) >= 0) { /* drop */ } } } catch (_: Throwable) {} }, "VoiceEngineLog").start()
            Thread({
                try {
                    BufferedReader(InputStreamReader(p.inputStream)).use { r ->
                        while (true) queue.put(r.readLine() ?: break)
                    }
                } catch (_: Throwable) {}
                queue.offer(END)
                synchronized(lock) {
                    ended.set(true)
                    if (process === p) {
                        process = null
                        input = null
                        lines = null
                        model = null
                        if (state != State.OFF) state = State.FAILED
                    }
                }
                Log.w(TAG, "engine ended")
            }, "VoiceEngineOut").start()
            val first = queue.poll(LOAD_TIMEOUT_S, TimeUnit.SECONDS)
            synchronized(lock) {
                if (loading === p) loading = null
                if (first == "READY" && !ended.get() && mine == generation && state == State.LOADING) {
                    process = p
                    input = p.outputStream
                    lines = queue
                    model = found
                    state = State.READY
                    Log.i(TAG, "engine ($found) ready in ${System.currentTimeMillis() - t0} ms")
                } else {
                    try { p.destroy() } catch (_: Throwable) {}
                    if (mine == generation && state == State.LOADING) state = State.FAILED
                    Log.w(TAG, "engine start failed: $first")
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "engine: $t")
            finish(mine, State.FAILED)
        }
    }

    /**
     * What the model hears in [wav], or null when the program does not answer. Takes about 1.5 s for a
     * phrase on the Y2: call it from a background thread. One request at a time: the answers have no number.
     */
    @Synchronized
    fun recognize(wav: File): Heard? {
        val out: OutputStream
        val by: VoiceModel
        val queue: LinkedBlockingQueue<String>
        synchronized(lock) {
            if (state != State.READY) return null
            out = input ?: return null
            queue = lines ?: return null
            by = model ?: return null
        }
        return try {
            queue.clear()
            out.write((wav.absolutePath + "\n").toByteArray())
            out.flush()
            val line = queue.poll(ANSWER_TIMEOUT_S, TimeUnit.SECONDS)
            when {
                line == null || line === END -> {
                    // No answer: end the program; the next hold starts it again
                    synchronized(lock) { if (lines === queue) { stop(); state = State.FAILED } }
                    null
                }
                line.startsWith("OK") -> Heard(line.substring(2).trim(), by)
                else -> Heard("", by)
            }
        } catch (t: Throwable) {
            // The program does not take the request (it ended): the next hold starts it again
            Log.w(TAG, "recognize: $t")
            synchronized(lock) { if (lines === queue) { stop(); state = State.FAILED } }
            null
        }
    }

    /** The folder of [model] in the app's files. */
    fun modelDir(context: Context, model: VoiceModel): File = File(context.filesDir, model.folder)

    /** The model in the app's files (a download, or a copy of a `Voice` folder), or null. */
    fun installed(context: Context): VoiceModel? = VoiceModel.values().firstOrNull { it.isComplete(modelDir(context, it)) }

    /** The `Voice` folder of the storage that has one of [models], with that model, or null. */
    fun storageFolder(models: List<VoiceModel> = VoiceModel.values().toList()): Pair<VoiceModel, File>? {
        for (root in StoragePaths.getAllRoots()) {
            val dir = File(root, "Voice")
            models.firstOrNull { it.isComplete(dir) }?.let { return it to dir }
        }
        return null
    }

    /** Runs [change] on the files of the model while no load reads or copies them. Can wait for a copy: not for the main thread. */
    private fun changeModel(change: () -> Unit) = synchronized(installLock) { change() }

    /** Ends the program and deletes the models from the app's files; a `Voice` folder stays. Not for the main thread. */
    fun removeModel(context: Context) {
        stop()
        changeModel { deleteModels(context, VoiceModel.values().toList()) }
    }

    /**
     * Puts a downloaded [model] into the app's files with [install]. It takes the place of another model, which can be
     * there when a `Voice` folder was copied during the download. Not for the main thread.
     */
    fun replaceModel(context: Context, model: VoiceModel, install: () -> Unit) = changeModel {
        install()
        val others = VoiceModel.values().filter { it != model && modelDir(context, it).exists() }
        if (others.isNotEmpty()) {
            stop()
            deleteModels(context, others)
        }
    }

    private fun deleteModels(context: Context, models: List<VoiceModel>) {
        for (model in models) modelDir(context, model).deleteRecursively()
    }

    /**
     * The model in the app's files, after a copy from a `Voice` folder of the storage when needed. A folder with
     * another model does not take the place of the one that is there: the user removes that one first.
     */
    private fun installModel(context: Context): VoiceModel? {
        val have = installed(context)
        val (model, source) = storageFolder(have?.let { listOf(it) } ?: VoiceModel.values().toList()) ?: return have
        val dir = modelDir(context, model)
        dir.mkdirs()
        for (file in model.files) copyWhenNewer(File(source, file.name), File(dir, file.name))
        onCopied?.invoke()
        return if (model.isComplete(dir)) model else null
    }

    /**
     * The recogniser program of the APK. Android unpacks it with the native libraries, ready to start. A ROM keeps
     * the libraries of the app in /system/lib with no execute bit: then a copy in the app's files starts.
     */
    private fun program(context: Context, dir: File): File? {
        val lib = File(context.applicationInfo.nativeLibraryDir, PROGRAM_LIB)
        if (!lib.isFile) return null
        val copy = File(dir, PROGRAM)
        if (lib.canExecute()) {
            copy.delete()
            return lib
        }
        copyWhenNewer(lib, copy)
        copy.setExecutable(true, true)
        return if (copy.canExecute()) copy else null
    }

    private fun copyWhenNewer(from: File, to: File) {
        if (to.isFile && to.length() == from.length() && to.lastModified() >= from.lastModified()) return
        val tmp = File(to.parentFile, to.name + ".tmp")
        from.copyTo(tmp, overwrite = true)
        if (!tmp.renameTo(to)) { to.delete(); tmp.renameTo(to) }
    }

    private val END = String(charArrayOf('\u0000'))
    private const val LOAD_TIMEOUT_S = 90L
    private const val ANSWER_TIMEOUT_S = 25L
}
