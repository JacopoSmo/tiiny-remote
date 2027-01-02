package app.tiinyremote

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.filled.Info
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One line of the system test: ✓ works, ✗ doesn't (why, and what to do), — skipped or not set up (why), ⬆ works and an update is out ("new": no fault). */
data class SysCheck(val name: String, val state: String, val reason: String = "", val hint: String = "") {
    val mark get() = when (state) { "ok" -> "✓"; "fail" -> "✗"; "skip" -> "—"; "new" -> "⬆"; else -> "…" }
    fun line() = "$mark $name" + (if (reason.isNotBlank()) ": $reason" else "") + if ((state == "fail" || state == "new") && hint.isNotBlank()) " → $hint" else ""
}

/** The system test's lines as they come in; [running] while it goes on. */
data class SystemReport(val checks: List<SysCheck> = emptyList(), val at: Long = 0L, val running: Boolean = false) {
    fun summary(): String = when {
        running -> "Running…"
        checks.isEmpty() -> "Not run yet"
        else -> "${checks.count { it.state == "ok" }} ✓ · ${checks.count { it.state == "fail" }} ✗ · ${checks.count { it.state == "skip" }} —" +
            checks.count { it.state == "new" }.let { if (it > 0) " · $it ⬆" else "" }
    }

    /** Kept as JSON (the last check only, Tests.keepSystem). */
    fun json(): String = org.json.JSONObject().put("at", at).put("checks", org.json.JSONArray(checks.map {
        // Kept on the phone (and in its backup): passed through the log's redaction, as the log is.
        org.json.JSONObject().put("n", it.name).put("s", it.state).put("r", ApiLog.redact(it.reason)).put("h", ApiLog.redact(it.hint))
    })).toString()

    companion object {
        fun fromJson(t: String?): SystemReport = try {
            val o = org.json.JSONObject(t ?: "")
            val a = o.getJSONArray("checks")
            SystemReport((0 until a.length()).map { i -> a.getJSONObject(i).let { SysCheck(it.optString("n"), it.optString("s"), it.optString("r"), it.optString("h")) } }, o.optLong("at"))
        } catch (e: Exception) {
            SystemReport()
        }
    }

    fun text() = "System test (" + dayTime(at, java.util.Locale.ENGLISH) + "): " +
        summary() + "\n" + checks.joinToString("\n") { it.line() }
}

/**
 * The system test: every manual test the app has, one after another, read-only. It never sends mail, posts,
 * downloads, installs, deletes or loads models; Unlock runs only if the Tiiny is actually locked. What isn't set up
 * shows "— not set up", not ✗. The whole report also goes to the log, as one entry.
 * [nightly]: the nightly run (5.8.22): the NAS skips its own night check after it, so there's one notice, not two.
 */
fun Tests.systemTest(vm: MainViewModel, nightly: Boolean = false) {
    if (_system.value.running) return
    val run = System.currentTimeMillis()
    systemRun = run
    _system.value = SystemReport(running = true, at = run)
    scope.launch {
        val out = ArrayList<SysCheck>()
        try {
            systemChecks(app, vm.settings, vm, nightly, { systemRun != run }) { c ->
                if (systemRun != run) return@systemChecks  // stopped: its report is out already
                // A check reported again (the Tiiny after its unlock) takes its earlier line's place.
                val i = out.indexOfFirst { it.name == c.name }
                if (i >= 0) out[i] = c else out += c
                _system.value = _system.value.copy(checks = out.toList())
            }
        } finally {
            if (systemRun != run) return@launch
            systemRun = 0L
            val done = SystemReport(out.toList(), run, running = false)
            _system.value = done
            keepSystem(done)
            ApiLog.add(done.text(), "Test", isProblem = out.any { it.state == "fail" })
            // Once a day, with the day's first system test (by hand or at night, 5.8.29): the models installed and the
            // Store as they are now, so a shared log always carries current lists (they're otherwise only written
            // when they change, and may have left the log long ago).
            withContext(Dispatchers.IO) { logListsOnceADay(app, vm.settings) }
        }
    }
}

/**
 * Stop (5.8.30): the test ends at once with what it has; the checks not run are said in one line. The check under way
 * can't be broken off (it waits for its own limit, up to two minutes for the NAS's night check), so its answer is
 * dropped when it comes. Nothing was changed on the Tiiny or the NAS: the test only reads.
 */
fun Tests.stopSystemTest() {
    val now = _system.value
    if (!now.running || systemRun == 0L) return
    systemRun = 0L
    val done = SystemReport(now.checks + SysCheck("Stopped", "skip", "stopped by you: the remaining checks weren't run"), now.at, running = false)
    _system.value = done
    keepSystem(done)
    ApiLog.add(done.text(), "Test", isProblem = done.checks.any { it.state == "fail" })
}

/** Writes [systemLists] to the log if no system test did today (tried again with the next one if the Tiiny listed nothing). */
internal fun logListsOnceADay(app: android.content.Context, s: AppSettings) {
    val p = app.getSharedPreferences("log_once", android.content.Context.MODE_PRIVATE)
    val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date())
    if (p.getString("system_lists_day", "") == today) return
    val lists = runCatching { systemLists(s) }.getOrNull() ?: return
    p.edit().putString("system_lists_day", today).apply()
    ApiLog.add(lists, "Test")
}

/** The models installed and the Store, one line a model, as the Tiiny lists them now; null unless it lists both. */
internal fun systemLists(s: AppSettings): String? {
    if (!s.tiinyConfigured) return null
    val api = TiinyApi(s.tiinyUrl, s.apiKey)
    val inst = runCatching { api.catalog().models }.getOrNull()
    val store = runCatching { api.store() }.getOrNull()
    // Both or nothing: half a list isn't "the current lists", and the next system test of the day tries again.
    if (inst == null || store == null) return null
    fun share(v: Double?) = v?.let { "${Math.round(it)}% NPU" }
    val a = inst.sortedBy { it.id.lowercase() }.map { m ->
        listOfNotNull(m.id, m.type.ifBlank { null }, if (m.running) "loaded" else m.status.ifBlank { null }, share(m.npuUsage)).joinToString(" · ")
    }
    val b = store.sortedBy { it.id.lowercase() }.map { m ->
        listOfNotNull(
            m.id, m.type.ifBlank { null }, m.params.ifBlank { null }, share(m.npuUsage),
            if (m.sizeBytes > 0) gbOf(m.sizeBytes) else null,
            m.versionLabel.ifBlank { null },
        ).joinToString(" · ")
    }
    // The Store only once a day in the log (5.8.30): the app writes it itself after a start or when it changes, and
    // with this list it stood there three times.
    val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT)
    val written = ApiLog.entries.value.firstOrNull { it.text.startsWith("Store as the Tiiny offers it") && day.format(java.util.Date(it.ms)) == day.format(java.util.Date()) }
    return "Lists with the day's first system test.\n" +
        "Models installed (${a.size}):\n" + a.joinToString("\n") + "\n" +
        if (written != null) "Store (${b.size}): as written to the log today at ${written.time}" else "Store (${b.size}):\n" + b.joinToString("\n")
}

/**
 * Every check of the System test, each handed to [add] as it's done. Without [vm] (the morning check in the
 * background, 5.8.21) nothing is unlocked and the VPN is read directly.
 */
internal suspend fun systemChecks(app: android.app.Application, s: AppSettings, vm: MainViewModel?, nightly: Boolean = false, stopped: () -> Boolean = { false }, add: (SysCheck) -> Unit) {
        suspend fun check(name: String, block: () -> SysCheck) {
            if (stopped()) return  // Stop: no further check is started
            add(
                try {
                    withContext(Dispatchers.IO) { block() }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    SysCheck(name, "fail", (e.message ?: e.javaClass.simpleName).take(160), hintFor(name, e.message.orEmpty()))
                },
            )
        }
        val conn = withContext(Dispatchers.IO) { AutoStore(app).connectors() }
        // Locked after a restart (5.8.23): the Tiiny's front answers 502 on every route until it's unlocked. Then that
        // is said once, and what only fails because of it isn't counted as a fault of its own (it was 7 ✗ for one cause).
        var locked502 = false
        var awake: Pair<DeviceState, String>? = null // 502, but unlocked: a TiinyOS update, or its services starting (5.9.7)
        fun lockedSkip() = "not checked: " + (awake?.let { "the Tiiny's services are away" } ?: "the Tiiny is locked after a restart")
        run {
            // The Tiiny: reachable with the key, unlocked (unlocked here only if it's locked), TiinyOS.
            if (!s.tiinyConfigured) add(SysCheck("Tiiny", "skip", "not set up", "Settings → Tiiny"))
            else {
                check("Tiiny (address, API key)") {
                    val c = DeviceClient(s.tiinyUrl, s.apiKey)
                    val r = c.request("GET", "/api/v1/models/running", null, 15, log = false)
                    when {
                        // Worded so the log's key filter (it hides what follows "key:") leaves it readable.
                        r.ok -> SysCheck("Tiiny (address, API key)", "ok", "accepted")
                        r.code == 502 -> {
                            locked502 = true
                            awake = runCatching { OsUpdateSteps.behind502(c) }.getOrNull()
                            awake?.let { (state, why) -> SysCheck("Tiiny (address, API key)", "fail", deviceTitle(state), why) } ?: SysCheck("Tiiny (address, API key)", "fail", "locked after a restart: its services answer once it's unlocked",
                                if (s.autoUnlock) "Open Tiiny Remote at home: it unlocks the Tiiny by itself" else "Open Tiiny Remote and tap Unlock")
                        }
                        r.code == 401 || r.code == 403 -> SysCheck("Tiiny (address, API key)", "fail", "refused (HTTP ${r.code})", "Settings → Tiiny → API key: copy it again from TiinyOS")
                        else -> SysCheck("Tiiny (address, API key)", "fail", r.error(), "Check the Tiiny is on and the address in Settings → Tiiny")
                    }
                }
                if (locked502) add(SysCheck("TiinyOS service", "skip", lockedSkip()))
                else check("TiinyOS service") {
                    val r = DeviceClient(s.tiinyUrl, s.apiKey).request("GET", "/upgrade/api/v2/device", null, 10, log = false)
                    if (r.code == 502) { locked502 = true; return@check SysCheck("TiinyOS service", "fail", "locked after a restart", "Open Tiiny Remote at home: it unlocks the Tiiny") }
                    // TiinyOS's own version is data.versions.current (as Activity's Tiiny stats read it); other
                    // "…version" values there belong to single packages, so only named when that one is missing.
                    val os = if (r.ok) runCatching { OsSeen.versionIn(r.json()) }.getOrNull() else null
                    os?.let { OsSeen.learn(it) }
                    val v = if (r.ok && os == null) runCatching { versionIn(r.json()) }.getOrNull() else null
                    // A newer TiinyOS ready to install (5.8.21): marked, as an older NAS agent is.
                    val newer = runCatching {
                        DeviceClient(s.tiinyUrl, s.apiKey).request("GET", "/services/hardware-upgrade/status", null, 8, log = false).takeIf { it.ok }
                            ?.json()?.optJSONObject("data")?.takeIf { it.optBoolean("update_available") }?.optString("available_version")
                    }.getOrNull()?.takeIf { it.isNotBlank() && it != "null" }
                    when {
                        r.ok && os != null && newer != null -> SysCheck("TiinyOS service", "new", "$os; $newer is available", OsUpdate.WHERE)
                        r.ok && os != null -> SysCheck("TiinyOS service", "ok", os)
                        r.ok -> SysCheck("TiinyOS service", "ok", "0.1.60 or newer" + (v?.let { (k, x) -> " (its $k: $x)" } ?: ""))
                        r.code == 404 -> SysCheck("TiinyOS service", "ok", "older than 0.1.60 (some live features need an update)")
                        else -> SysCheck("TiinyOS service", "fail", r.error(), "Check the Tiiny is on and reachable (at home, or the VPN)")
                    }
                }
            }
            val device = vm?.state?.value?.device
            val locked = device == DeviceState.LOCKED
            when {
                !s.tiinyConfigured -> {}
                vm == null -> add(SysCheck("Unlock Tiiny", "skip", "not tried in the background: the app unlocks when it's next open at home"))
                device != DeviceState.ONLINE && !locked && device?.awake != true && awake == null -> add(SysCheck("Unlock Tiiny", "skip", "the Tiiny doesn't answer now, so whether it's locked is unknown"))
                awake != null || !locked -> add(SysCheck("Unlock Tiiny", "ok", "unlocked; nothing to do"))
                !vm.canUnlock(s) -> add(SysCheck("Unlock Tiiny", "fail", "locked, and no way to unlock is set up", "Settings → Unlocking after a restart: the Tiiny's password"))
                // Unlocking by itself switched off: not done behind your back by a test either.
                !s.autoUnlock -> add(SysCheck("Unlock Tiiny", "skip", "locked; unlocking by itself is off (Settings → Unlocking after a restart)"))
                else -> {
                    vm.unlock(automatic = true) // nobody may be watching (the nightly run): the unattended rules apply
                    var waited = 0
                    // Until it answers unlocked (its services restart after the login), or the unlock stopped; 5 minutes at most.
                    while (waited < 300 && vm.state.value.device != DeviceState.ONLINE && (waited < 6 || vm.state.value.unlocking)) { kotlinx.coroutines.delay(2_000); waited += 2 }
                    // Unlocked by the test itself: the lines above no longer say "locked", and what follows isn't
                    // skipped for it (5.8.28).
                    if (vm.state.value.device == DeviceState.ONLINE && locked502) {
                        locked502 = false
                        add(SysCheck("Tiiny (address, API key)", "ok", "accepted, once unlocked"))
                        add(SysCheck("TiinyOS service", "skip", "was locked when asked; read at the next test"))
                    }
                    add(
                        when {
                            vm.state.value.device == DeviceState.ONLINE -> SysCheck("Unlock Tiiny", "ok", "was locked; unlocked now")
                            waited >= 300 -> SysCheck("Unlock Tiiny", "fail", "not unlocked after 5 minutes", "Activity → the Unlock lines say why; or open TiinyOS on a computer")
                            else -> SysCheck("Unlock Tiiny", "fail", "the unlock stopped or was held (not proved to be home)", "Activity → the Unlock lines say why")
                        },
                    )
                }
            }
            // Unlocking after a restart: the direct way (the Tiiny's password) or through the NAS (its login).
            add(
                when {
                    s.directConfigured -> SysCheck("Unlocking after a restart", "ok", "directly with the Tiiny's password" + if (s.autoUnlock) ", automatically" else "")
                    s.nasConfigured -> SysCheck("Unlocking after a restart", "ok", "through the NAS login")
                    else -> SysCheck("Unlocking after a restart", "skip", "not set up", "Settings → Unlocking after a restart")
                },
            )
            if (s.nasConfigured) {
                if (s.directConfigured) add(SysCheck("NAS login (unlocking)", "skip", "not used: direct unlock works"))
                else check("NAS login (unlocking)") {
                    val r = SshRunner.run(s, Store(app), "echo SSH login OK", timeoutSec = 30)
                    if (r.error == null) SysCheck("NAS login (unlocking)", "ok", "SSH login works")
                    else SysCheck("NAS login (unlocking)", "fail", r.error, "Switch SSH on in the NAS's settings (Ugreen: Control Panel → Terminal), or check the port")
                }
            }
            if (s.tiinyConfigured && locked502) {
                add(SysCheck("Token count", "skip", lockedSkip()))
                add(SysCheck("Model Store", "skip", lockedSkip()))
            } else if (s.tiinyConfigured) {
                check("Token count") {
                    val t = TiinyInfo.tokenStats(DeviceClient(s.tiinyUrl, s.apiKey))
                    if (t == null) SysCheck("Token count", "skip", "this TiinyOS doesn't count tokens")
                    else SysCheck("Token count", "ok", "the Tiiny's counts came")
                }
                check("Model Store") {
                    val n = TiinyApi(s.tiinyUrl, s.apiKey).store().size
                    if (n > 0) SysCheck("Model Store", "ok", "$n models offered") else SysCheck("Model Store", "fail", "empty", "Try again later: the Store may be down")
                }
                val base = TiinyApi.normalize(s.tiinyUrl)
                add(if (NpuFeed.status.live(base)) SysCheck("Live NPU status", "ok", "connected") else SysCheck("Live NPU status", "skip", "not connected now (the app asks every few seconds instead)"))
                add(if (NpuFeed.models.live(base)) SysCheck("Live models", "ok", "connected") else SysCheck("Live models", "skip", "not connected now (the app asks every 15 s instead)"))
            }
            // Connectors: each email account, each calendar link, the NAS agent.
            if (conn.mailboxes.isEmpty()) add(SysCheck("Email", "skip", "not set up", "Automate → Connectors"))
            // Named by the provider, not the address (the report is shared). Two accounts at one provider are numbered
            // (5.8.29): with the same name, the second took the first one's line, and one account was missing.
            val providers = conn.mailboxes.map { b -> b.user.substringAfter('@').ifBlank { b.host } }
            for ((i, b) in conn.mailboxes.withIndex()) {
                val nth = if (providers.count { it == providers[i] } > 1) " (${providers.take(i + 1).count { it == providers[i] }})" else ""
                val name = "Email ${providers[i]}$nth"
                check(name) { SysCheck(name, "ok", Mail.test(b).removePrefix("Works: ")) }
            }
            val links = conn.icsLinks.filter { it.isNotBlank() }
            if (links.isEmpty()) add(SysCheck("Calendars (iCal)", "skip", "not set up"))
            for ((i, l) in links.withIndex()) check("Calendar ${i + 1} (iCal)") {
                val (code, text) = fetchStart(l)
                when {
                    code in 200..299 && "BEGIN:VCALENDAR" in text -> SysCheck("Calendar ${i + 1} (iCal)", "ok", "the calendar came")
                    code in 200..299 -> SysCheck("Calendar ${i + 1} (iCal)", "fail", "the answer isn't a calendar", "Automate → Connectors: paste the private iCal (.ics) link again")
                    else -> SysCheck("Calendar ${i + 1} (iCal)", "fail", "HTTP $code", "The link may have been reset: copy it again from the calendar's settings")
                }
            }
            if (!conn.nasReady) add(SysCheck("NAS agent", "skip", "not set up", "Automate → Connectors → NAS agent"))
            else {
                check("NAS agent") {
                    val st = NasAgent.status(conn)
                    val v = st.optString("version").ifBlank { "(version unknown)" }
                    when {
                        !st.optBoolean("tiiny_ok") && locked502 -> SysCheck("NAS agent", "ok", if (awake == null) "$v works; the Tiiny is locked, so it waits for the unlock" else "$v works; the Tiiny's services are away")
                        !st.optBoolean("tiiny_ok") -> SysCheck("NAS agent", "fail", "$v works, but doesn't reach the Tiiny: ${st.optString("tiiny_error")}", "Automate → Connectors → NAS agent → Test, then Save")
                        // An update isn't a failure (5.8.34, for the app and TiinyOS; 5.8.78 for the agent too): ⬆, not ✗.
                        NasAgent.older(v, NasAgent.NEWEST) -> SysCheck("NAS agent", "new", "$v works; $NEWEST_TEXT ${NasAgent.NEWEST}", NasAgent.updateHow)
                        else -> SysCheck("NAS agent", "ok", "$v works and reaches the Tiiny")
                    }
                }
                add(
                    if (!s.nightShift) SysCheck("Night shift", "skip", "off", "Settings → Night shift")
                    else SysCheck("Night shift", "ok", "on, %02d:00 to %02d:00".format(s.nightFrom, s.nightTo)),
                )
                // The agent's own night check (agent 2.9.5), run now: what the NAS reaches.
                // The line is always there (5.8.28: with no answer to "what can you do" it was missing without a word).
                // Asked off the main thread (5.8.67): with no answer of the last 10 minutes kept it asks the agent, and
                // on 19 Dec 09:22 the line read "the agent didn't say what it can do (NetworkOnMainThreadException)".
                val feats = withContext(Dispatchers.IO) { runCatching { NasAgent.features(conn) }.getOrNull() }
                if (feats == null) add(SysCheck("NAS: night check", "skip", "the agent didn't say what it can do" + (NasAgent.featuresWhy?.let { " (${it.take(140)})" } ?: "")))
                else if ("check" !in feats) add(SysCheck("NAS: night check", "skip", "needs NAS agent 2.9.5 or newer"))
                else check("NAS: night check") {
                    val r = NasAgent.check(conn, now = true, nightly = nightly)
                    val items = r.optJSONArray("items")
                    // The NAS's Tiiny and NPU checks fail for the same lock: not counted again.
                    val bad = (0 until (items?.length() ?: 0)).mapNotNull { items!!.optJSONObject(it) }.filter { !it.optBoolean("ok") }
                        .filter { !(locked502 && it.optString("name") in setOf("Tiiny", "NPU")) }
                    if (items == null) SysCheck("NAS: night check", "skip", "no answer")
                    else if (bad.isEmpty() && locked502) SysCheck("NAS: night check", "ok", "${items.length()} checks from the NAS; the Tiiny's wait for " + if (awake == null) "the unlock" else "its services")
                    else if (bad.isEmpty()) SysCheck("NAS: night check", "ok", "${items.length()} checks from the NAS, all fine")
                    else SysCheck("NAS: night check", "fail", bad.joinToString("; ") { it.optString("name") + ": " + it.optString("detail") }.take(300),
                        // A hint that fits what failed (5.8.34 sent an NPU fault to "the NAS's connectors, its disk").
                        if (bad.all { it.optString("name") == "NPU" }) "The Tiiny's own fault report, read by the NAS. If models answer, the NPU is working again; the report stays in the Tiiny's status until its NPU restarts."
                        else "The NAS sees these: check what is named (an NPU fault is the Tiiny's own report; the rest is on the NAS's side: its connectors, its disk)")
                }
                check("Temperatures") {
                    val t = NasAgent.temps(conn)
                    when {
                        t == null -> SysCheck("Temperatures", "skip", "this agent doesn't read them")
                        t.temps.isNotEmpty() -> SysCheck("Temperatures", "ok", "${t.temps.size} sensors read")
                        // Set up, but not reading (5.8.22: shown as skipped, so a lost key went unnoticed).
                        t.state == "needs-key" -> SysCheck("Temperatures", "fail", "the Tiiny doesn't know the agent's key yet",
                            "Automate → Connectors → NAS agent → 📜 Set up temperatures")
                        t.state == "error" -> SysCheck("Temperatures", "fail", t.why.ifBlank { "the agent can't read them" },
                            "Automate → Connectors → NAS agent: temperatures")
                        else -> SysCheck("Temperatures", "skip", t.why.ifBlank { "none read yet (the agent asks every minute)" })
                    }
                }
            }
            // Web search, SearXNG, app updates, the VPN.
            check("Web search") {
                val found = WebSearch.search(s, "Tiiny AI", 3)
                if (found.hits.isEmpty()) SysCheck("Web search", "fail", "no results came back", "Try again in a minute; Settings → Web search")
                else SysCheck("Web search", "ok", "works via ${found.via}")
            }
            if (s.searxUrl.isBlank()) add(SysCheck("SearXNG", "skip", "not set up (the phone searches)"))
            else check("SearXNG") {
                val hits = WebSearch.searx(s.searxUrl, "Tiiny AI", 3)
                // Its version is its date (2025.3.14+…): over 120 days old, marked (its engines change often, 5.8.21).
                val age = WebSearch.searxAgeDays(s.searxUrl)
                when {
                    hits.isEmpty() -> SysCheck("SearXNG", "fail", "answers, but found nothing", "Its engines may be blocked for a while: try later")
                    age != null && age.first > 120 -> SysCheck("SearXNG", "fail", "answers; version ${age.second} is ${age.first} days old", "Update it: Settings → Web search → Set up SearXNG, the update step")
                    else -> SysCheck("SearXNG", "ok", "answers" + (age?.let { " (version ${it.second})" } ?: ""))
                }
            }
            check("App updates") {
                val now = AppUpdate.installed(app)
                // GitHub limiting requests while its short list holds nothing for this channel (5.8.112): not checked, and
                // no fault of anything set up here, so — and not ✗.
                val r = try { AppUpdate.latest(app) } catch (e: IllegalStateException) {
                    if (e.message == FEED_SILENT) return@check SysCheck("App updates", "skip", "not checked: GitHub is limiting requests from this internet address just now; the next test asks again")
                    throw e
                } ?: throw MediaException("GitHub didn't answer")
                if (AppUpdate.newer(r.version, now)) SysCheck("App updates", "new", "${r.version} is out; this is $now", "Settings → App updates → Update app")
                else SysCheck("App updates", "ok", "$now is the newest")
            }
            val vpn = vm?.state?.value?.vpn ?: VpnStatus(
                wireguardInstalled = Vpn.installed(app), permitted = Vpn.permitted(app), active = Vpn.active(app) && !TailscaleApp.on(app), tailscale = TailscaleApp.on(app),
                onHome = if (s.tiinyUrl.isBlank()) null else Vpn.onHomeNetwork(app, s.tiinyUrl, s.tiinyUrlAlt),
            )
            add(
                when {
                    !vpn.wireguardInstalled -> SysCheck("VPN (WireGuard)", "skip", "WireGuard isn't on this phone" + if (vpn.tailscale) "; the Tailscale app's VPN is on" else "")
                    !vpn.permitted -> SysCheck("VPN (WireGuard)", "fail", "the app may not switch WireGuard", "VPN → WireGuard → Allow controlling WireGuard")
                    else -> SysCheck("VPN (WireGuard)", "ok", (if (vpn.active) "on" else if (vpn.tailscale) "off; the Tailscale app's VPN is on" else if (vpn.other) "off; another VPN is on (or WireGuard with a new profile: VPN → WireGuard → Forget the learnt address)" else "off") + (vpn.onHome?.let { if (it) ", at home" else ", away from home" } ?: ""))
                },
            )
        }
}

private const val NEWEST_TEXT = "the newest is"

/** The first 200 KB of an https address (a calendar link): status and text. Only reads. */
private fun fetchStart(url: String): Pair<Int, String> {
    val u = java.net.URL(url)
    if (u.protocol != "https" && u.protocol != "http") throw MediaException("not a web address")
    Net.check(u, "The calendar link") // the link is a secret: plain http only at home (5.8.28)
    val c = u.openConnection() as java.net.HttpURLConnection
    c.connectTimeout = 10_000
    c.readTimeout = 20_000
    c.instanceFollowRedirects = true
    try {
        val code = c.responseCode
        val bytes = (if (code in 200..299) c.inputStream else c.errorStream)?.use { s ->
            val buf = java.io.ByteArrayOutputStream()
            val b = ByteArray(16_384)
            while (buf.size() < 200_000) { val n = s.read(b); if (n < 0) break; buf.write(b, 0, n) }
            buf.toByteArray()
        } ?: ByteArray(0)
        return code to String(bytes, Charsets.UTF_8)
    } finally {
        c.disconnect()
    }
}

/** A version in the device answer and its key ("os_version" first, then any "…version"); null if none. */
private fun versionIn(o: org.json.JSONObject): Pair<String, String>? {
    val all = ArrayList<Pair<String, String>>()
    fun walk(x: org.json.JSONObject, depth: Int) {
        if (depth > 3) return
        for (k in x.keys()) {
            val v = x.opt(k)
            if (k.contains("version", true) && v is String && v.isNotBlank()) all += k to v
            if (v is org.json.JSONObject) walk(v, depth + 1)
        }
    }
    walk(o, 0)
    return all.firstOrNull { (k, _) -> k.startsWith("os", true) || k.startsWith("system", true) || k.contains("tiinyos", true) } ?: all.firstOrNull()
}

/** What to do when a check failed with an exception, by what it was. */
private fun hintFor(name: String, why: String): String = when {
    name.startsWith("Email") && "password" in why.lowercase() -> "Automate → Connectors: most services need an app password"
    name.startsWith("Email") && "certificate" in why -> "Automate → Connectors → Forget certificate, then Test (at home)"
    name.startsWith("Email") -> "Automate → Connectors: check the address, port and SSL/TLS"
    name.startsWith("NAS agent") || name == "Temperatures" -> "Check the NAS is on; Automate → Connectors → NAS agent → Test"
    name.startsWith("Calendar") -> "Copy the private iCal link again from the calendar's settings"
    name.startsWith("Tiiny") || name == "TiinyOS service" || name == "Token count" || name == "Model Store" -> "Check the Tiiny is on and reachable (at home, or the VPN)"
    name == "Web search" || name == "SearXNG" -> "Settings → Web search: Test search"
    name == "App updates" -> "Try again later: GitHub didn't answer"
    else -> ""
}

/** Tests → System test: one button for every manual test, read-only; the checklist with reasons and what to do. */
@Composable
internal fun SystemTestSection(s: UiState, vm: MainViewModel, st: StudioViewModel) {
    val report by st.tests.system.collectAsState()
    Explain("One tap runs every Test button of the app: the Tiiny, unlocking, token count, Store, live channels, email, " +
            "calendars, NAS agent, web search, SearXNG, app updates and VPN. It only reads (it unlocks only a locked " +
            "Tiiny). ✗ says why and what to do; the list also goes to the log, and the last check is kept here.")
    var info by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = { st.tests.systemTest(vm) }, enabled = !report.running, modifier = Modifier.whyOff(off(report.running to "Checking already…")).weight(1f)) {
            BtnLabel(if (report.running) "Checking…" else "Run the system test", symbol = "🩺", note = "Checks every connection the app uses, one after the other")
        }
        if (report.running) DangerButton("Stop", { st.tests.stopSystemTest() }, Modifier.padding(start = 8.dp), symbol = "■", note = "Ends the system test now; the checks done so far stay in the list")
        androidx.compose.material3.IconButton(onClick = { info = true }, modifier = Modifier.hint("What the system test checks")) {
            Icon(androidx.compose.material.icons.Icons.Filled.Info, contentDescription = "What the system test checks", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (info) SystemTestInfo { info = false }
    if (report.checks.isNotEmpty()) Column(Modifier.padding(top = 4.dp)) {
        // The last check stays (also after a restart) until the next one replaces it.
        if (!report.running && report.at > 0) Text(
            "Last check: " + dayTime(report.at) + " · " + report.summary(),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        for (c in report.checks) Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(vertical = 2.dp)) {
            Text(
                c.mark, modifier = Modifier.padding(end = 8.dp),
                color = when (c.state) {
                    "ok" -> MaterialTheme.colorScheme.primary
                    "fail" -> MaterialTheme.colorScheme.error
                    "new" -> MaterialTheme.colorScheme.tertiary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Column {
                Text(c.name + if (c.reason.isNotBlank()) ": ${c.reason}" else "", style = MaterialTheme.typography.bodySmall)
                // ✗ opens its fix (5.8.21): the hint is a button to the place it names, where there is one.
                if ((c.state == "fail" || c.state == "new") && c.hint.isNotBlank()) {
                    val to = fixRoute(c.hint)
                    if (to != null) TextButton(onClick = { Nav.request.value = to }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp), modifier = Modifier.hint("Opens the page where this is set right")) {
                        Text("→ ${c.hint}", style = MaterialTheme.typography.bodySmall)
                    } else Text("→ ${c.hint}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        val ctx = androidx.compose.ui.platform.LocalContext.current
        Row {
            // Something failed: the test's lines and what led to them, explained by your Tiiny in a new chat.
            if (!report.running && report.checks.any { it.state == "fail" }) TextButton(onClick = { Nav.request.value = "analyse@${report.at}" }) {
                BtnLabel("Analyse", symbol = "🔬", note = "A model looks into this report and the log around it, in a new chat", link = true)
            }
            // ⧉ As text (5.8.21): with the state line on top, so pasted anywhere it explains itself.
            if (!report.running) TextButton(onClick = { Clip.copy(ctx, StateLine.build(ctx, s) + "\n\n" + report.text(), "System test") }) {
                BtnLabel("Copy as text", symbol = "⧉", note = "Copy the report, with the app's state on top")
            }
        }
    }
}


/** Where a test's hint leads, as a screen the app can open (✗ opens its fix); null when it names none. */
internal fun fixRoute(hint: String): String? = when {
    "WireGuard" in hint || "VPN" in hint -> "vpn"
    "Connectors" in hint || "Automate" in hint || "NAS agent" in hint -> "automations"
    "Activity" in hint -> "activity"
    "Settings" in hint || "App updates" in hint -> "settings"
    "System test" in hint -> "systemtest"
    else -> null
}

/** ⓘ What the system test checks, line by line (5.8.28). */
@Composable
internal fun SystemTestInfo(onClose: () -> Unit) {
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.92f),
        title = { ClosableTitle(onClose) { Text("What the system test checks") } },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(Space.gap)) {
                Text("It only reads: nothing is downloaded, loaded, deleted or changed. The one exception: a Tiiny that is locked is " +
                    "unlocked, if unlocking by itself is on and the app is open. What isn't set up is skipped (—), not failed.", style = MaterialTheme.typography.bodyMedium)
                for ((name, what) in listOf(
                    "Tiiny (address, API key)" to "The Tiiny answers at its address and takes your key. HTTP 502 means locked after a restart.",
                    "TiinyOS service" to "Its version, as the Tiiny reports it (TiinyOS on your computer has a version of its own).",
                    "Unlock Tiiny" to "Locked or not; a locked one is unlocked here (see above), and the lines before it are set right afterwards.",
                    "Unlocking after a restart" to "Which way is set up: directly with the Tiiny's password, or through the NAS's login.",
                    "NAS login (unlocking)" to "The SSH login to the NAS works (only when it's the way used).",
                    "Token count" to "The Tiiny's own count of tokens can be read: per model today, and by who asked.",
                    "Model Store" to "The Store's list can be read.",
                    "Live NPU status, Live models" to "The Tiiny's live channels (TiinyOS service 0.1.61) open and send.",
                    "Email" to "Each mailbox logs in (read-only).",
                    "Calendars (iCal)" to "Each calendar link answers with a calendar.",
                    "NAS agent" to "It answers over its pinned encrypted link, reaches the Tiiny, and is the version this app expects.",
                    "Night shift" to "On or off, and its hours.",
                    "NAS: night check" to "The agent's own check, run now: what the NAS reaches (the Tiiny, the NPU, temperatures, email, calendar, SearXNG's age, its disk).",
                    "Temperatures" to "The NAS reads the Tiiny's sensors.",
                    "Web search" to "A search comes back, and by which way.",
                    "SearXNG" to "Your SearXNG answers, and how old its version is.",
                    "App updates" to "GitHub answers, and whether a newer version is out (that shows as ⬆: no fault).",
                    "VPN (WireGuard)" to "Installed, allowed, on or off, and whether the phone is at home.",
                )) Text("• $name: $what", style = MaterialTheme.typography.bodySmall)
                Text("⬆ means it works and an update is out (the app, the TiinyOS service, the NAS agent). ✗ says why and what to do; where there's a page for the fix, the hint is a button to it. The list also goes " +
                    "to the log. The nightly run (Settings → In the background) is the same test without the unlock in the background.", style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {},
    )
}
