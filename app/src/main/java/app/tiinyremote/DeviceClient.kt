package app.tiinyremote

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/** An answer from the Tiiny: HTTP status plus the raw bytes. */
class Reply(val code: Int, val bytes: ByteArray, /** The Tiiny's "Retry-After" in seconds, when it sent one. */ val retryAfter: Int? = null) {
    val ok get() = code in 200..299
    val text get() = String(bytes, Charsets.UTF_8)

    fun json(): JSONObject = try {
        val t = text.trim()
        if (t.startsWith("[")) JSONObject().put("data", JSONArray(t)) else JSONObject(t)
    } catch (e: Exception) {
        JSONObject()
    }

    /** The readable part of an error answer, like Tiiny Studio's err(); a bare "Request failed" with what is known (5.8.86). */
    fun error(): String = requestFailedSaid(queueSaid(errorText(), code, retryAfter), Stats.npuMemNow())

    private fun errorText(): String {
        val o = json()
        for (k in listOf("error", "detail", "message", "msg")) {
            when (val v = o.opt(k)) {
                is String -> if (v.isNotBlank()) return v
                is JSONObject -> v.optString("message").takeIf { it.isNotBlank() }?.let { return it }
            }
        }
        val t = text.trim()
        return if (t.isEmpty()) "HTTP $code" else "HTTP $code: ${t.take(300)}"
    }
}

/**
 * A bare "Request failed" (the engines' words, without a reason) when the NPU's memory was nearly full just then
 * (5.8.86): Tiiny support, 21 Dec, saw Parakeet answer so on a nearly full NPU (memory taken per request) and read
 * fine once memory was freed. Said with the measured memory and what to do; any other message stays as it is.
 */
/**
 * The Tiiny takes no more requests of a kind for the moment (5.8.92): HTTP 429, or its queue's own words inside an
 * answer (the image stream says a full queue as an error event on HTTP 200). Its pages: 10 images may wait per model,
 * 16 videos; a song or a 3D task runs one at a time; "Retry-After" says how long to wait. The Tiiny's words stay.
 */
internal fun queueSaid(msg: String, code: Int, retryAfter: Int?): String {
    val full = code == 429 || Regex("queue is full|queue_full|task_queue_full", RegexOption.IGNORE_CASE).containsMatchIn(msg)
    if (!full || msg.contains("Try again in") || msg.contains("Try again when")) return msg
    val said = msg.trim().trimEnd('.').ifBlank { "HTTP 429" }
    return "The Tiiny is taking no more requests of this kind just now ($said). Try again " +
        (retryAfter?.takeIf { it > 0 }?.let { "in $it s." } ?: "when what is running or waiting there has finished.")
}

internal fun requestFailedSaid(msg: String, mem: Pair<Double, Double>?): String {
    if (!msg.contains("Request failed", ignoreCase = true) || msg.contains("nearly full")) return msg
    val pct = NpuRoom.measuredPct(mem) ?: return msg
    if (pct < NpuRoom.NEARLY_FULL) return msg
    return "$msg. The NPU's memory was nearly full just then (${NpuRoom.measured(mem)} used), and some models take memory per request: unload a model and try again."
}

open class MediaException(message: String) : Exception(message)

/**
 * The Tiiny refused the request as it was sent (HTTP 400 or 422), with the status kept (5.8.63). The message alone
 * doesn't say it: Reply.error() gives the Tiiny's own words where the answer has some ("voice_clone requires only
 * reference audio…"), and "HTTP 400" stands in it only when it has none.
 */
class RefusedRequest(val code: Int, message: String) : MediaException(message) {
    companion object {
        fun isOne(code: Int) = code == 400 || code == 422
    }
}

/** False once a Tiiny refused app_id on /v1/systemone (then those requests go without it). */
@Volatile private var systemOneNamed = true

/**
 * The routes that carry the app's name (app_id) beside chat (5.8.86): Tiiny support confirmed on 21 Dec that it works
 * on the image, video and 3D routes too (a label only), so the token list no longer lists them as "no name given".
 * A route that refuses it once goes without it from then on.
 */
internal val NAMED_ROUTES = listOf("/v1/systemone", "/v1/images/generations", "/v1/image/generate/stream", "/v1/videos", "/v1/3d/tasks")
private val nameRefused = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

/** Does a POST to [path] carry the app's name: one of [NAMED_ROUTES] (exactly, not a task's own path) not refused. */
internal fun namedRoute(path: String, refused: Set<String> = nameRefused): String? {
    val route = path.substringBefore('?')
    return route.takeIf { it in NAMED_ROUTES && it !in refused }
}

/**
 * HTTP to the Tiiny's port 80 for the media tools and chat (Bearer key), returning raw bytes so WAV, MP4 and GLB
 * answers come through untouched. Calls block: use them from Dispatchers.IO.
 */
class DeviceClient(url: String, private val key: String) {
    /** The key, for the live channels (a WebSocket carries it as its subprotocol). */
    internal val apiKey get() = key

    val base = TiinyApi.normalize(url)

    fun quote(s: String) = TiinyApi.quote(s)

    /** A client of its own for the same Tiiny: its requests aren't broken off by this one's [abortAll]. */
    fun apart() = DeviceClient(base, key)

    /** Connections this client has open (held weakly: finished ones drop out by themselves). */
    private val live = java.util.Collections.synchronizedSet(java.util.Collections.newSetFromMap(java.util.WeakHashMap<HttpURLConnection, Boolean>()))

    /**
     * Asked while a request waits out a "busy" answer (5.8.83): true ends the wait, and the request isn't sent again.
     * Set by whoever owns the Stop (a Create job, a helper, an automation); [abortAll] ends such a wait too.
     */
    @Volatile var stopCheck: (() -> Boolean)? = null
    private val aborts = java.util.concurrent.atomic.AtomicInteger(0)

    /** Breaks off every request of this client that is still waiting (Cancel now): each ends with a lost connection. */
    fun abortAll() {
        aborts.incrementAndGet()
        val all = synchronized(live) { live.toList() }
        all.forEach { runCatching { it.disconnect() } }
    }

    private fun open(method: String, path: String, timeoutSec: Int, port: Int = 0): HttpURLConnection {
        val u = URL(base + path).let { if (port > 0) URL(it.protocol, it.host, port, it.file) else it }
        Net.check(u, "The Tiiny's address")
        HomeGuard.refusal(u)?.let { throw MediaException(it) }
        val conn = Direct.open(u) as HttpURLConnection
        live += conn
        conn.requestMethod = method
        conn.connectTimeout = 10_000
        conn.readTimeout = timeoutSec * 1000
        if (key.isNotBlank()) conn.setRequestProperty("Authorization", "Bearer $key")
        conn.setRequestProperty("Accept", "*/*")
        // A chat request carries an id of the app's own (5.8.94): the Tiiny keeps its log lines under it (TraceLog).
        if (method == "POST" && path.startsWith("/v1/chat/completions")) TraceLog.next()?.let { conn.setRequestProperty("x-tiiny-trace-id", it) }
        return conn
    }

    /** A request that broke off on the way: logged, and said one way everywhere (5.8.26: written out in four places). */
    private fun lost(method: String, path: String, e: Exception, log: Boolean = true): MediaException {
        if (log) ApiLog.add("$method $path -> ${e.javaClass.simpleName}: ${e.message}")
        return MediaException("Lost the connection to the Tiiny (${e.message ?: e.javaClass.simpleName}).")
    }

    private fun finish(conn: HttpURLConnection, method: String, path: String, log: Boolean = true, quiet: Boolean = false): Reply {
        val code = conn.responseCode
        val stream = if (code >= 400) conn.errorStream else conn.inputStream
        val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
        // A successful answer is your content (chat replies, text read from documents, transcripts): only its size is
        // logged. Errors are short and say what went wrong, so their text is kept.
        val shown = if (code < 400 || bytes.size > 2000 || !looksLikeText(bytes)) "(${bytes.size} bytes)" else String(bytes, Charsets.UTF_8).take(400)
        if (!quiet && (log || code >= 400)) ApiLog.add("$method $path -> HTTP $code: $shown")
        return Reply(code, bytes, conn.getHeaderField("Retry-After")?.trim()?.toIntOrNull())
    }

    private fun looksLikeText(b: ByteArray) = b.take(64).all { it >= 9 || it < 0 }

    /**
     * The Tiiny answers "busy" for a while, not "broken", in three ways: error 150004 (it's already doing an inference,
     * for another app say; it can even come with HTTP 200), "xh2a backend fail" (a model that has just loaded, ~10 s),
     * and 502 "Upstream model server request failed" (~20 s after another model began loading). Such a request is
     * tried again after 5, 10 and 20 s (found by Story Lantern and Tiiny's API notes on TiinyVerse).
     */
    private fun busy(code: Int, bytes: ByteArray): Boolean {
        if (bytes.size > 4000) return false
        val t = String(bytes, Charsets.UTF_8)
        // 150004 as the error code, or anywhere in an answer that isn't a model's reply (that may mention the number).
        return BUSY_CODE.containsMatchIn(t) || ("150004" in t && "\"choices\"" !in t && "\"data\"" !in t) || ("xh2a backend fail" in t && "\"choices\"" !in t) || (code == 502 && "upstream model server request failed" in t.lowercase())
    }

    private val BUSY_CODE = Regex("\"(?:code|error_code|err_code)\"\\s*:\\s*\"?150004")

    private fun <T> retryBusy(path: String, call: () -> T, check: (T) -> Pair<Int, ByteArray>?): T {
        var wait = 5_000L
        val mark = aborts.get()
        repeat(3) {
            val r = call()
            val (code, bytes) = check(r) ?: return r
            if (!busy(code, bytes)) return r
            ApiLog.add("$path: the Tiiny is busy (HTTP $code); trying again in ${wait / 1000} s")
            // Stop is heard within a quarter of a second (5.8.83): the wait slept through it, up to 35 s in all,
            // and then sent the request, so a stopped job could still start and end as done.
            if (!busyWait(wait) { stopCheck?.invoke() == true || aborts.get() != mark }) {
                ApiLog.add("$path: stopped while waiting for the Tiiny; not sent again")
                throw MediaException("Stopped")
            }
            wait *= 2
        }
        return call()
    }

    /** Tokens of the chat answers through this client (prompts and answers, as the Tiiny counted them): an automation's budget. */
    @Volatile var tokensUsed = 0
        private set

    private fun countUsage(o: JSONObject?) {
        val u = o?.optJSONObject("usage") ?: return
        val n = u.optInt("total_tokens").takeIf { it > 0 } ?: (u.optInt("prompt_tokens") + u.optInt("completion_tokens"))
        if (n > 0) synchronized(this) { tokensUsed += n }
        reuseLine(u.optInt("prompt_tokens"), u.optJSONObject("prompt_tokens_details")?.optInt("cached_tokens", 0) ?: 0)?.let { ApiLog.add(it) }
    }

    /**
     * log = false for frequent polls (device stats), so they don't push the useful entries out of the log.
     * quiet = true: nothing logged at all, not even errors (the caller logs them itself, e.g. once per model).
     */
    fun request(method: String, path: String, body: JSONObject? = null, timeoutSec: Int = 60, log: Boolean = true, quiet: Boolean = false): Reply =
        requestRaw(method, path, body, timeoutSec, log, quiet).also { r ->
            if (path.startsWith("/v1/chat/completions") && r.code in 200..299) countUsage(runCatching { r.json() }.getOrNull())
            if (method == "POST" && path.startsWith("/v1/chat/completions") && r.code >= 400) TraceLog.after(this, r.error())
        }

    private fun requestRaw(method: String, path: String, body: JSONObject?, timeoutSec: Int, log: Boolean, quiet: Boolean): Reply =
        // A POST to /v1/… has a model at work: loads wait for it (NpuGate).
        if (method == "POST" && path.startsWith("/v1/")) NpuGate.work(body?.optString("model")) {
            if (path.startsWith("/v1/chat/completions")) Work.name(body)
            // Decisions and classifications carry the app's name too (the Tiiny's token count listed them as "no name
            // given"); a Tiiny that refuses the extra field gets them without it from then on.
            val route = namedRoute(path)
            val named = route != null && body != null && !body.has("app_id") && (systemOneNamed || route != "/v1/systemone")
            if (named) Work.name(body)
            Work.track(path, body) {
                val r = retryBusy(path, { send(method, path, body, timeoutSec, log, quiet) }) { it.code to it.bytes }
                if (named && (r.code == 400 || r.code == 422) && r.text.contains("app_id")) {
                    if (route == "/v1/systemone") systemOneNamed = false
                    nameRefused += route!!
                    ApiLog.add("$route: the Tiiny refused the app's name (app_id); sent without it from now on", "Device")
                    body!!.remove("app_id")
                    retryBusy(path, { send(method, path, body, timeoutSec, log, quiet) }) { it.code to it.bytes }
                } else r
            }
        }
        else send(method, path, body, timeoutSec, log, quiet)

    private fun send(method: String, path: String, body: JSONObject?, timeoutSec: Int, log: Boolean, quiet: Boolean = false): Reply {
        val conn = open(method, path, timeoutSec)
        try {
            if (body != null) {
                val bytes = body.toString().toByteArray(Charsets.UTF_8)
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { it.write(bytes) }
            }
            return finish(conn, method, path, log, quiet)
        } catch (e: MediaException) {
            throw e
        } catch (e: Exception) {
            throw lost(method, path, e, log && !quiet)
        } finally {
            conn.disconnect()
        }
    }

    /**
     * A GET whose answer goes straight into [to] (5.8.115): a large result (a 3D shape that wasn't simplified) is never
     * held in the phone's memory. Read whole, it ended in "Not enough memory on the phone" (26 Dec 2026). The reply
     * carries no bytes when it went well (the file has them); an error's text as usual.
     */
    fun download(path: String, to: java.io.File, timeoutSec: Int = 600): Reply {
        val conn = open("GET", path, timeoutSec)
        try {
            val code = conn.responseCode
            if (code >= 400) return finish(conn, "GET", path)
            val n = conn.inputStream.use { input -> to.outputStream().use { input.copyTo(it, 256 * 1024) } }
            ApiLog.add("GET $path -> HTTP $code: ($n bytes, straight into a file)")
            return Reply(code, ByteArray(0), conn.getHeaderField("Retry-After")?.trim()?.toIntOrNull())
        } catch (e: MediaException) {
            throw e
        } catch (e: Exception) {
            to.delete()
            throw lost("GET", path, e)
        } finally {
            conn.disconnect()
        }
    }

    /**
     * A request to one of the Tiiny's other services (5.8.107): with the [headers] Tiiny's developer pages name for it
     * (a "Host" of its own, say) and, when [port] is given, on that port of the same address. The same checks of the
     * address as every request. Nothing is logged: the caller says what came back.
     */
    fun plain(method: String, path: String, body: JSONObject? = null, timeoutSec: Int = 10, headers: Map<String, String> = emptyMap(), port: Int = 0): Reply {
        val conn = open(method, path, timeoutSec, port)
        try {
            for ((k, v) in headers) conn.setRequestProperty(k, v)
            if (body != null) {
                val bytes = body.toString().toByteArray(Charsets.UTF_8)
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { it.write(bytes) }
            }
            return finish(conn, method, path, log = false, quiet = true)
        } catch (e: MediaException) {
            throw e
        } catch (e: Exception) {
            throw lost(method, path, e, log = false)
        } finally {
            conn.disconnect()
        }
    }

    class Part(val field: String, val filename: String, val mime: String, val data: ByteArray)

    fun multipart(path: String, fields: List<Pair<String, String>>, files: List<Part>, timeoutSec: Int): Reply =
        NpuGate.work(fields.firstOrNull { it.first == "model" }?.second) {
            val model = fields.firstOrNull { it.first == "model" }?.second.orEmpty()
            Work.track(path, JSONObject().put("model", model)) { retryBusy(path, { sendParts(path, fields, files, timeoutSec) }) { it.code to it.bytes } }
        }

    private fun sendParts(path: String, fields: List<Pair<String, String>>, files: List<Part>, timeoutSec: Int): Reply {
        val boundary = UUID.randomUUID().toString().replace("-", "")
        val out = ByteArrayOutputStream()
        for ((k, v) in fields) {
            out.write("--$boundary\r\nContent-Disposition: form-data; name=\"$k\"\r\n\r\n$v\r\n".toByteArray())
        }
        for (f in files) {
            // A quote or line break in a file's name would break the form: replace them.
            val fname = f.filename.replace(Regex("[\"\\\\\\r\\n]"), "_")
            out.write(
                ("--$boundary\r\nContent-Disposition: form-data; name=\"${f.field}\"; filename=\"$fname\"\r\n" +
                    "Content-Type: ${f.mime}\r\n\r\n").toByteArray()
            )
            out.write(f.data)
            out.write("\r\n".toByteArray())
        }
        out.write("--$boundary--\r\n".toByteArray())
        val payload = out.toByteArray()
        val conn = open("POST", path, timeoutSec)
        try {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            conn.setFixedLengthStreamingMode(payload.size)
            conn.outputStream.use { it.write(payload) }
            return finish(conn, "POST", path)
        } catch (e: MediaException) {
            throw e // the Tiiny's own reason stays (5.8.26: an upload's refusal read as a lost connection)
        } catch (e: Exception) {
            throw lost("POST", path, e)
        } finally {
            conn.disconnect()
        }
    }

    class ToolCall(var id: String = "", var name: String = "", val args: StringBuilder = StringBuilder())

    /**
     * A finished answer. tokens and seconds measure the writing (first piece of text to the last), from the Tiiny's
     * usage count if it sends one, else the pieces streamed (about one token each); alone: no other model of this app
     * was writing meanwhile.
     */
    class Completion(
        val content: String, val reasoning: String, val calls: List<ToolCall>, val finish: String,
        val tokens: Int = 0, val seconds: Double = 0.0, val alone: Boolean = false,
        /** The Tiiny said it was done ([DONE] or a finish reason); false when the stream just stopped. */
        val ended: Boolean = true,
        /** Seconds from sending until the first piece of any kind (thinking included); 0 if none came. */
        val firstAfter: Double = 0.0,
        /** Seconds from sending until the first piece of the answer itself (after any thinking); 0 if none came. */
        val answerAfter: Double = 0.0,
        /** The prompt's tokens, and how many of them the Tiiny reused from before (its own count); 0: not reported. */
        val promptTokens: Int = 0,
        val cachedTokens: Int = 0,
        /** Every token written, as the Tiiny counted them. [tokens] is one less: the first isn't timed, and [tokens] is for the speed. */
        val counted: Int = 0,
    )

    /**
     * Streams an OpenAI chat completion (server-sent events): onDelta(content, reasoning) for each piece of text;
     * tool calls are collected and returned at the end. `stop()` returning true ends it early.
     */
    fun streamChat(body: JSONObject, onDelta: (String, String) -> Unit, stop: () -> Boolean): Completion =
        NpuGate.work(body.optString("model")) { Work.name(body); Work.track("/v1/chat/completions", body) {
            // A "busy" answer comes before any text, so trying again can't repeat what was shown.
            var wait = 5_000L
            var tries = 0
            while (true) {
                try {
                    return@track stream(body, onDelta, stop)
                } catch (e: MediaException) {
                    // A chat answer that failed: what the Tiiny's own log says about this request, if anything (5.8.94).
                    if (!stop()) TraceLog.after(this, e.message)
                    throw e
                } catch (e: Busy) {
                    if (++tries > 3 || stop()) throw MediaException(e.message ?: "The Tiiny is busy.")
                    ApiLog.add("/v1/chat/completions: the Tiiny is busy; trying again in ${wait / 1000} s")
                    // Stop is heard within a quarter of a second here too (5.8.112, as other requests since 5.8.83): the
                    // wait slept through it (up to 20 s) and then sent the question once more. Stopped: an empty answer,
                    // as a stream stopped before its first word gives.
                    if (!busyWait(wait) { stop() }) {
                        ApiLog.add("/v1/chat/completions: stopped while waiting for the Tiiny; not sent again")
                        return@track Completion("", "", emptyList(), "")
                    }
                    wait *= 2
                }
            }
            throw IllegalStateException()
        } }

    private class Busy(msg: String) : Exception(msg)

    /** What [look] found: the HTTP code, the answer's content type, and the error text when it wasn't 2xx. */
    class Looked(val code: Int, val type: String, val error: String)

    /**
     * A POST whose answer is read line by line as it comes, whatever its form (5.8.71; the load stream since 5.8.72). [onLine] gets every line as sent, empty ones too; [stop] ends the
     * reading. Not logged here: the caller says what it saw.
     */
    fun look(path: String, body: JSONObject, timeoutSec: Int, stop: () -> Boolean, onLine: (String) -> Unit): Looked {
        val conn = open("POST", path, timeoutSec)
        try {
            val bytes = body.toString().toByteArray(Charsets.UTF_8)
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setFixedLengthStreamingMode(bytes.size)
            conn.outputStream.use { it.write(bytes) }
            val code = conn.responseCode
            val type = conn.contentType ?: ""
            if (code !in 200..299) return Looked(code, type, String(conn.errorStream?.use { it.readBytes() } ?: ByteArray(0)).take(600))
            conn.inputStream.bufferedReader().use { reader ->
                while (!stop()) onLine(reader.readLine() ?: break)
            }
            return Looked(code, type, "")
        } catch (e: MediaException) {
            throw e
        } catch (e: Exception) {
            throw lost("POST", path, e)
        } finally {
            conn.disconnect()
        }
    }

    /**
     * A request answered with server-sent events (`event:` / `data:` blocks), e.g. image generation with previews.
     * onEvent(event, data) for each; the Reply is the error answer when it wasn't 2xx (then no events came), else
     * an empty 200.
     */
    fun sse(path: String, body: JSONObject, timeoutSec: Int, stop: () -> Boolean, onEvent: (String, String) -> Unit): Reply {
        // With the app's name (5.8.86), as above; refused once, without it from then on.
        val route = namedRoute(path)
        val named = route != null && !body.has("app_id")
        if (named) Work.name(body)
        // Listed as the app's work like any request (5.8.52: an image with preview wasn't, so ⏳ couldn't say what for).
        val r = Work.track(path, body) { sseNow(path, body, timeoutSec, stop, onEvent) }
        if (!named || !(r.code == 400 || r.code == 422) || !r.text.contains("app_id")) return r
        nameRefused += route!!
        ApiLog.add("$route: the Tiiny refused the app's name (app_id); sent without it from now on", "Device")
        body.remove("app_id")
        return Work.track(path, body) { sseNow(path, body, timeoutSec, stop, onEvent) }
    }

    private fun sseNow(path: String, body: JSONObject, timeoutSec: Int, stop: () -> Boolean, onEvent: (String, String) -> Unit): Reply = NpuGate.work(body.optString("model")) {
        val conn = open("POST", path, timeoutSec)
        try {
            val bytes = body.toString().toByteArray(Charsets.UTF_8)
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "text/event-stream")
            conn.setFixedLengthStreamingMode(bytes.size)
            conn.outputStream.use { it.write(bytes) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.use { it.readBytes() } ?: ByteArray(0)
                ApiLog.add("POST $path -> HTTP $code: ${String(err).take(300)}")
                return@work Reply(code, err, conn.getHeaderField("Retry-After")?.trim()?.toIntOrNull())
            }
            ApiLog.add("POST $path -> HTTP $code (streaming)")
            conn.inputStream.bufferedReader().use { reader ->
                var event = "message"
                val data = StringBuilder()
                while (!stop()) {
                    val line = reader.readLine() ?: break
                    when {
                        line.isEmpty() -> {
                            if (data.isNotEmpty()) onEvent(event, data.toString())
                            event = "message"
                            data.setLength(0)
                        }
                        line.startsWith("event:") -> event = line.removePrefix("event:").trim()
                        line.startsWith("data:") -> {
                            if (data.isNotEmpty()) data.append('\n')
                            data.append(line.removePrefix("data:").trimStart())
                        }
                    }
                }
                if (data.isNotEmpty()) onEvent(event, data.toString())
            }
            Reply(200, ByteArray(0))
        } catch (e: MediaException) {
            throw e
        } catch (e: Exception) {
            throw lost("POST", path, e)
        } finally {
            conn.disconnect()
        }
    }

    private fun stream(body: JSONObject, onDelta: (String, String) -> Unit, stop: () -> Boolean): Completion {
        val conn = open("POST", "/v1/chat/completions", 900)
        val sent = System.nanoTime()
        var firstAnswer = 0L
        var first = 0L
        var last = 0L
        var pieces = 0
        var brokeOff = false
        var usage = 0
        var prompt = 0
        var cached = 0
        var alone = true
        val content = StringBuilder()
        val reasoning = StringBuilder()
        val calls = java.util.TreeMap<Int, ToolCall>()
        var finish = ""
        var sawDone = false
        val pendC = StringBuilder()
        val pendR = StringBuilder()
        var lastEmit = 0L
        // A tool call the Tiiny passes on as text (5.8.43): kept off the screen while it streams, read at the end.
        val offered = TextToolCalls.offered(body)
        val gate = TextToolCalls.Gate(offered.isNotEmpty())
        try {
            val bytes = body.toString().toByteArray(Charsets.UTF_8)
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "text/event-stream")
            conn.setFixedLengthStreamingMode(bytes.size)
            conn.outputStream.use { it.write(bytes) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.use { it.readBytes() } ?: ByteArray(0)
                val r = Reply(code, err)
                ApiLog.add("POST /v1/chat/completions -> HTTP $code: ${r.text.take(400)}")
                if (busy(code, err)) throw Busy(r.error())
                throw MediaException(r.error())
            }
            ApiLog.add("POST /v1/chat/completions -> HTTP $code (streaming)")
            // Once the Tiiny has answered, Stop works at once, also while it's still reading before its first word: the
            // connection is closed (the read below then ends), not only checked between lines.
            val watcher = Thread {
                try {
                    while (!stop()) Thread.sleep(300)
                    conn.disconnect()
                } catch (_: InterruptedException) {
                }
            }.apply { isDaemon = true; start() }
            try { conn.inputStream.bufferedReader().use { reader ->
                while (true) {
                    if (stop()) break
                    val line = reader.readLine() ?: break
                    // "Busy" or an error can come with HTTP 200, as a plain line or as data without choices.
                    if (pieces == 0 && line.isNotBlank() && !line.startsWith(":")) {
                        val raw = line.removePrefix("data:").trim()
                        if (raw.startsWith("{") && !raw.contains("\"choices\"")) {
                            val bytes = raw.toByteArray()
                            if (busy(200, bytes)) throw Busy(Reply(200, bytes).error())
                            val err = runCatching { JSONObject(raw).opt("error") }.getOrNull()
                            if (err != null && err != JSONObject.NULL) {
                                ApiLog.add("POST /v1/chat/completions -> HTTP 200 with an error: ${raw.take(400)}")
                                throw MediaException(Reply(200, bytes).error())
                            }
                        }
                    }
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data == "[DONE]") { sawDone = true; break }
                    val o = try {
                        JSONObject(data)
                    } catch (e: Exception) {
                        continue
                    }
                    // A failure after the stream began comes as an error frame, then [DONE] (Tiiny's pages; 5.8.73).
                    // It was skipped, and the cut answer passed for a whole one. Now it counts as broken off.
                    val failure = o.opt("error")
                    if (failure != null && failure != JSONObject.NULL) {
                        val words = ((failure as? JSONObject)?.optString("message").orEmpty().ifBlank { failure.toString() }).take(300)
                        ApiLog.add("POST /v1/chat/completions: the Tiiny ended the stream with an error: ${data.take(400)}")
                        if (pieces == 0 && !stop()) throw MediaException(words)
                        brokeOff = true
                        break
                    }
                    o.optJSONObject("usage")?.let { u ->
                        u.optInt("completion_tokens", 0).takeIf { it > 0 }?.let { usage = it }
                        u.optInt("prompt_tokens", 0).takeIf { it > 0 }?.let { prompt = it }
                        u.optJSONObject("prompt_tokens_details")?.optInt("cached_tokens", 0)?.takeIf { it > 0 }?.let { cached = it }
                    }
                    val choice = o.optJSONArray("choices")?.optJSONObject(0) ?: continue
                    val fr = choice.optString("finish_reason")
                    if (fr.isNotBlank() && fr != "null") finish = fr
                    val delta = choice.optJSONObject("delta") ?: continue
                    // JSON's null is "nothing"; the word "null" as a piece of the answer is text and stays (5.8.28).
                    val c = delta.text("content") ?: ""
                    val r = delta.text("reasoning_content") ?: delta.text("reasoning") ?: ""
                    delta.optJSONArray("tool_calls")?.let { tcs ->
                        for (i in 0 until tcs.length()) {
                            val tc = tcs.optJSONObject(i) ?: continue
                            val slot = calls.getOrPut(tc.optInt("index", 0)) { ToolCall() }
                            val tid = tc.optString("id")
                            if (tid.isNotBlank() && tid != "null") slot.id = tid
                            val f = tc.optJSONObject("function")
                            if (f != null) {
                                val n = f.optString("name")
                                // Some servers repeat the whole name in every piece: add only what's new.
                                if (n.isNotEmpty() && n != "null" && slot.name != n) slot.name += n
                                f.text("arguments")?.let { slot.args.append(it) }
                            }
                        }
                    }
                    content.append(c)
                    reasoning.append(r)
                    if (c.isNotEmpty() || r.isNotEmpty() || delta.has("tool_calls")) {
                        val now = System.nanoTime()
                        if (first == 0L) first = now
                        if (firstAnswer == 0L && c.isNotEmpty()) firstAnswer = now
                        last = now
                        pieces++
                        if (NpuGate.count > 1) alone = false
                    }
                    // Passed on in batches, at most every 80 ms: each piece on its own rebuilt the whole chat on screen
                    // (and copied the whole answer) per token, which a long thought made slow.
                    if (c.isNotEmpty() || r.isNotEmpty()) {
                        pendC.append(gate.pass(c))
                        pendR.append(r)
                        val now = System.nanoTime()
                        if (now - lastEmit >= 80_000_000L) {
                            lastEmit = now
                            // Taken before it's passed on: if passing it on fails, it isn't passed on again below.
                            val dc = pendC.toString()
                            val dr = pendR.toString()
                            pendC.setLength(0)
                            pendR.setLength(0)
                            onDelta(dc, dr)
                        }
                    }
                }
            } } finally {
                watcher.interrupt()
                // Not while stopping: a call cut short by Stop isn't carried out, it shows as the text it is.
                pendC.append(gate.settle(structured = calls.isNotEmpty() || stop(), offered = offered))
                if (pendC.isNotEmpty() || pendR.isNotEmpty()) {
                    val dc = pendC.toString()
                    val dr = pendR.toString()
                    pendC.setLength(0)
                    pendR.setLength(0)
                    runCatching { onDelta(dc, dr) }
                }
            }
        } catch (e: MediaException) {
            throw e
        } catch (e: Busy) {
            throw e
        } catch (e: Exception) {
            if (!stop()) {
                throw lost("POST", "/v1/chat/completions", e)
            }
        } finally {
            conn.disconnect()
        }
        if (usage > 0 || prompt > 0) synchronized(this) { tokensUsed += usage.coerceAtLeast(0) + prompt.coerceAtLeast(0) }
        // The first piece isn't timed (it's the wait before writing), so it's left out of the count too.
        val counted = if (usage > 0) usage else pieces
        val tokens = counted - 1
        fun after(t: Long) = if (t == 0L) 0.0 else (t - sent) / 1e9
        val fromText = gate.found
        if (fromText != null) ApiLog.add("The Tiiny passed ${if (fromText.calls.size == 1) "a tool call" else "${fromText.calls.size} tool calls"} on as text " +
            "(${fromText.calls.joinToString(", ") { it.name }}) instead of as a call: read from the text and carried out.")
        // 5.8.151: a call that stays on screen as text is said too (29 Dec 2026: "a tool call ended inside the answer
        // text. I couldn't see any warnings in Activity"). Its text isn't logged: it may hold a file's content.
        else if (gate.unread) ApiLog.add("A tool call came as text and couldn't be read as one (not complete, or not a tool of this request): it is shown as it came, and nothing was carried out.", isProblem = true)
        else if (offered.isEmpty() && TextToolCalls.MARK in content) ApiLog.add("A tool call came as text in an answer to a request that offered no tools: it is shown as it came, and nothing was carried out.", isProblem = true)
        return Completion(
            if (fromText == null) content.toString()
            else content.substring(0, content.indexOf(TextToolCalls.MARK)).trimEnd() + (if (fromText.after.isEmpty()) "" else "\n\n" + fromText.after),
            reasoning.toString(),
            fromText?.calls?.map { ToolCall(name = it.name, args = StringBuilder(it.args)) } ?: calls.values.toList(),
            finish, tokens.coerceAtLeast(0), (last - first) / 1e9, alone,
            (sawDone || finish.isNotBlank() || stop()) && (!brokeOff || stop()), after(first), after(firstAnswer), prompt, cached.coerceAtMost(prompt), counted,
        ).also { reuseLine(prompt, cached)?.let { line -> ApiLog.add(line) } }
    }
}

/** A prompt of this many tokens or more gets a line in the log saying how much of it the Tiiny reused. */
const val REUSE_LOGGED_FROM = 4000

/**
 * The log's line on a long prompt (5.8.70): how many of its tokens the Tiiny reused from the request before, by its
 * own count. Reused tokens aren't read again, so the answer starts sooner. Measured first: which requests reuse
 * little is what a later change to the order of the prompts goes by. null for a short prompt or none reported.
 */
fun reuseLine(prompt: Int, cached: Int): String? {
    if (prompt < REUSE_LOGGED_FROM) return null
    val c = cached.coerceIn(0, prompt)
    return "Prompt of ${"%,d".format(java.util.Locale.UK, prompt)} tokens: the Tiiny reused ${"%,d".format(java.util.Locale.UK, c)} of them (${c * 100 / prompt}%) from the request before."
}

/** The text under [key]; null when it's missing or JSON's null (optString turns that into the word "null"). */
internal fun JSONObject.text(key: String): String? = if (isNull(key)) null else optString(key)

/**
 * Waits [ms] in quarter-second steps and asks [stopped] at each (5.8.83). True: the whole wait passed. False: a stop
 * ended it. [sleep] stands in for the real pause in tests.
 */
internal fun busyWait(ms: Long, sleep: (Long) -> Unit = { Thread.sleep(it) }, stopped: () -> Boolean): Boolean {
    var left = ms
    while (left > 0) {
        if (stopped()) return false
        val step = minOf(250L, left)
        sleep(step)
        left -= step
    }
    return !stopped()
}
