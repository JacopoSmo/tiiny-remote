package app.tiinyremote

import org.json.JSONArray
import org.json.JSONObject

/**
 * Questions to the Tiiny, each asked once per TiinyOS version, for parts of the app that are planned. 5.8.105 asked
 * three (disk clean-up, the TiinyOS versions on offer, Tailscale); what came back on 25 Dec 2026 and Tiiny's developer
 * pages, read that night, gave five more (5.8.107):
 *  - Disk clean-up again, with the Tiiny's own id in X-Device-Id (without it: 400 INVALID_DEVICE_TARGET). The id is the
 *    serial number from /api/v1/sys/device_info; it goes only back to the Tiiny and never into the log.
 *  - The update check as Tiiny's pages describe it: POST :5555/api/upgrade/check with Host upgrade.api.tiiny:5555. It
 *    looks for a version; nothing is downloaded or installed.
 *  - The schedule and the model of the Tiiny's own daily summary (GET /kb/memory/schedule, /kb/memory/model with Host
 *    kb.tiiny.local): NPU alerts came at 02:03 and 02:45 on 23 Dec, inside the night shift.
 *  - An upload: a tiny image the app draws goes to POST /v1/files, its address to a chat model that sees images and is
 *    loaded already, and the file is deleted again. The pages don't say where an uploaded file's address goes in a
 *    chat request. Not tried while this app, a load or a job on the NAS is at work (a NAS test pauses for the phone).
 *
 * Only an answer's shape goes into the log: the names of its fields and what kind of value each holds. A value is
 * shown when it is yes/no, a number under a field that names no person, place or device, or a short word under a
 * field that names a state or a version ([SHOWN], [SHOWN_AS]). Texts, addresses, names and anything else stay out:
 * TiinyOS 0.1.60 repeated the API key in its Tailscale answer, and that answer also holds the Tailscale account's name.
 */
object AskedOnce {
    internal const val READ = "Asked once for a planned part of the app (only read, nothing changed)"
    internal const val CHECK = "Asked once for a planned part of the app (a look for a newer TiinyOS; nothing downloaded or installed)"
    internal const val TRIED = "Tried once for a planned part of the app (a tiny drawn image uploaded and deleted again)"

    internal const val CLEANUP = "/api/v1/sys/storage/cleanup/capabilities"
    internal val ASKED = listOf(
        "TiinyOS versions" to "/upgrade/api/v2/versions",
        "Tailscale" to "/api/v1/sys/tailscale",
    )
    internal val KB = mapOf("Host" to "kb.tiiny.local")
    internal val SUMMARY = listOf(
        // Asked again in 5.8.108 under a new name: its last outcome and its times are shown now (state words and
        // times only), since the hours alone (23:00 to 05:00 on 25 Dec) don't say whether it ever ran.
        "Daily summary, its hours and last outcome" to "/kb/memory/schedule",
        "Daily summary, its model" to "/kb/memory/model",
    )
    /**
     * For the TiinyOS update by three buttons (5.8.143, his choice A of 28 Dec 2026): whether the Tiiny is ready for an
     * update and which job runs, as the tiiny-control-panel's firmware.py asks them (/api/v2/device, /api/v2/jobs/current
     * of the upgrade service). /jobs/current was new to this app; /device had been read for the version all along (DeviceStats). Only read. A list of their own, not [ASKED]:
     * that one counts as answered for a Tiiny asked in 5.8.105 ([done]).
     */
    internal val UPDATE_STEPS = listOf(
        "TiinyOS update, is the Tiiny ready" to "/upgrade/api/v2/device",
        "TiinyOS update, the running job" to "/upgrade/api/v2/jobs/current",
    )
    internal const val CLEANUP_NAME = "Disk clean-up, with the Tiiny's id"
    // "at home" since 5.8.108: from away (WireGuard) the first try got no connection on port 5555, which says nothing
    // about the Tiiny: the tunnel may not carry that port. Asked only on the home network, and asked again there.
    internal const val UPDATE_NAME = "TiinyOS update check, at home"
    // "on a free Tiiny" since 5.8.110: on 25 Dec the trial ran twice while the NAS ran a test, right after an app start,
    // when the app didn't yet know the NAS's queue ([NasNow] says "nothing" for "not known"). Asked again, and only once
    // the NAS itself says it runs nothing.
    internal const val UPLOAD_NAME = "Upload once, on a free Tiiny"

    /** Fields whose short values say a state or a version, never who or where. */
    internal val SHOWN = setOf(
        "current", "latest", "version", "target_version", "state", "status", "backend_state", "code", "type", "kind", "category", "channel",
        "last_outcome", "pending_outcome", "pending_outcome_reason",
        // 5.8.143, the update's own words: a step, a direction, a version.
        "phase", "direction", "current_version", "published_target", "os",
    )

    /** Lists whose every entry is a short word that says an action or a version: shown whole ("download", "install", "reboot"). */
    internal val LISTS = setOf("allowed_actions", "target_versions")

    private val SAFE = Regex("[A-Za-z0-9_.-]{1,24}")

    /** Two more fields shown, each in its own form: a model's id (no person's choice of words) and a time of day. */
    internal val SHOWN_AS = mapOf("model_id" to Regex("[A-Za-z0-9_./-]{1,80}"), "schedule_time" to Regex("\\d{1,2}:\\d{2}")) +
        // When the summary last tried and will try next (5.8.108): a date and a time, nothing else.
        listOf("last_attempt_at", "next_attempt_at", "last_deferred_until", "pending_day", "run_started_at", "run_deadline_at")
            .associateWith { Regex("\\d{4}-\\d{2}-\\d{2}([T ][0-9:.]{5,15}(Z|[+-]\\d{2}:?\\d{2})?)?") }

    /** A field that may name a person, a place or a device: its number isn't shown either (a serial number, a port, an address). */
    private val WHO = Regex("(?i)(^|_)(sn|serial|id|mac|ip|ipv4|ipv6|address|port|key|token|secret|password|mail|email|user|account|name|owner)($|_)")

    /** A field's name as a program writes one (lower case, underscores). Anything else may be a name or an address used as a key: "…". */
    private val FIELD = Regex("[a-z][a-z0-9_]{0,31}")

    /** The shape of [v]: field names and kinds of value, to [depth] levels; see the class note for what is shown. */
    internal fun shape(v: Any?, key: String = "", depth: Int = 4): String = when {
        v == null || v == JSONObject.NULL -> "none"
        v is Boolean -> v.toString()
        v is Number -> if (WHO.containsMatchIn(key)) "number" else v.toString()
        v is String -> if (key.lowercase() in SHOWN && SAFE.matches(v) || SHOWN_AS[key.lowercase()]?.matches(v) == true) "\"$v\""
            else if (v.isEmpty()) "empty text" else "text"
        v is JSONObject -> if (depth <= 0) "{…}" else v.keys().asSequence().toList().sorted().take(40)
            .joinToString(", ", "{", "}") { k -> (if (FIELD.matches(k)) k else "…") + ": " + shape(v.opt(k), k, depth - 1) }
        v is JSONArray -> if (v.length() == 0) "[]"
            else if (key.lowercase() in LISTS && v.length() <= 12 && (0 until v.length()).all { (v.opt(it) as? String)?.let { s -> SAFE.matches(s) } == true })
                (0 until v.length()).joinToString(", ", "[", "]") { "\"${v.opt(it)}\"" }
            else "[" + shape(v.opt(0), key, depth - 1) + " ×${v.length()}]"
        else -> "other"
    }

    /** One log line for an answer: its HTTP code and, when it is JSON, its shape (cut at [most] characters). */
    internal fun line(what: String, path: String, code: Int, text: String, method: String = "GET", lead: String = READ, most: Int = 900): String {
        val t = text.trim()
        val said = runCatching { if (t.startsWith("[")) shape(JSONArray(t)) else if (t.startsWith("{")) shape(JSONObject(t)) else null }.getOrNull()
        return "$lead: $what, $method $path -> HTTP $code" +
            (if (said != null) ": " + said.take(most) else if (t.isEmpty()) "" else " (${t.length} characters, not JSON)")
    }

    /** The Tiiny's id as a header can carry it; null: none said, or not in that form. */
    internal fun idOf(deviceInfo: JSONObject): String? =
        (deviceInfo.optJSONObject("data") ?: deviceInfo).optString("sn").takeIf { Regex("[A-Za-z0-9_.:-]{1,128}").matches(it) }

    /** An uploaded file's address with what names the Tiiny and the file taken out: "http://<host>/v1/files/media_…/content". */
    internal fun addressForm(url: String): String = url.take(200)
        .replace(Regex("^(https?://)[^/]+"), "$1<host>").replace(Regex("media_[A-Za-z0-9_-]+"), "media_…")
        .replace(Regex("[?#].*$"), "?…").replace(Regex("[^A-Za-z0-9_./:<>…?-]"), "_")

    /** What the chat model made of the uploaded image, for the log: [number] is what the image shows. */
    internal fun readSaid(code: Int, content: String, number: Int, error: String, cut: Boolean = false): String = when {
        code !in 200..299 -> "HTTP $code (${error.replace(Regex("\\s+"), " ").take(200)})"
        number.toString() in content.filter { it.isDigit() } -> "HTTP $code, and it read the image right: an uploaded file's address works in a chat request"
        cut -> "HTTP $code, but the answer was cut off before a number came (${content.length} characters): this try says nothing either way"
        else -> "HTTP $code, but its answer doesn't hold the number in the image (${content.length} characters): the address was taken and the image not read"
    }

    /** The questions answered for [os] so far. Those of 5.8.105 count when all three were. */
    internal fun done(os: String, askedOnce: String, askedDone: String): Set<String> {
        val o = runCatching { JSONObject(askedDone) }.getOrNull()
        val kept = if (o?.optString("os") == os) o.optJSONArray("done")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty() else emptyList()
        return (kept + if (askedOnce == os) ASKED.map { it.first } else emptyList()).toSet()
    }

    /** May the upload be tried now? Not while this app works, a load holds the room, or the NAS runs a job. */
    internal fun quiet(): Boolean = !Work.jobRunning() && !RoomHold.on() && NasNow.running == null

    /** Is the NAS running nothing? [set]: a NAS agent is set up; [jobs]: its jobs' states as it just said them, null: no answer. */
    internal fun nasFree(set: Boolean, jobs: List<String>?): Boolean = !set || jobs != null && "running" !in jobs

    private fun nasFreeNow(): Boolean {
        val ctx = HomeGuard.app ?: return false
        if (!NightShift.ready(ctx)) return true
        return nasFree(true, runCatching { NasAgent.jobs(NightShift.connectors(ctx), log = false).map { it.status } }.getOrNull())
    }

    /** A loaded chat model that sees images, as the Tiiny lists it; null: none. */
    private fun seeing(c: DeviceClient): String? {
        val list = c.request("GET", "/api/v1/models/running", null, 10, log = false, quiet = true).takeIf { it.ok }?.json()
            ?.optJSONObject("instances")?.optJSONArray("running") ?: return null
        return (0 until list.length()).mapNotNull { list.optJSONObject(it) }
            .firstOrNull { it.optString("type") == "Image-Text-to-Text" }?.optString("model_id")?.takeIf { it.isNotBlank() }
    }

    /** The upload, the chat request with the file's address, and the delete. Null: not tried now (no model, or not quiet). */
    private fun upload(c: DeviceClient): String? {
        if (!quiet()) return null
        val model = seeing(c) ?: return null
        if (!nasFreeNow()) return null
        val number = 4172
        val up = c.multipart("/v1/files", listOf("purpose" to "user_data"),
            listOf(DeviceClient.Part("file", "tiiny-remote-trial.png", "image/png", QualityImage.png(number, 2, 3))), 30)
        val o = runCatching { up.json() }.getOrNull()
        val id = o?.optString("id").orEmpty()
        val url = o?.optString("url").orEmpty()
        val first = line(UPLOAD_NAME, "/v1/files", up.code, up.text, "POST", TRIED)
        if (!up.ok || url.isBlank()) return "$first. No address came back: nothing was sent to a model."
        try {
            val body = JSONObject().put("model", model).put("max_tokens", 3000).put("stream", false).put("messages", JSONArray().put(JSONObject()
                .put("role", "user").put("content", JSONArray()
                    .put(JSONObject().put("type", "text").put("text", "Which number is written in this image? Answer with the number only."))
                    .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", url))))))
            val r = c.request("POST", "/v1/chat/completions", body, 120, log = false, quiet = true)
            // The thinking counts too: a model that names the number there has seen the image.
            val content = if (r.ok) runCatching {
                r.json().optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
                    ?.let { m -> listOf("content", "reasoning_content", "reasoning").joinToString(" ") { k -> m.text(k).orEmpty() } }
            }.getOrNull().orEmpty() else ""
            return "$first. Its address (${addressForm(url)}) in a chat request to ${model.substringAfterLast('/')} -> " +
                readSaid(r.code, content, number, if (r.ok) "" else r.error(),
                    cut = r.ok && runCatching { r.json().optJSONArray("choices")?.optJSONObject(0)?.optString("finish_reason") == "length" }.getOrDefault(false))
        } finally {
            val gone = if (id.isBlank()) 0 else runCatching { c.plain("DELETE", "/v1/files/${c.quote(id)}").code }.getOrDefault(0)
            if (gone !in 200..299 && gone != 404)
                ApiLog.add("$UPLOAD_NAME: the trial image couldn't be deleted (${if (gone == 0) "no answer" else "HTTP $gone"}); the Tiiny removes uploads after 24 hours by itself", "Device")
        }
    }

    /** One question; null: no answer now (asked again at the next version check). */
    private fun answer(c: DeviceClient, name: String, atHome: Boolean): String? = when (name) {
        CLEANUP_NAME -> {
            val info = c.request("GET", "/api/v1/sys/device_info", null, 8, log = false, quiet = true)
            val id = if (info.ok) runCatching { idOf(info.json()) }.getOrNull() else null
            when {
                info.code <= 0 -> null
                id == null -> "$READ: $CLEANUP_NAME: its device info (HTTP ${info.code}) names no serial number, so the question couldn't be put"
                else -> c.plain("GET", CLEANUP, headers = mapOf("X-Device-Id" to id)).takeIf { it.code > 0 }?.let { line(CLEANUP_NAME, CLEANUP, it.code, it.text) }
            }
        }
        UPDATE_NAME -> if (!atHome) null else try {
            c.plain("POST", "/api/upgrade/check", null, 15, mapOf("Host" to "upgrade.api.tiiny:5555"), 5555).takeIf { it.code > 0 }
                ?.let { line(UPDATE_NAME, ":5555/api/upgrade/check", it.code, it.text, "POST", CHECK) }
        } catch (e: MediaException) {
            // The Tiiny had just answered on its usual port: no answer here is an answer about port 5555. A request
            // the app didn't send (a Wi-Fi not known as home) says nothing: asked again.
            if (!e.message.orEmpty().startsWith("Lost the connection")) throw e
            "$CHECK: $UPDATE_NAME, POST :5555/api/upgrade/check -> no answer on port 5555 (${e.message.orEmpty().replace(Regex("[0-9a-fA-F:.]*\\d+[.:]\\d+[0-9a-fA-F:.]*"), "…").take(120)})"
        }
        UPLOAD_NAME -> upload(c)
        else -> ((ASKED + UPDATE_STEPS).firstOrNull { it.first == name }?.let { it.second to emptyMap<String, String>() }
            ?: SUMMARY.firstOrNull { it.first == name }?.let { it.second to KB })?.let { (path, headers) ->
            // The update's two answers whole (5.8.143): their fields come A to Z, and the ones the buttons need most
            // (pending_activation, reboot_pending, versions) stand late.
            c.plain("GET", path, headers = headers).takeIf { it.code > 0 }?.let { line(name, path, it.code, it.text, most = if (UPDATE_STEPS.any { s -> s.first == name }) 2400 else 900) }
        }
    }

    private val whySaid = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Why the update check wasn't put this time: the network, the request, or no answer; addresses left out. */
    internal fun notAsked(atHome: Boolean, error: String?): String = "$UPDATE_NAME: not asked this time (" + when {
        !atHome -> "the app doesn't take this network for your home network"
        error != null -> "the request on port 5555 failed: " + error.replace(Regex("[0-9a-fA-F:.]*\\d+[.:]\\d+[0-9a-fA-F:.]*"), "…").take(120)
        else -> "the Tiiny gave no answer on port 5555"
    } + "); it is asked again at the next version check"

    internal val ALL = ASKED.map { it.first } + CLEANUP_NAME + SUMMARY.map { it.first } + UPLOAD_NAME + UPDATE_NAME + UPDATE_STEPS.map { it.first }

    /** Off the main thread, after the Tiiny said its version [os]: each question once per version. */
    fun ask(c: DeviceClient, os: String, prefs: android.content.SharedPreferences?) {
        prefs ?: return
        // Both of the Tiiny's addresses, as everywhere else (5.8.130). With the one in use alone, a phone on the Wi-Fi of
        // the Tiiny's second address that reached it at the first was "not at home" (28 Dec 2026: the log's head said
        // "At home", this check "the app doesn't take this network for your home network").
        val atHome = HomeGuard.app?.let { app -> runCatching { Store(app).load().let { Vpn.onHomeNetwork(app, it.tiinyUrl, it.tiinyUrlAlt) } }.getOrNull() } == true
        val done = done(os, prefs.getString("asked_once", "").orEmpty(), prefs.getString("asked_done", "").orEmpty()).toMutableSet()
        for (name in ALL) {
            if (name in done) continue
            val got = runCatching { answer(c, name, atHome) }
            val said = got.getOrNull()
            if (said == null) {
                // The update check, when it couldn't be put (5.8.127: at home on 27 Dec 2026 nothing was said, and
                // nothing told why). Once per start of the app; it is asked again all the same.
                // Away from home that is as it should be: said once per TiinyOS version, not at every start.
                val away = !atHome && prefs.getString("asked_away_said", "") == os
                if (name == UPDATE_NAME && !away && whySaid.compareAndSet(false, true)) {
                    ApiLog.add(notAsked(atHome, got.exceptionOrNull()?.message), "Device")
                    if (!atHome) prefs.edit().putString("asked_away_said", os).apply()
                }
                continue
            }
            ApiLog.add(said, "Device")
            done += name
            // Kept after each answer: a Tiiny out of reach half-way is asked only the rest next time.
            prefs.edit().putString("asked_done", JSONObject().put("os", os).put("done", JSONArray(done.sorted())).toString()).apply()
        }
    }
}
