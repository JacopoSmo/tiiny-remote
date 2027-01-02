package app.tiinyremote

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** [busy]: the Tiiny took the connection but didn't answer in time (a test or a long answer keeps it busy). */
class TiinyException(val kind: Kind, message: String, val busy: Boolean = false) : Exception(message) {
    enum class Kind { LOCKED, UNAUTHORIZED, UNREACHABLE, NOT_FOUND, HTTP }
}

/** States of an installed model, never a download (whatever list they appear in). */
private val INSTALLED_STATES = setOf("downloaded", "running", "loading", "unloading", "starting", "stopping", "stopped", "ready", "loaded", "idle", "busy")

/**
 * The Tiiny's own HTTP API on port 80, called the same way Tiiny Studio calls it
 * (Bearer key; 502 on every route means the device is locked after a restart).
 */
class TiinyApi(private val url: String, private val key: String) {
    private val base = normalize(url)

    companion object {
        /** The answer of GET …/update read into an [UpdateCheck] (also when it comes wrapped in "data"). */
        internal fun updateCheckOf(answer: JSONObject): UpdateCheck {
            val o = answer.optJSONObject("data") ?: answer
            fun s(k: String) = if (o.isNull(k)) "" else o.optString(k)
            fun n(k: String) = if (o.has(k) && !o.isNull(k)) o.optLong(k).takeIf { it > 0 } else null
            return UpdateCheck(o.optBoolean("need_update", false), s("local_version"), s("cloud_version"),
                if (o.has("disk_ok") && !o.isNull("disk_ok")) o.optBoolean("disk_ok") else null, n("required_bytes"), n("available_bytes"))
        }

        /** The model list as last read, per Tiiny (and key): its time and the answer (5.8.21). */
        private val shared = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Catalog>>()

        /** A model was loaded or unloaded: the next list is asked anew. */
        fun invalidate() = shared.clear()

        /** The full model list is written to the log once per app start, to help debugging. */
        @Volatile
        private var catalogLogged = false
        /** The Store list last written to the log: written again only when it changes. */
        @Volatile private var storeLogged = 0

        /**
         * The last failure of the checks made every few seconds. The same failure again isn't logged: while the Tiiny
         * is offline or locked for hours it would push everything else out of the log.
         */
        @Volatile
        private var lastRoutineProblem: String? = null
        private val routineSaid = java.util.concurrent.ConcurrentHashMap<String, Long>()

        fun normalize(url: String): String {
            var u = url.trim().trimEnd('/')
            if (u.endsWith("/v1")) u = u.removeSuffix("/v1").trimEnd('/')
            if (!u.startsWith("http://") && !u.startsWith("https://")) u = "http://$u"
            return u
        }

        /** Same encoding as Tiiny Studio: everything but letters, digits and _.-~ becomes %XX (per UTF-8 byte). */
        fun quote(id: String): String {
            val sb = StringBuilder()
            for (b in id.toByteArray(Charsets.UTF_8)) {
                val c = b.toInt() and 0xFF
                val ch = c.toChar()
                if (c < 128 && (ch.isLetterOrDigit() || ch in "_.-~")) sb.append(ch)
                else sb.append('%').append(String.format(Locale.ROOT, "%02X", c))
            }
            return sb.toString()
        }
    }

    /** `routine` marks the status checks made every few seconds: those are logged only when they fail. */
    private fun call(
        method: String,
        path: String,
        body: JSONObject? = null,
        timeoutSec: Int = 15,
        routine: Boolean = false,
    ): Pair<Int, String> {
        val conn = try {
            URL(base + path).also { u ->
                if (!Net.plainOk(u)) throw TiinyException(
                    TiinyException.Kind.UNREACHABLE,
                    "The Tiiny's address: plain http only goes to private addresses (your home network, the VPN), and ${u.host} isn't one: use https://, or the VPN and the home address.",
                )
                HomeGuard.refusal(u)?.let { throw TiinyException(TiinyException.Kind.UNREACHABLE, it) }
            }.let { Direct.open(it) } as HttpURLConnection
        } catch (e: TiinyException) {
            throw e
        } catch (e: MediaException) {
            throw TiinyException(TiinyException.Kind.UNREACHABLE, e.message ?: "Couldn't find the Tiiny")
        } catch (e: Exception) {
            throw TiinyException(TiinyException.Kind.UNREACHABLE, "Invalid Tiiny address: $base")
        }
        try {
            conn.requestMethod = method
            conn.connectTimeout = 8000
            conn.readTimeout = timeoutSec * 1000
            conn.setRequestProperty("Authorization", "Bearer $key")
            conn.setRequestProperty("Accept", "application/json")
            if (body != null) {
                val bytes = body.toString().toByteArray(Charsets.UTF_8)
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { it.write(bytes) }
            } else if (method == "POST") {
                conn.doOutput = true
                conn.setFixedLengthStreamingMode(0)
                conn.outputStream.close()
            }
            val code = conn.responseCode
            val stream = if (code >= 400) conn.errorStream else conn.inputStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (routine && code in 200..299) {
                lastRoutineProblem = null
            } else if (!routine || lastRoutineProblem != "$method $path $code") {
                if (routine) lastRoutineProblem = "$method $path $code"
                val sent = if (body != null) "\n  sent: $body" else ""
                ApiLog.add("$method $base$path$sent\n  -> HTTP $code: ${text.take(1500)}")
            }
            return code to text
        } catch (e: Exception) {
            // Network errors (and anything unexpected) become one readable error instead of a crash.
            val problem = "$method $path ${e.javaClass.simpleName}"
            // A routine check (the model list, every few seconds) that times out while the Tiiny is busy: said at most
            // every 10 minutes per check, not each time between two answers that came.
            val now = System.currentTimeMillis()
            if (!routine || (lastRoutineProblem != problem && now - (routineSaid[problem] ?: 0L) > 600_000L)) {
                if (routine) { lastRoutineProblem = problem; routineSaid[problem] = now }
                ApiLog.add("$method $base$path\n  -> ${e.javaClass.simpleName}: ${e.message}" +
                    if (routine && (e is java.net.SocketTimeoutException || e is java.net.ConnectException)) "\n  (a routine check: the Tiiny was busy, restarting or slow to answer, or the phone had just left the home network)" else "")
            }
            // Connected, but no answer in time: busy, not gone (a connection that fails says "failed to connect").
            val busy = e is java.net.SocketTimeoutException && e.message?.contains("connect", ignoreCase = true) != true
            throw TiinyException(
                TiinyException.Kind.UNREACHABLE,
                if (busy) "The Tiiny is busy and didn't answer in time; it's still connected."
                else "Can't reach the Tiiny at $base (${e.message ?: e.javaClass.simpleName}). " +
                    "Check the address, and that you're on your home Wi-Fi or your VPN (WireGuard or Tailscale).",
                busy,
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun json(res: Pair<Int, String>): JSONObject {
        val (code, text) = res
        when {
            code == 502 -> throw TiinyException(
                TiinyException.Kind.LOCKED,
                "The Tiiny is locked after a restart.",
            )
            code == 401 || code == 403 -> throw TiinyException(
                TiinyException.Kind.UNAUTHORIZED,
                "The Tiiny rejected the API key. Copy it again from TiinyOS → Settings → API Key.",
            )
            code == 404 -> throw TiinyException(
                TiinyException.Kind.NOT_FOUND,
                errorText(text),
            )
            code !in 200..299 -> throw TiinyException(
                TiinyException.Kind.HTTP,
                "HTTP $code: ${errorText(text)}",
            )
        }
        val t = text.trim()
        if (t.isEmpty()) return JSONObject()
        return try {
            if (t.startsWith("[")) JSONObject().put("data", JSONArray(t)) else JSONObject(t)
        } catch (e: Exception) {
            throw TiinyException(TiinyException.Kind.HTTP, "Unexpected answer (not JSON): ${t.take(120)}")
        }
    }

    private fun errorText(text: String): String {
        val t = text.trim()
        return try {
            val o = JSONObject(t)
            o.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
                ?: o.optString("detail").takeIf { it.isNotBlank() }
                ?: o.optString("message").takeIf { it.isNotBlank() }
                ?: t.take(200)
        } catch (e: Exception) {
            t.take(200)
        }
    }

    /**
     * Installed models with live status: running, loading (pending) or stopped.
     * One answer shared (5.8.21): asked twice within 2 seconds (the Models page, the chat, a helper check), the
     * Tiiny is asked once. A load or unload is a few seconds at least, so nothing that waits for one misses it.
     */
    fun catalog(): Catalog {
        val k = base + "|" + key.hashCode()
        shared[k]?.let { (at, c) -> if (System.currentTimeMillis() - at < 2_000) return c }
        return catalogNow().also { shared[k] = System.currentTimeMillis() to it; ModelFresh.seen(it.models) }
    }

    private fun catalogNow(): Catalog {
        val inst = json(call("GET", "/api/v1/models/?including_downloading=false", routine = true))
        val run = json(call("GET", "/api/v1/models/running", routine = true))
        if (!catalogLogged) {
            catalogLogged = true
            // One short line per model (id, type, state, NPU share): the store texts would fill the shared log.
            val arr = inst.optJSONArray("data") ?: JSONArray()
            val lines = (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { m -> "${m.optString("id")} · ${m.optString("type")} · ${m.optString("status")} · ${m.optInt("npu_usage")}% NPU" }
            }
            // Logged again only when the models themselves change (5.8.25: a model's state or NPU share changing
            // wrote all the lines again at nearly every start).
            val which = (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { m -> m.optString("id") + "|" + m.optString("type") } }.sorted()
            if (LogKeep.changed("models", which.hashCode(), "Model list as the Tiiny")) ApiLog.add("Model list as the Tiiny reports it (${lines.size}):\n" + lines.joinToString("\n"))
        }

        val instances = run.optJSONObject("instances") ?: JSONObject()
        val running = instances.optJSONArray("running") ?: JSONArray()
        val runningById = HashMap<String, JSONObject>()
        for (i in 0 until running.length()) {
            val r = running.optJSONObject(i) ?: continue
            r.optString("model_id").takeIf { it.isNotEmpty() }?.let { runningById[it] = r }
        }
        val pending = HashSet<String>()
        instances.optJSONArray("pending")?.let { arr ->
            for (i in 0 until arr.length()) {
                val p = arr.opt(i)
                if (p is JSONObject) p.optString("model_id").takeIf { it.isNotEmpty() }?.let { pending.add(it) }
                else if (p is String) pending.add(p)
            }
        }
        run.optJSONArray("pending")?.let { arr ->
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotEmpty() }?.let { pending.add(it) }
        }

        val data = inst.optJSONArray("data") ?: JSONArray()
        val models = ArrayList<ModelInfo>()
        for (i in 0 until data.length()) {
            val m = data.optJSONObject(i) ?: continue
            val id = m.optString("id")
            if (id.isEmpty()) continue
            val r = runningById[id]
            // In the running list but not done yet (its instance still starting, progress under 100): loading (5.8.21).
            val prog = r?.optDouble("progress")?.takeIf { !it.isNaN() }
            val starting = r != null && (r.optString("status").let { it.isNotBlank() && it != "null" && !it.equals("running", true) } || (prog != null && prog < 100))
            val status = when {
                r != null && !starting -> "running"
                r != null || id in pending -> "loading"
                else -> "stopped"
            }
            // Short, without the maker: since TiinyOS 1.1.0 some display names are the full id ("empero-ai/Qwythos-…").
            val display = (m.optString("display_name").takeIf { it.isNotBlank() && it != "null" } ?: id).substringAfterLast('/')
            models.add(
                ModelInfo(
                    id = id,
                    name = display,
                    type = m.optString("type").takeIf { it != "null" } ?: "",
                    npuUsage = m.optDouble("npu_usage").takeIf { !it.isNaN() },
                    loadTimeSec = m.optDouble("load_time").takeIf { !it.isNaN() }?.toInt(),
                    status = status,
                    loadProgress = prog?.toInt()?.takeIf { status == "loading" },
                    busy = r != null && r.optInt("active_request_count", 0) > 0,
                    input = m.optString("input").takeIf { it != "null" } ?: "",
                    supported = m.optJSONArray("supported")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList(),
                    desc = m.optString("desc").takeIf { it != "null" } ?: "",
                    thinkingSupported = m.optJSONObject("thinking")?.optBoolean("supported", false) ?: false,
                    thinkingToggleable = m.optJSONObject("thinking")?.optBoolean("toggleable", false) ?: false,
                    fullName = display,
                    needUpdate = m.optBoolean("need_update", false),
                    versionLabel = m.optString("version_label").takeIf { it != "null" } ?: "",
                    sizeBytes = m.optLong("total_size", m.optLong("size", 0)),
                    contextWindow = m.optInt("context_window", 0).takeIf { it > 0 },
                )
            )
        }
        return Catalog(models)
    }

    /** Calls /api/v1/models/{id}{suffix}, with the id encoded like Tiiny Studio does (Qwen/X becomes Qwen%2FX). */
    private fun modelCall(method: String, id: String, suffix: String, body: JSONObject? = null, timeoutSec: Int): JSONObject =
        json(call(method, "/api/v1/models/${quote(id)}$suffix", body, timeoutSec))

    fun plan(id: String): Plan {
        val p = try {
            modelCall("GET", id, "/unload_candidate", timeoutSec = 30)
        } catch (e: TiinyException) {
            // The room check is only a courtesy: if it fails for another reason than an unknown model, just try the load.
            if (e.kind == TiinyException.Kind.HTTP) {
                ApiLog.add("unload_candidate failed (${e.message}); loading without the room check")
                return Plan(false, null, null, null, null, null)
            }
            throw e
        }
        return parsePlan(p)
    }

    // ---------- the Model Store and downloads (the Tiiny downloads over its own Wi-Fi) ----------

    /** Answers 2xx or throws the usual readable error. */
    private fun ok(res: Pair<Int, String>): String {
        if (res.first !in 200..299) json(res)
        return res.second
    }

    fun store(): List<StoreModel> {
        val t = ok(call("GET", "/api/v1/models/online_models", timeoutSec = 30, routine = true)).trim()
        val arr = if (t.startsWith("[")) JSONArray(t) else JSONObject(t).optJSONArray("data") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val m = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = m.optString("model_id").ifBlank { m.optString("id") }
            if (id.isBlank()) return@mapNotNull null
            val tags = m.optJSONArray("tags")
            val tagSize = (0 until (tags?.length() ?: 0)).maxOfOrNull { tags!!.optJSONObject(it)?.optLong("size", 0) ?: 0 } ?: 0
            fun str(k: String) = m.optString(k).takeIf { it != "null" } ?: ""
            StoreModel(
                id = id,
                name = str("display_name").ifBlank { str("name") }.ifBlank { id.substringAfterLast('/') },
                type = str("type"),
                params = str("params"),
                npuUsage = m.optDouble("npu_usage").takeIf { !it.isNaN() },
                sizeBytes = maxOf(tagSize, m.optLong("total_size", 0), m.optLong("size", 0)),
                desc = str("desc"),
                input = str("input"),
                output = str("output"),
                supported = m.optJSONArray("supported")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList(),
                thinks = m.optJSONObject("thinking")?.optBoolean("supported", false) ?: false,
                versionLabel = str("version_label"),
                contextWindow = m.optInt("context_window", 0).takeIf { it > 0 },
            )
        }.also { list ->
            // The Store as the Tiiny offers it, one line per model (no descriptions: they'd fill the shared log);
            // logged when it's loaded, again only when it has changed.
            val lines = list.map { m ->
                listOfNotNull(
                    m.id, m.type.ifBlank { null }, m.params.ifBlank { null },
                    m.npuUsage?.let { "${Math.round(it)}% NPU" },
                    if (m.sizeBytes > 0) gbOf(m.sizeBytes) else null,
                    m.contextWindow?.let { "${it / 1024}k context" },
                    if (m.thinks) "thinks" else null,
                    m.supported.takeIf { it.isNotEmpty() }?.joinToString(", "),
                    m.versionLabel.ifBlank { null },
                ).joinToString(" · ")
            }
            val key = lines.hashCode()
            if (key != storeLogged) {
                storeLogged = key
                if (LogKeep.changed("store", key, "Store as the Tiiny")) ApiLog.add("Store as the Tiiny offers it (${lines.size}):\n" + lines.joinToString("\n"), "Models")
            }
        }
    }

    /** Models being downloaded or paused, from the full list (including_downloading=true). */
    fun downloads(): List<Download> {
        val o = json(call("GET", "/api/v1/models/?including_downloading=true", timeoutSec = 15, routine = true))
        val data = o.optJSONArray("data") ?: JSONArray()
        return (0 until data.length()).mapNotNull { i ->
            val m = data.optJSONObject(i) ?: return@mapNotNull null
            val st = m.optString("status").trim()
            val state = st.lowercase()
            // Only real downloads. An installed model has its own states here too ("running" while loaded): taking
            // those for downloads put loaded models in the list, and "Cancel" deleted them from the Tiiny.
            if (state.isBlank() || state == "null" || state in INSTALLED_STATES) return@mapNotNull null
            val progress = m.optDouble("progress").takeIf { !it.isNaN() }
            if (!DOWNLOAD_STATE.containsMatchIn(state) && (progress == null || progress >= 100)) return@mapNotNull null
            val id = m.optString("id").ifBlank { m.optString("model_id") }
            if (id.isBlank() || id == "null") return@mapNotNull null
            Download(
                id,
                m.optString("display_name").takeIf { it.isNotBlank() && it != "null" } ?: id.substringAfterLast('/'),
                st,
                progress,
            )
        }
    }

    /** Starts (or resumes) downloading a model; for an installed one with an update, fetches the new version. */
    fun download(id: String) {
        ok(call("POST", "/api/v1/models/${quote(id)}/download", JSONObject(), 60)) // the device expects an empty JSON body
    }

    /** What the Tiiny says about updating a model before anything starts: versions, and its own check of the room. */
    class UpdateCheck(val needUpdate: Boolean, val local: String, val cloud: String, val diskOk: Boolean?, val required: Long?, val available: Long?)

    /**
     * GET …/update (Tiiny's developer pages, Models & Inference → Check for updates; read 20 Dec 2026): whether a newer
     * version is out and whether there is enough disk space. It reads the store list the Tiiny has and changes nothing.
     * Offline, or the model gone from the store: need_update false, the rest null.
     */
    fun updateCheck(id: String): UpdateCheck {
        return updateCheckOf(json(call("GET", "/api/v1/models/${quote(id)}/update", timeoutSec = 15)))
    }

    /** The Tiiny's own refusals of an update (its developer pages): the installed model is left in place. */
    private val UPDATE_REFUSALS = mapOf(
        "STORE_UNAVAILABLE" to "the Tiiny can't reach the Model Store right now",
        "STORE_ENTRY_NOT_FOUND" to "the model is no longer in the Model Store",
        "MODEL_NOT_AVAILABLE_ON_DEVICE" to "this Tiiny can't run the new version",
        "INSUFFICIENT_DISK_SPACE" to "not enough room on the Tiiny for the new version",
    )

    /**
     * Starts a model's update. POST …/update is the documented route (Tiiny's developer pages, read 20 Dec 2026): the
     * Tiiny checks that the update can go ahead, and only then removes the installed version and downloads the new one.
     * An older service without it (404 or 405 with none of its own refusals) gets the routes tried before; each answer
     * is logged. Returns which one started it, or throws when none did.
     */
    fun update(id: String): String {
        val q = quote(id)
        val tries = listOf(
            "POST /api/v1/models/$q/update" to JSONObject(),
            "POST /api/v1/models/$q/upgrade" to JSONObject(),
            "POST /api/v1/models/$q/download?update=true" to JSONObject().put("update", true),
            "POST /api/v1/models/$q/download?force=true" to JSONObject().put("force", true),
        )
        val answers = mutableListOf<String>()
        for ((route, body) in tries) {
            val (method, path) = route.split(' ', limit = 2)
            val res = try {
                call(method, path, body, 60)
            } catch (e: Exception) {
                // Not answered (a timeout): the Tiiny may have started it all the same, so no second route is tried
                // (that could start a second, or a forced, download). The downloads list shows what's going on.
                ApiLog.add("Update $id: no answer from ${path.substringAfter("/models/$q")} (${e.message}); not trying other routes", "Models", isProblem = true)
                throw IllegalStateException("The Tiiny didn't answer in time; the update may have started. Watch the downloads.")
            }
            val already = res.second.contains("already downloaded", true)
            answers.add("${path.substringAfter("/models/$q")}: HTTP ${res.first}${if (already) " (already downloaded)" else ""}")
            val said = runCatching { JSONObject(res.second) }.getOrNull()
            // One of the Tiiny's own refusals (5.8.77): said as it is, the model stays, and no other route is tried
            // (a 404 "no longer in the store" went on to the forced download before).
            val refusal = (said?.optJSONObject("error")?.optString("code")?.takeIf { it.isNotBlank() } ?: said?.optString("code").orEmpty()).let { UPDATE_REFUSALS[it] }
            if (res.first !in 200..299 && refusal != null) {
                ApiLog.add("Update $id: the Tiiny refused (${answers.last()}): $refusal; the installed version stays", "Models", isProblem = true)
                throw IllegalStateException("The Tiiny didn't start the update: $refusal. The installed version stays.")
            }
            // HTTP 200 with "code": 500 in the body (5.8.77, the same pages): the old version is removed but the new
            // download couldn't start. Before, this counted as started.
            if (res.first in 200..299 && said?.optInt("code", 0) == 500) {
                ApiLog.add("Update $id: the Tiiny removed the installed version but couldn't start the download (${res.second.take(200)})", "Models", isProblem = true)
                throw IllegalStateException("The Tiiny removed the installed version but couldn't start the new download. Download it again from the Store.")
            }
            if (res.first in 200..299 && !already) {
                ApiLog.add("Update $id started via ${path.substringAfter("/models/$q")} (tried: ${answers.joinToString("; ")})", "Models")
                return path
            }
            // Only a route the Tiiny doesn't have (404, 405) or "already downloaded" moves on to the next.
            if (!already && res.first != 404 && res.first != 405) break
        }
        ApiLog.add("Update $id: the Tiiny started no update (tried: ${answers.joinToString("; ")})", "Models", isProblem = true)
        // Why, by what it answered (5.8.112: every such end said "already downloaded", also after an HTTP 500 or four 404s).
        val why = if (answers.any { "already downloaded" in it }) "it says the model is already downloaded" else "its answer: ${answers.last().substringAfter(": ")}"
        throw IllegalStateException("The Tiiny didn't start the update ($why). Updating it in TiinyOS works meanwhile.")
    }

    fun pauseDownload(id: String) {
        ok(call("POST", "/api/v1/models/${quote(id)}/pause_download", JSONObject(), 30))
    }

    /** Deletes a downloaded model (or a partly downloaded one) from the Tiiny. */
    fun delete(id: String) {
        ok(call("DELETE", "/api/v1/models/${quote(id)}", null, 60))
    }

    /** Switches the Tiiny off (as the TiinyOS app's "Shut down"); it goes off about 10 s later. */
    fun shutdown() = power("shutdown")

    /** Restarts the Tiiny; afterwards it's locked until unlocked again. */
    fun reboot() = power("reboot")

    /**
     * Power off or restart. Since TiinyOS 1.1.0 (service 0.1.60) through the upgrade service's v2 routes, and only
     * when it allows it (it can refuse, during an update say); the old /api/v1/sys/… routes answer 404 there. Before
     * 1.1.0 the v2 service is missing (404) and the old route works. Found in Tiiny Studio's device notes.
     */
    private fun power(action: String) {
        val dev = call("GET", "/upgrade/api/v2/device", timeoutSec = 10)
        if (dev.first == 404) {
            ok(call("POST", "/api/v1/sys/$action/", JSONObject(), 20)) // the slash at the end is needed
            return
        }
        val allowed = runCatching { JSONObject(ok(dev)).optJSONObject("data")?.optJSONArray("allowed_actions") }.getOrNull()
        if (allowed != null && (0 until allowed.length()).none { allowed.optString(it) == action })
            throw TiinyException(TiinyException.Kind.HTTP, "The Tiiny doesn't allow ${if (action == "reboot") "a restart" else "powering off"} right now (an update may be running). Try again in a while.")
        ok(call("POST", "/upgrade/api/v2/device/$action", null, 20))
    }

    /** Starts loading; the device answers once the load is accepted and finishes in the background. */
    fun launch(id: String) {
        NpuGate.awaitQuiet(id) // not while a model is writing (see NpuGate)
        AppStops.clear(id) // loaded anew (Always ready too, 5.8.85): if the Tiiny drops it, that is said
        // By the streaming route (5.8.72): it gives the Tiiny's reason when a load fails. Refused, or not reached
        // before any event: the plain route, whose answer and errors the app knows.
        val start = runCatching { LoadStream.start(DeviceClient(url, key), id) }.getOrNull()
        // A refusal is said at once (5.8.73: 5.8.72 took the stream's first event for "accepted").
        start?.refused?.let { why -> invalidate(); throw TiinyException(TiinyException.Kind.HTTP, "${id.substringAfterLast('/')} wasn't loaded: $why.") }
        if (start?.streamed != true) modelCall("POST", id, "/launch", JSONObject().put("model_id", id), timeoutSec = 120)
        invalidate()
    }

    fun stop(id: String) {
        modelCall("POST", id, "/stop", timeoutSec = 120)
        invalidate()
    }

    /** Unloads every model in one go (TiinyOS's "unload all"). */
    fun unloadAll() {
        ok(call("POST", "/api/v1/models/unload_all", JSONObject(), 180))
        invalidate()
    }

    /** Ends every chat answer the Tiiny is writing, whoever asked; the models stay loaded (TiinyOS's "interrupt all").
     * Only chat answers: images, video, OCR, 3D and downloads go on (Tiiny support, 21 Dec 2026). */
    fun interruptAll() {
        ok(call("POST", "/api/v1/models/interrupt_all", JSONObject(), 30))
        invalidate()
    }
}
internal val CREATE_CALL = Regex("^(GET|POST|DELETE|PUT) /v1/")
private val THINK_BLOCK = Regex("(?s)<think>.*?</think>")

/**
 * An answer without the model's thinking: <think>…</think> taken out, a closing </think> without its opening one (the
 * template opened it) with all before it, and an unclosed <think> (cut off) to the end.
 */
internal fun String.withoutThinking(): String =
    replace(THINK_BLOCK, "")
        .let { t -> if ("</think>" in t) t.substringAfterLast("</think>") else t }
        .let { t -> t.indexOf("<think>").let { if (it >= 0) t.substring(0, it) else t } }
