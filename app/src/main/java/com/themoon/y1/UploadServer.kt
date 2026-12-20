package com.themoon.y1

import android.content.Context
import android.net.wifi.WifiManager
import com.themoon.y1.io.SafeFiles
import com.themoon.y1.managers.Aiff
import com.themoon.y1.managers.LastFmScrobbler
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The HTTP server of Wireless PC Upload: a small file manager for the player's storage, served to a browser on
 * the same Wi-Fi network. The browser sees one top-level folder for each storage ([WebRoots]): internal storage
 * and, when it is in the player, the microSD card. The page itself is static (`assets/web/`); everything it does
 * goes through the JSON and file routes below.
 *
 * One request per connection: the connection is always closed after the response.
 *
 * @param context the app context, or null in unit tests (no assets, no Wi-Fi, no Last.fm)
 * @param roots the storages the browser can see
 * @param port the TCP port; 0 picks any free port (unit tests)
 * @param assets loads a static page by its file name in `assets/web/`, or returns null when it is missing
 */
class UploadServer @JvmOverloads constructor(
    private val context: Context?,
    private val roots: WebRoots = WebRoots.ofDevice(),
    private val port: Int = DEFAULT_PORT,
    private val assets: (String) -> ByteArray? = { name -> readAsset(context, name) }
) : Thread("UploadServer") {

    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var boundPort = -1
    @Volatile private var stopped = false

    private val clients: MutableSet<Socket> = Collections.synchronizedSet(HashSet())

    private val workers = ThreadPoolExecutor(
        CORE_THREADS, MAX_THREADS, KEEP_ALIVE_SECONDS, TimeUnit.SECONDS,
        ArrayBlockingQueue(QUEUE_SIZE), WorkerFactory()
    )

    /** "METHOD /path" to the handler of that route. */
    private val routes: Map<String, (Request) -> Reply> = mapOf(
        "GET /" to { _: Request -> asset("index.html") },
        "GET /index.html" to { _: Request -> asset("index.html") },
        "GET /app.js" to { _: Request -> asset("app.js") },
        "GET /style.css" to { _: Request -> asset("style.css") },
        "GET /lastfm" to { _: Request -> asset("lastfm.html") },
        "GET /api/list" to ::list,
        "POST /api/create" to ::createFolder,
        "POST /api/delete" to ::delete,
        "POST /api/rename" to ::rename,
        "GET /api/file" to { r: Request -> sendFile(r, attachment = false) },
        "GET /api/download" to { r: Request -> sendFile(r, attachment = true) },
        "POST /api/upload" to ::upload,
        "POST /api/save" to ::save,
        "GET /api/lastfm/status" to ::lastFmStatus,
        "POST /api/lastfm/login" to ::lastFmLogin,
        "POST /api/lastfm/logout" to ::lastFmLogout,
        "POST /api/lastfm/enabled" to ::lastFmEnabled
    )

    /** The port the server listens on, or -1 until its socket is bound. */
    fun getListeningPort(): Int = boundPort

    override fun run() {
        try {
            val socket = ServerSocket()
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(port))
            serverSocket = socket
            boundPort = socket.localPort
            if (stopped) return
            while (!stopped) {
                val client = socket.accept()
                dispatch(client)
            }
        } catch (_: IOException) {
            // The socket was closed by stopServer, or could not be opened
        } finally { stopServer() }
    } // run

    /** Stops the server: no new connections, and the open ones are closed. */
    fun stopServer() {
        stopped = true
        workers.shutdownNow()
        val open = synchronized(clients) { ArrayList(clients) }
        for (client in open) closeQuietly(client)
        try { serverSocket?.close() } catch (_: IOException) { /* already closed */ }
    } // stopServer

    /** The Wi-Fi IPv4 address of the player, such as "192.168.1.20". */
    fun getLocalIpAddress(): String {
        return try {
            val wifi = context?.applicationContext?.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                ?: return "127.0.0.1"
            @Suppress("DEPRECATION")
            val ip = wifi.connectionInfo?.ipAddress ?: return "127.0.0.1"
            String.format(
                Locale.US, "%d.%d.%d.%d",
                ip and 0xff, (ip shr 8) and 0xff, (ip shr 16) and 0xff, (ip shr 24) and 0xff
            )
        } catch (_: Exception) {
            "Unknown IP"
        }
    }

    // ---- Connections ----

    private fun dispatch(client: Socket) {
        clients.add(client)
        try {
            workers.execute { serve(client) }
        } catch (_: RejectedExecutionException) {
            clients.remove(client)
            closeQuietly(client)
        }
    }

    private fun serve(client: Socket) {
        try {
            client.soTimeout = READ_TIMEOUT_MS
            val input = BufferedInputStream(client.getInputStream(), BUFFER_SIZE)
            val output = BufferedOutputStream(client.getOutputStream(), BUFFER_SIZE)
            val reply = try {
                val request = readRequest(input) ?: return
                route(request)
            } catch (e: Exception) {
                Reply.text(400, "Bad Request", "Bad Request" + (e.message?.let { ": $it" } ?: ""))
            }
            try {
                reply.writeTo(output)
                output.flush()
            } catch (_: IOException) {
                // The browser went away
            }
        } catch (_: Exception) {
        } finally {
            clients.remove(client)
            closeQuietly(client)
        }
    }

    private fun route(request: Request): Reply {
        if (request.method == "POST" && request.origin != null && request.origin != "http://${request.host}") {
            throw IOException("Cross-origin request refused")
        }
        val handler = routes["${request.method} ${request.path}"]
            ?: return Reply.text(404, "Not Found", "Not Found")
        return handler(request)
    }

    // ---- Request parsing ----

    private class Request(
        val method: String,
        val path: String,
        val query: Map<String, String>,
        val host: String?,
        val origin: String?,
        val contentLength: Int,
        val body: InputStream
    ) {
        fun param(name: String): String? = query[name]

        @Throws(IOException::class)
        fun required(name: String): String = query[name] ?: throw IOException("Missing parameter $name")
    }

    @Throws(IOException::class)
    private fun readRequest(input: InputStream): Request? {
        val requestLine = readLine(input) ?: return null
        val parts = requestLine.split(' ')
        if (parts.size != 3) throw IOException("Malformed request line")
        var host: String? = null
        var origin: String? = null
        var length = 0
        var count = 0
        while (true) {
            val line = readLine(input) ?: throw EOFException("Headers ended early")
            if (line.isEmpty()) break
            if (++count > MAX_HEADER_LINES) throw IOException("Too many headers")
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val value = line.substring(colon + 1).trim()
            when (line.substring(0, colon).trim().lowercase(Locale.US)) {
                "host" -> host = value
                "origin" -> origin = value
                "content-length" -> {
                    length = value.toInt()
                    if (length < 0) throw IOException("Invalid content length")
                }
            }
        }
        val target = parts[1]
        val path = target.substringBefore('?')
        val query = if (target.contains('?')) parseForm(target.substringAfter('?')) else emptyMap()
        return Request(parts[0].uppercase(Locale.US), path, query, host, origin, length, input)
    }

    /** One header line: LF ends it, CR is dropped. Null at the end of the stream with nothing read. */
    @Throws(IOException::class)
    private fun readLine(input: InputStream): String? {
        val bytes = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (bytes.size() == 0) null else bytes.toString("UTF-8")
            }
            if (b == '\n'.code) return bytes.toString("UTF-8")
            if (b == '\r'.code) continue
            if (bytes.size() >= MAX_LINE_LENGTH) throw IOException("Header line too long")
            bytes.write(b)
        }
    }

    private fun parseForm(text: String): Map<String, String> {
        val values = HashMap<String, String>()
        for (pair in text.split('&')) {
            if (pair.isEmpty()) continue
            val key = decode(pair.substringBefore('='))
            val value = if (pair.contains('=')) decode(pair.substringAfter('=')) else ""
            values[key] = value
        }
        return values
    }

    private fun decode(text: String): String = URLDecoder.decode(text, "UTF-8")

    @Throws(IOException::class)
    private fun readFormBody(request: Request): Map<String, String> {
        val length = request.contentLength
        if (length > MAX_FORM_BYTES) throw IOException("Form too large")
        val bytes = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = request.body.read(bytes, read, length - read)
            if (n < 0) throw EOFException("Form body ended early")
            read += n
        }
        return parseForm(String(bytes, Charsets.UTF_8))
    }

    // ---- Replies ----

    private abstract class Reply(val status: Int, val reason: String) {
        val headers = ArrayList<Pair<String, String>>()

        abstract fun contentLength(): Long

        @Throws(IOException::class)
        abstract fun writeBody(out: OutputStream)

        @Throws(IOException::class)
        fun writeTo(out: OutputStream) {
            val head = StringBuilder()
            head.append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
            for ((name, value) in headers) head.append(name).append(": ").append(value).append("\r\n")
            head.append("Content-Length: ").append(contentLength()).append("\r\n")
            head.append("Connection: close\r\n\r\n")
            out.write(head.toString().toByteArray(Charsets.UTF_8))
            writeBody(out)
        }

        fun header(name: String, value: String): Reply {
            headers.add(name to value)
            return this
        }

        companion object {
            fun bytes(status: Int, reason: String, type: String, body: ByteArray): Reply =
                object : Reply(status, reason) {
                    override fun contentLength(): Long = body.size.toLong()
                    override fun writeBody(out: OutputStream) = out.write(body)
                }.header("Content-Type", type)

            fun text(status: Int, reason: String, text: String): Reply =
                bytes(status, reason, "text/plain; charset=UTF-8", text.toByteArray(Charsets.UTF_8))

            fun ok(): Reply = text(200, "OK", "OK")

            fun json(json: String): Reply =
                bytes(200, "OK", "application/json; charset=UTF-8", json.toByteArray(Charsets.UTF_8))

            fun file(file: File, type: String): Reply {
                val length = file.length()
                return object : Reply(200, "OK") {
                    override fun contentLength(): Long = length
                    override fun writeBody(out: OutputStream) {
                        FileInputStream(file).use { input ->
                            val buffer = ByteArray(BUFFER_SIZE)
                            var left = length
                            while (left > 0) {
                                val n = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                                if (n < 0) break
                                out.write(buffer, 0, n)
                                left -= n
                            }
                        }
                    }
                }.header("Content-Type", type)
            }
        }
    }

    private fun asset(name: String): Reply {
        val body = assets(name) ?: return Reply.text(404, "Not Found", "Not Found")
        val type = when (name.substringAfterLast('.')) {
            "html" -> "text/html; charset=UTF-8"
            "js" -> "application/javascript; charset=UTF-8"
            "css" -> "text/css; charset=UTF-8"
            else -> "application/octet-stream"
        }
        return Reply.bytes(200, "OK", type, body).header("Cache-Control", "no-cache")
    }

    // ---- File routes ----

    private fun list(request: Request): Reply {
        val dir = request.param("dir").orEmpty()
        val json = StringBuilder("[")
        if (dir.isEmpty()) {
            roots.names().forEachIndexed { i, name ->
                if (i > 0) json.append(',')
                json.append("{\"name\":").append(JSONObject.quote(name)).append(",\"isDir\":true,\"storage\":true}")
            }
        } else {
            val folder = roots.resolve(dir)
            val entries = if (folder.isDirectory) folder.listFiles()?.toList().orEmpty() else emptyList()
            val ordered = entries.filter { it.isDirectory } + entries.filter { !it.isDirectory }
            ordered.forEachIndexed { i, file ->
                if (i > 0) json.append(',')
                json.append("{\"name\":").append(JSONObject.quote(file.name))
                    .append(",\"isDir\":").append(file.isDirectory).append('}')
            }
        }
        return Reply.json(json.append(']').toString())
    }

    private fun createFolder(request: Request): Reply {
        val folder = SafeFiles.child(roots.resolve(request.required("dir")), request.param("name"))
        if (!folder.isDirectory && !folder.mkdirs() && !folder.isDirectory) {
            throw IOException("Could not create the folder")
        }
        return Reply.ok()
    }

    private fun delete(request: Request): Reply {
        val path = request.required("path")
        val root = roots.rootOf(path).canonicalFile
        val target = roots.resolve(path)
        if (target == root) throw IOException("A storage cannot be deleted")
        if (!target.exists()) return Reply.ok()
        // resolve() follows links: the path as typed must be the same file, so that a link is never followed
        val typed = File(root, relativePart(path))
        if (typed.absolutePath != target.path) throw IOException("Links cannot be deleted")
        if (!deleteTree(target)) throw IOException("Could not delete")
        return Reply.ok()
    }

    /** The part of [path] under its storage folder (see [WebRoots]). */
    private fun relativePart(path: String): String {
        for (name in listOf(WebRoots.INTERNAL, WebRoots.SD_CARD)) {
            if (path == name) return ""
            if (path.startsWith("$name/")) return path.substring(name.length + 1)
        }
        return path
    }

    /** Deletes [file] and everything in it, without going into linked folders. */
    private fun deleteTree(file: File): Boolean {
        if (file.isDirectory && !isLink(file)) {
            file.listFiles()?.forEach { deleteTree(it) }
        }
        return file.delete() || !file.exists()
    }

    private fun isLink(file: File): Boolean {
        val parent = file.parentFile ?: return false
        val inRealParent = File(parent.canonicalFile, file.name)
        return inRealParent.canonicalPath != inRealParent.absolutePath
    }

    private fun rename(request: Request): Reply {
        val folder = roots.resolve(request.required("dir"))
        val from = SafeFiles.child(folder, request.param("old"))
        val to = SafeFiles.child(folder, request.param("new"))
        if (!from.exists()) throw IOException("Nothing to rename")
        if (to.exists()) throw IOException("The new name is taken")
        if (!from.renameTo(to)) throw IOException("Could not rename")
        return Reply.ok()
    }

    private fun sendFile(request: Request, attachment: Boolean): Reply {
        val file = roots.resolve(request.required("path"))
        if (!file.isFile) return Reply.text(404, "Not Found", "Not Found")
        if (!attachment) return Reply.file(file, mimeType(file.name))
        val safeName = file.name.replace('\r', '_').replace('\n', '_').replace('"', '_').replace('\\', '_')
        val encoded = URLEncoder.encode(file.name, "UTF-8").replace("+", "%20")
        return Reply.file(file, "application/octet-stream")
            .header("Content-Disposition", "attachment; filename=\"$safeName\"; filename*=UTF-8''$encoded")
    }

    private fun upload(request: Request): Reply {
        val folder = roots.resolve(request.required("dir"))
        if (!folder.isDirectory && !folder.mkdirs() && !folder.isDirectory) {
            throw IOException("Could not create the folder")
        }
        val target = SafeFiles.child(folder, request.param("name") ?: "unnamed.file")
        if (target.isDirectory) throw IOException("A folder has that name")
        SafeFiles.replace(target, request.body, request.contentLength)
        return Reply.ok()
    }

    private fun save(request: Request): Reply {
        val target = roots.resolve(request.required("path"))
        if (target.isDirectory) throw IOException("Cannot save over a folder")
        SafeFiles.replace(target, request.body, request.contentLength)
        return Reply.ok()
    }

    // ---- Last.fm ----

    private fun scrobbler(): LastFmScrobbler = LastFmScrobbler.getInstance(context)

    private fun lastFmStatus(@Suppress("UNUSED_PARAMETER") request: Request): Reply {
        val lastFm = scrobbler()
        return Reply.json(
            "{\"loggedIn\":" + lastFm.isLoggedIn() +
                ",\"username\":" + JSONObject.quote(lastFm.getUsername()) +
                ",\"enabled\":" + lastFm.isEnabled() + "}"
        )
    }

    private fun lastFmLogin(request: Request): Reply {
        val form = readFormBody(request)
        val result = LoginResult()
        scrobbler().login(form["username"].orEmpty(), form["password"].orEmpty(), result)
        result.done.await(LOGIN_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        return Reply.json("{\"success\":${result.success},\"message\":${JSONObject.quote(result.message)}}")
    }

    /** The answer of a Last.fm login, filled by its callback on another thread. */
    private class LoginResult : LastFmScrobbler.LoginCallback {
        val done = CountDownLatch(1)
        @Volatile var success = false
        @Volatile var message = "Login failed"

        override fun onResult(success: Boolean, message: String?) {
            if (message != null) this.message = message
            this.success = success
            done.countDown()
        }
    }

    private fun lastFmLogout(@Suppress("UNUSED_PARAMETER") request: Request): Reply {
        scrobbler().logout()
        return Reply.json("{\"ok\":true}")
    }

    private fun lastFmEnabled(request: Request): Reply {
        scrobbler().setEnabled(request.param("value") == "true")
        return Reply.json("{\"ok\":true}")
    }

    companion object {
        const val DEFAULT_PORT = 8080
        private const val CORE_THREADS = 2
        private const val MAX_THREADS = 4
        private const val KEEP_ALIVE_SECONDS = 30L
        private const val QUEUE_SIZE = 8
        private const val READ_TIMEOUT_MS = 15_000
        private const val MAX_LINE_LENGTH = 8192
        private const val MAX_HEADER_LINES = 100
        private const val MAX_FORM_BYTES = 65536
        private const val LOGIN_TIMEOUT_SECONDS = 15L
        private const val BUFFER_SIZE = 8192

        private fun readAsset(context: Context?, name: String): ByteArray? = try {
            context?.assets?.open("web/$name")?.use { it.readBytes() }
        } catch (_: IOException) {
            null
        }

        /** The Content-Type of a file served by /api/file. */
        fun mimeType(name: String): String {
            if (Aiff.isAiffName(name)) return "audio/aiff"
            return when (name.substringAfterLast('.', "").lowercase(Locale.US)) {
                "mp3" -> "audio/mpeg"
                "flac" -> "audio/flac"
                "wav" -> "audio/wav"
                "ogg", "opus" -> "audio/ogg"
                "m4a", "aac" -> "audio/mp4"
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "gif" -> "image/gif"
                "webp" -> "image/webp"
                "json" -> "application/json"
                // Plain text, never markup: an .xml or .html file on the card must not run script in this page's origin
                "txt", "m3u", "m3u8", "eq", "md", "ini", "xml" -> "text/plain; charset=UTF-8"
                else -> "application/octet-stream"
            }
        }

        private fun closeQuietly(socket: Socket) {
            try { socket.close() } catch (_: IOException) { /* already closed */ }
        }
    } // companion object

    private class WorkerFactory : ThreadFactory {
        private val count = AtomicInteger()
        override fun newThread(task: Runnable): Thread =
            Thread(task, "UploadServer-" + count.incrementAndGet()).apply { isDaemon = true }
    }
}
