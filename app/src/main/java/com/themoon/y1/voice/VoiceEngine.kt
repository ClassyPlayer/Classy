package com.themoon.y1.voice

import android.content.Context
import android.util.Log
import com.themoon.y1.AppPrefs
import com.themoon.y1.Prefs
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
 * so nothing on the storage can take its place. The models ([VoiceModels]) are not in the APK: Settings > Voice Search
 * downloads them ([VoiceModelDownload]) or copies them from a `Voice` folder of the storage. More than one can be on the
 * player, and the selected one ([Prefs.VOICE_MODEL]) is loaded.
 * A crash of the program cannot stop the app. The program ends by itself when the app ends (its input closes).
 */
object VoiceEngine {
    enum class State { OFF, MISSING, LOADING, READY, FAILED }

    private const val TAG = "VoiceSearch"
    private const val PROGRAM = "classy-asr"
    private const val PROGRAM_LIB = "libclassy_asr.so"

    @Volatile var state: State = State.OFF
        private set

    /** What the recogniser heard: words, or sounds when [bySound]. */
    class Heard(val text: String, val bySound: Boolean)

    /** The model that is loaded, or null. */
    @Volatile var model: VoiceModels.Model? = null
        private set

    /** The model that a load starts the program with; null before the load has found it. */
    private var loadingModel: VoiceModels.Model? = null

    /** The model that is loaded or that loads now, or null. */
    val current: VoiceModels.Model? get() = synchronized(lock) { model ?: loadingModel }

    /** True while a model is copied from the storage: a USB share must wait. */
    @Volatile var readsStorage = false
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
            loadingModel = null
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
                prepare(context)?.let {
                    synchronized(lock) { if (mine == generation) loadingModel = it }
                    it to program(context, it.dir)
                }
            }
            val found = files?.first
            val program = files?.second
            if (found == null || program == null) {
                finish(mine, State.MISSING)
                Log.w(TAG, if (found == null) "model files not found" else "no recogniser program in this build")
                return
            }
            val t0 = System.currentTimeMillis()
            val p = ProcessBuilder(listOf(program.absolutePath, "--num-threads=2") + found.format.arguments(found.dir)).directory(found.dir).start()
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
                    Log.i(TAG, "engine (${found.id}) ready in ${System.currentTimeMillis() - t0} ms")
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
        val by: VoiceModels.Model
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
                line.startsWith("OK") -> Heard(line.substring(2).trim(), by.bySound)
                else -> Heard("", by.bySound)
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

    /** The model that Voice Search uses (the selected one, if it is on the player), or null with no model. */
    fun active(context: Context): VoiceModels.Model? = VoiceModels.active(context.filesDir, Prefs.VOICE_MODEL.get(AppPrefs.get(context)))

    /** Runs [change] on the files of the models while no load reads or copies them. Can wait for a copy: not for the main thread. */
    fun <T> changeModels(change: () -> T): T = synchronized(installLock) { change() }

    /** Copies [source] of a storage into the app's files ([VoiceModels.copyIn]). Not for the main thread. */
    fun copyModel(context: Context, source: VoiceModels.Model) = changeModels {
        readsStorage = true
        try { VoiceModels.copyIn(context.filesDir, source) } finally { readsStorage = false }
    }

    /** Deletes [model] from the app's files; a `Voice` folder stays. Not for the main thread. */
    fun removeModel(model: VoiceModels.Model) {
        if (this.model?.id == model.id) stop()
        changeModels { model.dir.deleteRecursively() }
    }

    /**
     * The model to load. With none in the app's files (for example Voice Search is On after Import Settings), the first
     * one of a `Voice` folder is copied. A model of the user that changed in its folder is copied again; when that fails,
     * the one that is here loads (a failed copy does not change it).
     */
    private fun prepare(context: Context): VoiceModels.Model? {
        val have = active(context)
        // A model of Classy is always the same
        if (have?.builtIn != null) return have
        val source = VoiceModels.inStorage(StoragePaths.getAllRoots()).firstOrNull { have == null || (it.id == have.id && it.format == have.format) } ?: return have
        try {
            copyModel(context, source)
        } catch (t: Throwable) {
            Log.w(TAG, "copy of ${source.dir}: $t")
        }
        onCopied?.invoke()
        return active(context)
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
        VoiceModels.copyWhenNewer(lib, copy)
        copy.setExecutable(true, true)
        return if (copy.canExecute()) copy else null
    }

    private val END = String(charArrayOf('\u0000'))
    private const val LOAD_TIMEOUT_S = 90L
    private const val ANSWER_TIMEOUT_S = 25L
}
