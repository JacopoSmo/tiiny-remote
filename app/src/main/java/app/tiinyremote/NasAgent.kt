package app.tiinyremote

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

// The NAS agent's client: the encrypted link, jobs, backups, temperatures.
/**
 * The NAS agent (a small service in Docker on your NAS, see nas-agent/ on GitHub): it gets the NAS automations and the
 * connectors from here, runs them around the clock, and keeps their results for the app to fetch.
 */
object NasAgent {
    /**
     * Which app this is for the NAS: "normal", or "exp" for Tiiny Remote Exp. Agent 1.5 and newer keep each app's
     * automations, connectors and results apart, so the two apps no longer overwrite each other on the same NAS.
     */
    @Volatile var app = "normal"
        private set

    fun init(ctx: Context) {
        app = if (ctx.packageName.endsWith(".exp")) "exp" else "normal"
        pins = ctx.getSharedPreferences("agent_tls", Context.MODE_PRIVATE)
    }

    private const val REFUSED = "The NAS agent refused the token: it must be exactly the agent's token (on the NAS: after 🔑 New key, " +
        "sudo docker exec tiiny-agent cat /data/token, else grep AGENT_TOKEN ~/tiiny-agent/docker-compose.yml)."

    // ---- The encrypted link (agent 1.7+): the agent makes its own certificate; the app trusts the one it meets first
    // and from then on only that one (pinned), so the token and the settings travel encrypted on the home network.
    private var pins: android.content.SharedPreferences? = null

    private fun hostKey(base: String) = URL(base).let { "${it.host}:${if (it.port > 0) it.port else 8765}" }

    /** The pinned certificate's fingerprint (SHA-256), shortened for showing; null before the first encrypted contact. */
    fun pinOf(c: Connectors): String? = runCatching { pins?.getString(hostKey(c.nasUrl.trim()), null) }.getOrNull()
        ?.chunked(2)?.take(8)?.joinToString(":")?.uppercase()

    /** Forget an email server's pinned certificate (Proton Bridge set up anew): the next contact pins the new one. */
    fun forgetMailPin(b: Mailbox) = runCatching {
        val key = "imap:${b.host.trim().lowercase()}:${b.port}"
        pins?.edit()?.remove(key)?.apply()
        Tls.forget(key) // a new handshake (no reused session or connection), so the next Test pins anew
    }

    /** Forget the pinned certificate (after setting up the agent again): the next contact pins the new one. */
    fun forgetPin(c: Connectors) {
        runCatching {
            val key = hostKey(c.nasUrl.trim())
            pins?.edit()?.remove(key)?.remove("$key#next")?.apply()
            Tls.forget(key)
        }
    }

    internal class PinTrust(val key: String, val label: String = "NAS agent") : javax.net.ssl.X509TrustManager {
        override fun checkClientTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) =
            throw java.security.cert.CertificateException("not a server")
        override fun checkServerTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) {
            val fp = java.security.MessageDigest.getInstance("SHA-256").digest(chain[0].encoded).joinToString("") { "%02x".format(it) }
            val p = pins ?: throw java.security.cert.CertificateException("no store")
            val known = p.getString(key, null)
            val next = p.getString("$key#next", null)
            if (known == null) {
                p.edit().putString(key, fp).apply()
                ApiLog.add("$label: encrypted link set up; certificate pinned (${fp.take(16)}…)", "Automate")
            } else if (next != null && next == fp) {
                // The new key (🔑 New key): the agent shows it now, so it's the pinned one from here on.
                p.edit().putString(key, fp).remove("$key#next").apply()
                ApiLog.add("$label: the new certificate is in use and pinned (${fp.take(16)}…)", "Automate")
            } else if (known != fp) {
                throw java.security.cert.CertificateException("pinned certificate differs")
            }
        }
        override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = arrayOf()
    }

    private const val CHANGED = "The NAS agent's certificate has changed, so the app stopped (someone could be posing as your NAS). " +
        "If you set the agent up again, or made a 🔑 New key in another app, tap \"Forget certificate\" under Automate → Connectors → NAS agent."

    /** One instance for every request: connections are pooled by it, so a new one each time meant a new handshake each time. */
    private val ANY_NAME = javax.net.ssl.HostnameVerifier { _, _ -> true }

    /**
     * A connection to the agent: always encrypted with its pinned certificate. (Agents before 1.7, without TLS, were
     * asked plainly until 5.6; that fallback could be forced by someone in between and is gone.)
     */
    private fun open(c: Connectors, method: String, path: String, timeoutSec: Int): HttpURLConnection {
        if (!c.nasReady) throw MediaException("The NAS agent isn't set up: Automate → Connectors → NAS agent.")
        // Spaces or a line break copied along with the address or the token would break the request.
        val base = c.nasUrl.trim().trimEnd('/')
        if (!base.startsWith("http://") && !base.startsWith("https://")) throw MediaException("The NAS agent's address must start with http:// (e.g. http://192.168.3.10:8765).")
        val key = hostKey(base)
        val conn = run {
            (URL("https://" + base.substringAfter("://") + path).openConnection() as javax.net.ssl.HttpsURLConnection).apply {
                sslSocketFactory = Tls.factoryFor(key, PinTrust(key), "NAS agent")
                hostnameVerifier = ANY_NAME // the pinned certificate is the check
            }
        }
        conn.connectTimeout = 8_000
        conn.readTimeout = timeoutSec * 1000
        conn.requestMethod = method
        conn.setRequestProperty("Authorization", "Bearer ${tokenOrWhy(c.nasToken)}")
        conn.setRequestProperty("Accept", "application/json")
        // One request, one connection (5.8.29). Agent 2.9.9 answered and then left the connection open; the phone
        // kept it to use again, sent the next request into it, and waited 15 s for an answer that never came
        // ("timeout", most of all for a request right after another: removing a job after reading its result).
        conn.setRequestProperty("Connection", "close")
        // Which app asks, in a header: agents before 1.5 ignore it (a ?app= in the address made them answer 404).
        conn.setRequestProperty("X-Tiiny-App", app)
        return conn
    }

    /**
     * The token as sent; one with a space or line break in it (a pasted command, two lines) stops here, so the
     * HTTP library's error, which quotes the whole header, never puts it in the log.
     */
    fun tokenOrWhy(token: String): String {
        val t = token.trim()
        if (t.any { it.code !in 0x21..0x7e }) throw MediaException(TOKEN_WHY)
        return t
    }

    const val TOKEN_WHY = "The token has a space or line break in it: that looks like the command, not the token. Run the " +
        "command on the NAS and paste only the line it prints."

    /** Since when the agent at an address hasn't been reached (cleared by its next answer); for [silent]. */
    private val unreachedSince = java.util.concurrent.ConcurrentHashMap<String, Long>()
    internal const val SILENT_MS = 3 * 60_000L

    /** Not reached for [SILENT_MS] or more. */
    internal fun silentFor(unreachedSince: Long?, now: Long): Boolean = unreachedSince != null && now - unreachedSince >= SILENT_MS

    /**
     * The agent hasn't been reached for three minutes (5.8.76): the phone then tells the alerts itself. Before, the
     * phone stayed quiet for as long as it had once learnt that the agent tells them, also with the NAS switched off.
     */
    fun silent(c: Connectors): Boolean = silentFor(unreachedSince[c.nasUrl.trim()], System.currentTimeMillis())

    /** The agent's version out of its "Server" header ("TiinyRemoteNasAgent/2.9.36 Python/3.13.1"); null: not the agent's. */
    internal fun agentOf(server: String?): String? =
        server?.let { Regex("TiinyRemoteNasAgent/([0-9][0-9A-Za-z.]*)").find(it)?.groupValues?.get(1) }

    private fun call(c: Connectors, method: String, path: String, body: JSONObject? = null, timeoutSec: Int = 15, log: Boolean = true, goneOk: Boolean = false): Pair<Int, String> {
        val base = c.nasUrl.trim().trimEnd('/')
        val conn = open(c, method, path, timeoutSec)
        val began = System.currentTimeMillis()
        try {
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = conn.responseCode
            unreachedSince.remove(c.nasUrl.trim()) // it answered, whatever it said
            // The agent names its version in every answer's "Server" header: kept for the log's first line (5.8.93).
            // It was kept from /status alone, asked by the unlock check and the System test: after a start of the
            // app without those, the line had no agent version (22 Dec 2026, 14:26).
            agentOf(conn.getHeaderField("Server"))?.let { StateLine.agent = it }
            val text = (if (code >= 400) conn.errorStream else conn.inputStream)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
            // Deleting what is gone already isn't a failure (5.8.44: a second tap on ✕ was logged as one).
            if (code == 404 && goneOk) {
                if (log) ApiLog.add("NAS agent: $method $path -> HTTP 404: gone already", "Automate", isProblem = false)
                return code to text
            }
            // Quiet calls (the background ones) say a failure once, until it changes or clears (5.8.21).
            if (log) ApiLog.add("NAS agent: $method $path -> HTTP $code", "Automate", isProblem = code >= 400)
            else if (code >= 400 && code != 404 && code != 429) ApiLog.once("nas:$method ${path.substringBefore('?')}", "NAS agent: $method $path -> HTTP $code", "Automate", isProblem = true)
            else ApiLog.cleared("nas:$method ${path.substringBefore('?')}")
            if (code == 401) throw MediaException(REFUSED)
            if (code == 404 && !log) throw MediaException("The NAS agent answered HTTP 404.")
            if (code == 426) throw MediaException("The NAS agent only takes the encrypted link, and this connection wasn't encrypted. Tap Test again; if it stays, tap \"Forget certificate\" in Connectors → NAS agent.")
            // The agent's own reason where it gives one (e.g. "try again in 5 minutes"); HTTP 429 kept in it for callers.
            if (code >= 400) throw MediaException(
                runCatching { JSONObject(text).optString("error") }.getOrNull()?.takeIf { it.isNotBlank() && code != 404 }
                    ?.let { "The NAS agent: $it" + (if (code == 429) " (HTTP 429)" else "") } ?: "The NAS agent answered HTTP $code.",
            )
            return code to text
        } catch (e: java.io.IOException) {
            if (generateSequence<Throwable>(e) { it.cause }.take(6).any { it.message?.contains("pinned certificate differs") == true }) {
                ApiLog.add("NAS agent: the certificate differs from the pinned one: stopped", "Automate", isProblem = true)
                throw MediaException(CHANGED)
            }
            // Android reports a 401 without a login challenge as an error of its own: it's the token, not the network.
            if (e.message?.contains("authentication challenge", true) == true) {
                ApiLog.add("NAS agent: $method $path -> HTTP 401 (token refused)", "Automate", isProblem = true)
                throw MediaException(REFUSED)
            }
            // Quiet checks (the background sync, away from home say) don't fill the log with "not reachable".
            // With how long it took (5.8.29): about 8 s is the connection not coming about, the request's own limit
            // ($timeoutSec s here) is the agent taking the request and not answering in time.
            if (log) ApiLog.add("NAS agent: $method $path -> ${e.javaClass.simpleName}: ${e.message} (after ${(System.currentTimeMillis() - began) / 1000} s; limit $timeoutSec s)", "Automate", isProblem = true)
            unreachedSince.putIfAbsent(c.nasUrl.trim(), System.currentTimeMillis())
            throw MediaException("The NAS agent can't be reached at $base (${e.message ?: e.javaClass.simpleName}). Is the address right, and the container running?")
        } finally {
            conn.disconnect()
        }
    }

    /** The agent's /status, read only (the system test). */
    fun status(c: Connectors): JSONObject = JSONObject(call(c, "GET", "/status", log = false).second).also { o ->
        o.optString("version").takeIf { it.isNotBlank() }?.let { StateLine.agent = it }
        MemLearn.fromNas(o.optJSONObject("memory")) // what the agent saw models take while they worked for it (2.9.31)
        Timings.fromNas(o.optJSONObject("loads"))   // and how long its loads took (2.9.32)
    }

    fun test(c: Connectors): String {
        val (_, t) = call(c, "GET", "/status")
        val o = JSONObject(t)
        MemLearn.fromNas(o.optJSONObject("memory"))
        Timings.fromNas(o.optJSONObject("loads"))
        o.optJSONArray("features")?.let { a -> known[c.nasUrl.trim()] = (0 until a.length()).map { a.optString(it) }.toSet() to System.currentTimeMillis() }
            ?: run { known[c.nasUrl.trim()] = emptySet<String>() to System.currentTimeMillis() }
        val why = o.optString("tiiny_error").takeIf { it.isNotBlank() }
        val agentLine = "NAS agent ${o.optString("version")} works: ${o.optInt("automations").let { if (it == 1) "1 automation" else "$it automations" }}, Tiiny " +
            if (o.optBoolean("tiiny_ok")) "reached from the NAS." else "not reached from the NAS" + (why?.let { ": $it" } ?: ".")
        val link = "\nEncrypted link: on (certificate ${pinOf(c) ?: "pinned"}; the agent's log shows the same)."
        val agent = agentLine + link + (o.optString("version").takeIf { outdated(it) }?.let { "\n" + updateLine(it) } ?: "") +
            "\n" + encryptionReport(c)
        // With ntfy set: a test push, sent by the NAS itself, the way results go out.
        if (c.ntfyUrl.isBlank()) return agent
        val push = try {
            val r = JSONObject(call(c, "POST", "/notify-test", JSONObject()).second)
            if (r.optBoolean("ok")) "Test push sent via ntfy: it should show in the ntfy app now."
            else "The push didn't work: ${r.optString("error")}"
        } catch (e: MediaException) {
            if (e.message?.contains("HTTP 404") == true) "To test the push, update the agent." else "The push didn't work: ${e.message}"
        }
        return "$agent\n$push"
    }

    /**
     * Each encrypted link and its key exchange: the app's own link to the agent (as this phone saw it) and the
     * agent's links (ntfy, SearXNG, email, the web, the Tiiny's SSH), which the agent tests (2.7.1+, GET /tls).
     * Also in the log, so it can be sent along.
     */
    private fun encryptionReport(c: Connectors): String {
        val u = runCatching { URL(c.nasUrl.trim()) }.getOrNull()
        val own = "Phone ↔ agent: " + Tls.describe(u?.let { Tls.groupOf(it.host, if (it.port > 0) it.port else 8765) })
        ApiLog.add("Encryption: $own", "Automate", isProblem = false)
        val rest = try {
            val o = JSONObject(call(c, "GET", "/tls", timeoutSec = 90).second)
            val a = o.optJSONArray("links") ?: JSONArray()
            (0 until a.length()).map { a.getJSONObject(it) }.joinToString("\n") { l ->
                "${l.optString("name")}: ${l.optString("result")}".also { ApiLog.add("Encryption (NAS agent): $it", "Automate", isProblem = false) }
            }.let { "On the NAS (${o.optString("openssl")}):\n$it" }
        } catch (e: MediaException) {
            if (e.message?.contains("HTTP 404") == true) "The agent's own links: update the agent (2.7.1) to see them." else "The agent's own links: not tested (${e.message})"
        }
        return "Encryption:\n$own\n$rest"
    }

    // ---- Backups (agent 1.7+), each already encrypted on the phone (Backup.kt).

    private const val OLD_AGENT = "Backups need NAS agent 1.7 or newer: update it (Automate → Connectors → Set up NAS, step 5)."
    private const val OLD_JOBS = "Tests and the night shift on the NAS need NAS agent 2.0 or newer: update it (Automate → Connectors → Set up NAS, step 5)."

    fun backups(c: Connectors): List<Backup.Entry> = try {
        Backup.parseList(call(c, "GET", "/backups", log = false) /* a routine read: only refusals go to the log */.second)
    } catch (e: MediaException) {
        throw if (e.message?.contains("HTTP 404") == true) MediaException(OLD_AGENT) else e
    }

    fun deleteBackup(c: Connectors, name: String) {
        call(c, "DELETE", "/backup?name=" + java.net.URLEncoder.encode(name, "UTF-8"))
    }

    /** Streams [file] to the NAS; [step] gets the share sent (0–1). */
    fun uploadBackup(c: Connectors, name: String, file: java.io.File, step: (Float) -> Unit) {
        call(c, "GET", "/status") // the encrypted link is set up (and pinned) before anything private goes out
        val conn = open(c, "PUT", "/backup?name=" + java.net.URLEncoder.encode(name, "UTF-8"), 120)
        try {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/octet-stream")
            conn.setFixedLengthStreamingMode(file.length())
            val total = file.length().coerceAtLeast(1)
            var sent = 0L
            conn.outputStream.use { out ->
                file.inputStream().use { inp ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        sent += n
                        step(sent.toFloat() / total)
                    }
                }
            }
            val code = conn.responseCode
            ApiLog.add("NAS agent: backup $name (${Backup.mb(file.length())}) -> HTTP $code", "Automate", isProblem = code >= 400)
            if (code == 404) throw MediaException(OLD_AGENT)
            // The agent's own reason (5.8.22: its "disk full" or "too big" wasn't shown).
            if (code >= 400) throw MediaException("The NAS didn't take the backup (HTTP $code)" + (errorOf(conn)?.let { ": $it" } ?: "."))
        } catch (e: java.io.IOException) {
            throw MediaException("The backup didn't reach the NAS: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            conn.disconnect()
        }
    }

    /** The "error" an agent's refusal carries, short; null when there's none. */
    private fun errorOf(conn: java.net.HttpURLConnection): String? = runCatching {
        conn.errorStream?.use { val b = ByteArray(4096); val n = it.read(b).coerceAtLeast(0); JSONObject(String(b, 0, n, Charsets.UTF_8)).optString("error") }
    }.getOrNull()?.takeIf { it.isNotBlank() }?.take(200)

    /** Fetches backup [name] into [to]; [step] gets the share received (0–1). */
    fun downloadBackup(c: Connectors, name: String, to: java.io.File, step: (Float) -> Unit) {
        call(c, "GET", "/status")
        val conn = open(c, "GET", "/backup?name=" + java.net.URLEncoder.encode(name, "UTF-8"), 120)
        try {
            val code = conn.responseCode
            if (code >= 400) throw MediaException("The NAS didn't hand out the backup (HTTP $code)" + (errorOf(conn)?.let { ": $it" } ?: "."))
            val total = conn.contentLengthLong.coerceAtLeast(1)
            var got = 0L
            conn.inputStream.use { inp ->
                to.outputStream().use { out ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        got += n
                        step(got.toFloat() / total)
                    }
                }
            }
        } catch (e: java.io.IOException) {
            throw MediaException("The backup couldn't be fetched: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            conn.disconnect()
        }
    }

    /** Sends the NAS automations and what they need (Tiiny address and key, search, email, calendar link, push). */
    fun push(ctx: Context) {
        init(ctx)
        val store = AutoStore(ctx)
        val c = store.connectors()
        if (!c.nasReady) return
        val s = Store(ctx).load()
        val cfg = JSONObject()
            .put("app", app)
            // The address as the app itself uses it (http:// added, a trailing /v1 taken off), else the NAS can't use it.
            .put("tiiny", JSONObject().put("url", TiinyApi.normalize(s.tiinyUrl)).put("api_key", s.apiKey).apply { if (s.tiinyUrlAlt.isNotBlank()) put("url_alt", TiinyApi.normalize(s.tiinyUrlAlt)) })
            // "Only the phone" means no SearXNG, on the NAS too (5.8.84: its address was sent whatever the choice).
            .put("searx_url", if (s.searchMode == "phone") "" else s.searxUrl)
            // 📈 Telemetry on the NAS (2.9.11): off means the agent reads nothing more.
            .put("telemetry", Telemetry.on(ctx))
            // 🔔 Alerts (agent 2.9.20): what to watch. The agent tells them by ntfy when an address for it is set.
            .put("alerts", Alerts.json(Alerts.setup(ctx)))
            // "Only SearXNG" holds on the NAS too: for headlines since agent 2.9.9, for every search since 2.9.28.
            .put("search_mode", s.searchMode)
            // Every account; "imap" (the first) is for agents older than 2.6, which read only one.
            .put("imaps", JSONArray(c.mailboxes.map { it.json().apply { remove("ok") } }))
            .put("imap", c.mailboxes.firstOrNull()?.json()?.apply { remove("ok") } ?: JSONObject())
            // Every calendar link; ics_url (the first) is for agents older than 1.3, which read only one.
            .put("ics_urls", JSONArray(c.icsLinks))
            .put("ics_url", c.icsLinks.firstOrNull() ?: "")
            .put("ntfy_url", c.ntfyUrl)
            .put("ntfy_token", c.ntfyToken)
            .put("ntfy_full", c.ntfyFull)
            // Each model's own sampling values (5.8.27, agent 2.9.8): the NAS's jobs use them as the phone does.
            .put("sampling", Sampling.forNas())
            // The phone's time zone: "every day at 07:00" means 07:00 where you are, wherever the NAS's clock is set.
            .put("time_zone", java.time.ZoneId.systemDefault().id)
            // The phone's language and country (agent 2.9.9): headlines without a topic come in them.
            .put("locale", java.util.Locale.getDefault().let { WebSearch.edition("", headlines = true, locale = it) }.let { (hl, gl, world) -> if (world) "" else "$hl-$gl" })
            .put("automations", JSONArray(store.automations().filter { it.where == "nas" }.map { it.json() }))
            // An empty list replaces the NAS's only when it was emptied here on purpose (agent 2.9.5 keeps it otherwise).
            .put("allow_empty", store.nasEmptiedOnPurpose())
            // The agent's own night check (agent 2.9.5): with the nightly System test, at 03:40 phone time.
            .put("night_check", JSONObject().put("on", NightCheck.on(ctx)).put("time", "03:40"))
            // The night shift's hours, and the models to load ahead (Settings → Night shift, and In the background).
            .put("night", JSONObject().put("on", s.nightShift).put("from", s.nightFrom).put("to", s.nightTo))
            .put("preload", JSONObject().put("on", s.loadAhead == "auto").put("plan", LoadAhead.plan(ctx)))
            // The helper while on, and the decision model kept ready (the one chosen in Tests → Decision test; none
            // chosen: a d3 model, by its name). Agent 2.9.19 makes room in the app's one order with them ("helper" says
            // which of the ids is the helper: it goes first, the decision model after it, and it is loaded back last);
            // agents before unloaded both last.
            .put("keep", JSONObject()
                .put("helper", s.helperModel.takeIf { s.helperOn && it.isNotBlank() }.orEmpty())
                .put("ids", JSONArray(listOfNotNull(
                    s.helperModel.takeIf { s.helperOn && it.isNotBlank() },
                    s.decisionModel.takeIf { s.keepDecide && it.isNotBlank() },
                )))
                .put("prefixes", JSONArray(if (s.keepDecide && s.decisionModel.isBlank()) listOf("vllm-sr/d3") else emptyList())))
            // The helper for automations (agent 2.9.12): beside which main models your helper is worth it, by the app's
            // own rule for the helper on Auto (measured by the speed test: at least 25% faster than the main model).
            // For those the agent lets the helper condense long web pages, when it is loaded. Empty: never.
            .put("helpers", JSONObject().apply {
                if (s.helperOn && s.helperModel.isNotBlank()) {
                    val p = ctx.getSharedPreferences("tiiny_remote_studio", Context.MODE_PRIVATE)
                    val h = p.getFloat("speed_${s.helperModel}", 0f)
                    if (h > 0f) for ((k, v) in p.all) {
                        val id = k.removePrefix("speed_")
                        if (k.startsWith("speed_") && id != s.helperModel && v is Float && v > 0f && h >= v * SpeedMath.PAGE_RULE) put(id, s.helperModel)
                    }
                }
            })
        // The same config again within a minute (Save, then Test) isn't sent twice; a change always is. Checked and
        // sent under one lock (5.8.65): two callers at the same moment both passed the check, and the config went
        // twice in one second (18 Dec 13:36:42).
        val sum = cfg.toString().hashCode()
        synchronized(sendLock) {
            if (sum == lastSent && System.currentTimeMillis() - lastSentAt < 60_000) return
            try {
                call(c, "PUT", "/config", cfg, 20)
            } catch (e: MediaException) {
                // HTTP 409 "empty": the phone has no NAS automations but the NAS has some, and they weren't removed here.
                if (e.message?.contains("The NAS agent: empty") == true) throw MediaException(
                    "The NAS still has automations that this app doesn't know (after a new install, say), so it kept them. " +
                        "Restore a backup to get them here, or remove them on purpose: add one NAS automation and delete it again.",
                )
                throw e
            }
            lastSent = sum
            lastSentAt = System.currentTimeMillis()
        }
    }

    private val sendLock = Any()
    @Volatile private var lastSent = 0
    @Volatile private var lastSentAt = 0L

    // ---------- jobs: tests and the night shift (agent 2.0) ----------

    /** A job on the NAS as it reports it (without what it was sent). */
    data class NasJob(
        val id: String, val kind: String, val whenToRun: String, val title: String, val status: String,
        val created: Long, val started: Long, val finished: Long, val progress: String, val summary: String,
        val files: List<String>, val fault: Boolean,
        /** What it will do (models, for what, the prompt), as the app wrote it when sending it (agent 2.5.3). */
        val about: String = "",
    ) {
        val active get() = status == "queued" || status == "running"

        companion object {
            fun from(o: JSONObject) = NasJob(
                o.optString("id"), o.optString("kind"), o.optString("when"), o.optString("title"), o.optString("status"),
                o.optLong("created"), o.optLong("started"), o.optLong("finished"), o.optString("progress"), o.optString("summary"),
                o.optJSONArray("files")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList(),
                o.optBoolean("fault"),
                o.optString("about"),
            )
        }
    }

    /**
     * The phone is using the Tiiny for [seconds] (agent 2.2.2+): no NAS job or load ahead starts meanwhile, so a job
     * never takes the NPU room from under a chat answer or a test. Quietly ignored by older agents.
     */
    fun hold(c: Connectors, seconds: Int, why: String) {
        runCatching { call(c, "POST", "/hold", JSONObject().put("seconds", seconds).put("why", why), log = false) }
    }

    /** The phone is done with the Tiiny: NAS jobs may start again. */
    fun release(c: Connectors) {
        runCatching { call(c, "DELETE", "/hold", log = false) }
    }

    /**
     * The Tiiny's temperatures as the agent last read them (agent 2.1+), with what's needed to set that up: [NasTemps].
     * An older agent: null.
     */
    fun temps(c: Connectors, log: Boolean = false, busy: Boolean = false, mine: Boolean = false): NasTemps? = try {
        // busy: the phone sees the NPU working, so the agent reads every 15 s for a while (agent 2.9.16; older ones ignore it).
        // mine (agent 2.9.20): the work is the app's own, so the agent's NPU alerts leave it alone for 90 s.
        NasTemps.from(JSONObject(call(c, "GET", if (busy) "/temps?busy=1" + (if (mine) "&mine=1" else "") else "/temps", log = log).second))
    } catch (e: MediaException) {
        if (e.message?.contains("HTTP 404") == true) null else throw e
    }

    /** The Tiiny's heat and load of the last [hours], as the agent kept them (2.9.11). */
    fun telemetry(c: Connectors, hours: Int): Telemetry.Data = Telemetry.parse(call(c, "GET", "/telemetry?hours=$hours", timeoutSec = 30, log = false).second)

    /** Sends a job; [whenToRun] "now" or "night". An agent older than 2.0 has no jobs: said so. */
    fun addJob(c: Connectors, kind: String, whenToRun: String, title: String, spec: JSONObject, about: String = ""): NasJob = try {
        NasJob.from(JSONObject(call(c, "POST", "/jobs", JSONObject().put("kind", kind).put("when", whenToRun).put("title", title)
            .put("about", about).put("spec", spec), 60).second))
    } catch (e: MediaException) {
        throw if (e.message?.contains("HTTP 404") == true) MediaException(OLD_JOBS) else e
    }

    /** The agent's log lines after [since] (epoch seconds), its time now and its version. */
    class LogPage(val lines: List<Pair<Double, String>>, val now: Double, val version: String)

    fun log(c: Connectors, since: Double): LogPage = try {
        val o = JSONObject(call(c, "GET", "/log?since=$since", log = false).second)
        val a = o.optJSONArray("lines") ?: JSONArray()
        LogPage((0 until a.length()).mapNotNull { a.optJSONArray(it) }.map { it.optDouble(0) to it.optString(1) }, o.optDouble("now", since), o.optString("version"))
    } catch (e: MediaException) {
        LogPage(emptyList(), since, "")
    }

    /** The NAS agent this app comes with (nas-agent/agent.py's VERSION; a test checks they match). */
    const val NEWEST = "2.9.57"

    /** True when [version] ("2.5.1") is older than [NEWEST]; unknown ("") isn't. */
    fun outdated(version: String): Boolean = older(version, NEWEST)

    /** True when [version] is older than [than]; unknown ("") isn't. */
    fun older(version: String, than: String): Boolean {
        val v = version.split('.').map { it.toIntOrNull() ?: return false }
        val n = than.split('.').map { it.toIntOrNull() ?: return false }
        for (i in 0 until maxOf(v.size, n.size)) {
            val a = v.getOrElse(i) { 0 }
            val b = n.getOrElse(i) { 0 }
            if (a != b) return a < b
        }
        return false
    }

    const val updateHow = "Update it: Automate → Connectors → Set up NAS, step 5."

    /** The line that says how to update an older agent. */
    fun updateLine(version: String) = "NAS agent $version is older than $NEWEST, which this app comes with: update it (Automate → Connectors → Set up NAS, step 5)."

    // What the agent can do beyond the basics (its "features", 2.9.0), asked now and then, not on every use.
    private val known = java.util.concurrent.ConcurrentHashMap<String, Pair<Set<String>, Long>>()

    /** Why the last [features] came back with nothing (5.8.64: the reason was thrown away), or null. */
    @Volatile var featuresWhy: String? = null
        private set

    /**
     * The agent's features ("wait", "rotate"…); empty for an older agent, null when it couldn't be reached now. A
     * refused token or a changed certificate is thrown (the caller waits longer then).
     */
    fun features(c: Connectors): Set<String>? {
        val key = c.nasUrl.trim()
        known[key]?.let { (f, at) -> if (System.currentTimeMillis() - at < 10 * 60_000) return f }
        val f = runCatching {
            val a = JSONObject(call(c, "GET", "/status", log = false).second).optJSONArray("features") ?: JSONArray()
            (0 until a.length()).map { a.optString(it) }.toSet()
        }.getOrElse { e -> if (e.message == REFUSED || e.message == CHANGED) throw e else { featuresWhy = e.message ?: e.javaClass.simpleName; return null } }
        featuresWhy = null
        known[key] = f to System.currentTimeMillis()
        return f
    }

    /** Known already (no asking): the agent's features, or null before it was asked. For the screens. */
    fun featuresKnown(c: Connectors): Set<String>? = known[c.nasUrl.trim()]?.first

    /**
     * Waits (up to about 25 s) for a change of this app's results or jobs on the agent; the event number and the
     * kinds changed ("runs", "jobs"). The app asks again at once: results show the moment they're there.
     */
    fun waitEvents(c: Connectors, since: Long, boot: String): Triple<Long, Set<String>, String> {
        val q = "/wait?since=$since" + (if (boot.matches(Regex("[0-9a-f]{1,16}"))) "&boot=$boot" else "")
        val o = JSONObject(call(c, "GET", q, timeoutSec = 40, log = false).second)
        val a = o.optJSONArray("changed") ?: JSONArray()
        return Triple(o.optLong("seq"), (0 until a.length()).map { a.optString(it) }.toSet(), o.optString("boot"))
    }

    /**
     * A new key for the agent: it makes a new token and certificate and sends them over the current encrypted link,
     * then starts again with them. The app keeps the new token and pins the new certificate right away (no
     * "trust the first one met" moment). Another app using this agent needs the new token entered.
     */
    fun rotate(c: Connectors): String {
        // Up to a minute: the agent makes the certificate first.
        val (_, t) = try {
            call(c, "POST", "/rotate", JSONObject(), timeoutSec = 70)
        } catch (e: MediaException) {
            if (e.message?.contains("can't be reached") != true) throw e
            // No answer (perhaps after it was sent): the agent may have a new key the app hasn't got.
            throw MediaException(
                "No answer to 🔑 New key. Tap Test: if the token is refused, the agent made a new one — on the NAS, " +
                    "sudo docker exec tiiny-agent cat /data/token, paste it here, then ⊘ Forget certificate and Test.",
            )
        }
        val o = JSONObject(t)
        val token = o.optString("token")
        val fp = o.optString("fingerprint").lowercase()
        if (token.length < 32 || !fp.matches(Regex("[0-9a-f]{64}"))) throw MediaException("The agent's answer didn't hold a new key.")
        // Until the agent starts again with it (a second or two), it still shows the old certificate: the new one is
        // kept beside the old as the one to come, and takes its place when the agent first shows it.
        val key = hostKey(c.nasUrl.trim())
        pins?.edit()?.putString("$key#next", fp)?.apply()
        known.remove(c.nasUrl.trim())
        ApiLog.add("NAS agent: new key made; its certificate (${fp.take(16)}…) is pinned once the agent shows it", "Automate")
        return token
    }

    /** The agent's version, from /status ("" when it doesn't say). */
    fun version(c: Connectors): String = runCatching { status(c).optString("version") }.getOrDefault("")

    fun jobs(c: Connectors, log: Boolean = true): List<NasJob> {
        val a = JSONObject(call(c, "GET", "/jobs", log = log).second).optJSONArray("jobs") ?: JSONArray()
        val list = (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { o -> NasJob.from(o) } }
        // The running job's own words name the model it is using: ⏳ follows them.
        Work.nasNow.value = list.firstOrNull { it.status == "running" }?.let { "${it.title} ${it.progress}" }.orEmpty()
        return list
    }

    fun jobResult(c: Connectors, id: String): JSONObject = JSONObject(call(c, "GET", "/jobs/$id/result", timeoutSec = 60).second)

    /** A queued night job runs now instead (agent 2.6.9). */
    fun runJobNow(c: Connectors, id: String) {
        call(c, "POST", "/jobs/$id/now", JSONObject())
    }

    /** A failed or stopped job queued again on the NAS, as it was (agent 2.2.2). */
    fun retryJob(c: Connectors, id: String) {
        call(c, "POST", "/jobs/$id/retry", JSONObject())
    }

    fun stopJob(c: Connectors, id: String, now: Boolean) {
        call(c, "POST", "/jobs/$id/stop", JSONObject().put("now", now))
        HelperNas.jobGone()
    }

    /** ⏩ Answer now (agent 2.9.5): a chat job writing right now ends with what it has written. */
    fun answerNow(c: Connectors, id: String) {
        call(c, "POST", "/jobs/$id/stop", JSONObject().put("answer", true))
    }

    /** The agent's night check (agent 2.9.5): the newest, or one run now (up to 2 minutes: email logins, the Tiiny). */
    fun check(c: Connectors, now: Boolean = false, nightly: Boolean = false): JSONObject =
        JSONObject(call(c, "GET", if (now) "/check?now=1" + (if (nightly) "&nightly=1" else "") else "/check", timeoutSec = if (now) 120 else 15, log = false).second)

    /** Takes a job out of the NAS queue. False: it was gone already (taken out before, or finished and cleared). */
    fun deleteJob(c: Connectors, id: String, log: Boolean = true): Boolean {
        val code = call(c, "DELETE", "/jobs/$id", log = log, goneOk = true).first
        HelperNas.jobGone()
        return code != 404
    }

    /** Fetches a made file of a finished job into [to]. */
    fun jobFile(c: Connectors, id: String, name: String, to: java.io.File) {
        val conn = open(c, "GET", "/jobs/$id/files/" + java.net.URLEncoder.encode(name, "UTF-8"), 300)
        try {
            val code = conn.responseCode
            if (code >= 400) throw MediaException("The NAS didn't hand out $name (HTTP $code).")
            conn.inputStream.use { inp -> to.outputStream().use { inp.copyTo(it) } }
        } catch (e: java.io.IOException) {
            throw MediaException("$name couldn't be fetched from the NAS: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            conn.disconnect()
        }
    }

    /** Results deleted in the app go on the NAS too (agent 2.0; older ones keep them, harmlessly). */
    fun deleteRuns(c: Connectors, ids: Collection<String>) {
        if (ids.isEmpty()) return
        try {
            call(c, "DELETE", "/runs?id=" + java.net.URLEncoder.encode(ids.joinToString(","), "UTF-8"))
        } catch (e: MediaException) {
            if (e.message?.contains("HTTP 404") != true) throw e
        }
    }

    fun runNow(c: Connectors, id: String) {
        call(c, "POST", "/run/$id")
    }

    /** ■ Stop for a run on the NAS (agent 2.9.29, "stop_run"): true when it was running and is being stopped. */
    fun stopRun(c: Connectors, id: String): Boolean = try {
        call(c, "POST", "/run/$id/stop")
        true
    } catch (e: MediaException) {
        if (e.message?.contains("HTTP 404") == true) false else throw e
    }

    /** The automations running on the NAS at the last [runs] (agent 2.9.29); null for an older agent or before asking. */
    @Volatile var runningNow: Set<String>? = null
        private set

    fun runs(c: Connectors): List<AutoRun> {
        val (_, t) = call(c, "GET", "/runs", log = false) // a routine read: only refusals go to the log
        val o = JSONObject(t)
        runningNow = runningOf(o)
        val a = o.optJSONArray("runs") ?: JSONArray()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { r -> AutoRun.from(r, "nas") } }
    }

    /** The "running" list of the agent's /runs answer; null when it has none (an agent before 2.9.29). */
    internal fun runningOf(o: JSONObject): Set<String>? =
        o.optJSONArray("running")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }.toSet() }
}

/**
 * The Tiiny's temperatures, read by the NAS agent over SSH with its own key (agent 2.1). [state]: "ready", "needs-key" (the
 * Tiiny doesn't know the key yet), "error" ([why]) or "starting". [line]: the key line for the Tiiny's authorized_keys.
 */
data class NasTemps(
    val state: String,
    val why: String,
    val temps: List<Pair<String, Double>>,
    val at: Long,
    val line: String,
    val host: String,
    val port: Int,
) {
    companion object {
        fun from(o: JSONObject): NasTemps {
            val t = o.optJSONObject("temps") ?: JSONObject()
            val list = t.keys().asSequence().mapNotNull { k -> t.optDouble(k).takeIf { !it.isNaN() }?.let { k to it } }
                .sortedByDescending { it.second }.toList()
            return NasTemps(o.optString("state"), o.optString("why"), list, o.optLong("at"), o.optString("line"),
                o.optString("host"), o.optInt("port", 3588))
        }

        /** A real address and port only: both go into commands you paste into your computer's shell. */
        private fun okTarget(host: String, port: Int) =
            Regex("""[A-Za-z0-9.\-]{1,253}|\[?[0-9A-Fa-f:]{2,39}]?""").matches(host) && port in 1..65535

        /** Your own key on the computer, at the place ssh-keygen and `tiiny ssh enable` use unless told otherwise. */
        private fun ownKey(windows: Boolean) = if (windows) "\"\$HOME\\.ssh\\id_ed25519\"" else "~/.ssh/id_ed25519"

        /** Tiiny's own login command (their SSH page), with your Tiiny's address filled in. */
        fun loginCommand(host: String, port: Int, windows: Boolean): String =
            if (!okTarget(host, port)) "# Not shown: the Tiiny's address doesn't look like one. Check it in Settings."
            else "ssh -p $port -i ${ownKey(windows)} tiiny@$host"

        /**
         * The one command that adds the agent's key to the Tiiny, sent with your own key over Tiiny's official SSH
         * (`tiiny ssh enable`, port 3588). The key line travels as base64 so no quoting can break it, on a line of its own
         * (also after a last line without its line break); run twice, it's added once.
         * [windows]: PowerShell's path to your key.
         */
        fun addCommand(line: String, host: String, port: Int, windows: Boolean): String {
            val b64 = android.util.Base64.encodeToString("\n$line\n".toByteArray(), android.util.Base64.NO_WRAP)
            val blob = line.substringAfter("ssh-ed25519 ").substringBefore(' ')
            // Everything here goes into a command you paste into your computer's shell: only a real key and address
            // get through (a hostile or broken answer could otherwise run something on your computer).
            if (!Regex("""[A-Za-z0-9+/]{40,}={0,2}""").matches(blob) || !okTarget(host, port))
                return "# Not shown: the NAS agent's answer doesn't look like a key and an address. Update the agent and try again."
            val remote = "mkdir -p ~/.ssh && chmod 700 ~/.ssh && touch ~/.ssh/authorized_keys && chmod 600 ~/.ssh/authorized_keys && " +
                "(grep -qF $blob ~/.ssh/authorized_keys || echo $b64 | base64 -d >> ~/.ssh/authorized_keys) && echo Added"
            return "ssh -p $port -i ${ownKey(windows)} tiiny@$host \"$remote\""
        }
    }
}

/**
 * The agent's temperature reading, fetched at most once a minute while the app watches the Tiiny, and every 15 s
 * while the NPU is [busy] (5.8.37: a short answer passed without the number moving).
 */
object NasTempsCache {
    @Volatile private var last: NasTemps? = null
    @Volatile private var at = 0L

    fun get(busy: Boolean = false, connectors: () -> Connectors): NasTemps? {
        val now = System.currentTimeMillis()
        // The agent's own pace (5.8.76): it reads every 15 s while the NPU works; the app still fetched every 20.
        if (now - at > if (busy) 15_000 else 60_000) {
            at = now
            last = runCatching { connectors().takeIf { it.nasReady }?.let { NasAgent.temps(it, busy = busy) } }.getOrNull()
        }
        return last
    }

    fun forget() {
        at = 0L
    }

    /** The hottest sensor in the last reading, if it's at most 5 minutes old; NaN otherwise. */
    fun hottest(): Double = last?.takeIf { it.state == "ready" && System.currentTimeMillis() / 1000 - it.at < 300 }
        ?.temps?.firstOrNull()?.second ?: Double.NaN
}

/** The NAS agent told the app that something changed (StudioViewModel.followNas): Automate reads its results again. */
object NasEvents {
    val runs = kotlinx.coroutines.flow.MutableStateFlow(0L)
}
