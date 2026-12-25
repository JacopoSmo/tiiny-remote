package app.tiinyremote

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.filled.Share
import android.Manifest
import android.app.Application
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.Delete
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// Automate's state: automations, results, connectors and their tests.
/** Automations: the list, running one now, results (phone and NAS), and the connectors. */
class AutoViewModel(app: Application) : AndroidViewModel(app) {
    init {
        NasAgent.init(app)
    }

    /**
     * The open section (list, results, connectors) and where the page was scrolled. Going back to Automate (from the log
     * opened by a test answer, say) shows them as they were; opening it from the side menu starts on the list, at the top.
     */
    var section by mutableStateOf("list")
    val scroll = androidx.compose.foundation.ScrollState(0)
    var cameBack = false

    fun openFresh() {
        section = "list"
        viewModelScope.launch { scroll.scrollTo(0) }
    }

    private val store = AutoStore(app)
    private val _list = MutableStateFlow(store.automations())
    val list: StateFlow<List<Automation>> = _list.asStateFlow()
    private val _runs = MutableStateFlow(store.runs())
    val runs: StateFlow<List<AutoRun>> = _runs.asStateFlow()
    private val _nasRuns = MutableStateFlow<List<AutoRun>>(emptyList())
    val nasRuns: StateFlow<List<AutoRun>> = _nasRuns.asStateFlow()
    private val _conn = MutableStateFlow(store.connectors())
    val connectors: StateFlow<Connectors> = _conn.asStateFlow()
    /** What a run started here is doing right now, per automation. */
    private val _running = MutableStateFlow<Map<String, String>>(emptyMap())
    val running: StateFlow<Map<String, String>> = _running.asStateFlow()
    private val _note = MutableStateFlow<String?>(null)
    val note: StateFlow<String?> = _note.asStateFlow()

    fun noteShown() {
        _note.value = null
    }

    private var asking: kotlinx.coroutines.Job? = null
    private var askedAt = 0L

    /** [force]: the NAS agent said a result came (read even within 5 s of the last time). */
    fun refresh(force: Boolean = false) {
        _list.value = store.automations()
        _runs.value = store.runs()
        // One question to the NAS at a time, and none again within 5 s: opening the page doesn't ask twice.
        val now = System.currentTimeMillis()
        if (force && asking?.isActive == true) { again = true; return } // read once more when this one is done
        if (_conn.value.nasReady && asking?.isActive != true && (force || now - askedAt > 5_000)) asking = viewModelScope.launch {
            askedAt = now
            _nasRuns.value = try {
                withContext(Dispatchers.IO) { NasAgent.runs(_conn.value) }.also { runsFailed = false; _nasRunning.value = NasAgent.runningNow.orEmpty() }
            } catch (e: Exception) {
                // The read itself is quiet: a failure goes to the log once, when it starts failing.
                if (!runsFailed) ApiLog.add("NAS agent: the results couldn't be read (${e.message})", "Automate", isProblem = true)
                runsFailed = true
                // The results read before stay on the page (5.8.41): emptied, they vanished from Results whenever the
                // NAS couldn't be reached (away, NAS off) and came back with it.
                _nasRuns.value
            }
            if (again) { again = false; asking = null; refresh(force = true) }
        }
    }
    private var again = false
    private var runsFailed = false

    /** ↶ Undo (5.8.21): the list as it was before the last change or deletion, and what that was. */
    private val _listUndo = MutableStateFlow<Pair<String, List<Automation>>?>(null)
    val listUndo: StateFlow<Pair<String, List<Automation>>?> = _listUndo.asStateFlow()

    fun undoListChange() {
        val (_, before) = _listUndo.value ?: return
        val now = _list.value
        store.saveAutomations(before)
        _list.value = before
        // Each changed one scheduled again (or cancelled); the NAS gets its list if any of them was or is there.
        // Only the changed ones (5.8.84): every automation was queued anew, which cancelled the untouched ones' waiting starts too.
        for (a in changedBy(before, now)) AutoScheduler.schedule(getApplication(), a)
        for (a in now) if (before.none { it.id == a.id }) AutoScheduler.cancel(getApplication(), a.id)
        if ((before + now).any { it.where == "nas" }) pushNas()
        _listUndo.value = null
        ApiLog.add("Automations: ↶ undone", "Automate")
    }

    fun listUndoSeen() { _listUndo.value = null }

    fun save(a: Automation) {
        val item = if (a.id.isBlank()) a.copy(id = Automation.newId()) else a
        val old = _list.value.firstOrNull { it.id == item.id }
        if (old != null && old != item && old.enabled == item.enabled) _listUndo.value = "Changed \"${item.name}\"" to _list.value
        val next = if (old == null) _list.value + item else _list.value.map { if (it.id == item.id) item else it }
        store.saveAutomations(next)
        _list.value = next
        AutoScheduler.schedule(getApplication(), item)
        // The NAS gets its list again when a NAS automation changed (or one moved away from it).
        if (item.where == "nas" || old?.where == "nas") pushNas()
    }

    fun delete(a: Automation) {
        _listUndo.value = "Deleted \"${a.name}\"" to _list.value
        val next = _list.value.filter { it.id != a.id }
        store.saveAutomations(next)
        _list.value = next
        AutoScheduler.cancel(getApplication(), a.id)
        if (a.where == "nas") pushNas()
    }

    fun setEnabled(a: Automation, on: Boolean) = save(a.copy(enabled = on))

    fun runNow(a: Automation) {
        if (a.id in _running.value) return
        if (a.where == "nas") {
            viewModelScope.launch {
                val before = (try {
                    withContext(Dispatchers.IO) { NasAgent.runs(_conn.value) }
                } catch (e: Exception) {
                    _nasRuns.value
                }).map { it.id }.toSet()
                try {
                    withContext(Dispatchers.IO) { NasAgent.runNow(_conn.value, a.id) }
                } catch (e: Exception) {
                    _note.value = e.message
                    return@launch
                }
                // Shown on its card while the NAS works; its result appears under Results by itself (checked every 10 s,
                // at most 16 minutes: an automation's own limit is 15). Every 2 s once ■ Stop was pressed (5.8.86).
                _running.update { it + (a.id to "Running on the NAS…") }
                // For ⏳: said by kind and name, its model marked (the Tiiny lists the NAS's work without saying what).
                val noted = Work.note("NAS agent", "${if (a.kind == "agent") "Agent" else "Process"}: ${a.name.ifBlank { "unnamed" }} is running", "automations", a.model)
                try {
                    val end = System.currentTimeMillis() + 16 * 60_000L
                    while (System.currentTimeMillis() < end) {
                        val stopping = _running.value[a.id] == STOPPING
                        kotlinx.coroutines.delay(if (stopping) 2_000 else 10_000)
                        val runs = try {
                            withContext(Dispatchers.IO) { NasAgent.runs(_conn.value) }
                        } catch (e: Exception) {
                            continue
                        }
                        _nasRuns.value = runs
                        _nasRunning.value = NasAgent.runningNow.orEmpty()
                        if (runs.any { it.automationId == a.id && it.id !in before }) return@launch
                        // Stopped (5.8.86): the NAS no longer lists it as running, and keeps nothing of it.
                        if (stopping && NasAgent.runningNow?.contains(a.id) == false) {
                            _note.value = "\"${a.name.ifBlank { "Automation" }}\" stopped on the NAS. Nothing of it is kept."
                            return@launch
                        }
                    }
                    // No result in that time: said (5.8.84). The card's line just went.
                    _note.value = nasRunLate(a.name)
                    ApiLog.add("Automation \"${a.name}\": no result from the NAS after 16 minutes of checking", "Automate", isProblem = true)
                } finally {
                    Work.release(noted)
                    _running.update { it - a.id }
                }
            }
            return
        }
        // Started by its schedule a moment ago and still at work (5.8.112): not a second time beside it.
        if (AutoRunner.isRunning(a.id)) { _note.value = "\"${a.name.ifBlank { "unnamed" }}\" is running already (its schedule started it). Wait until it's done."; return }
        _running.update { it + (a.id to "Starting…") }
        // Kept alive in the background (the app may be left while the model loads and writes).
        Background.set(getApplication(), "auto-${a.id}", "Running \"${a.name.take(40)}\"")
        viewModelScope.launch {
            try {
                AutoRunner.run(getApplication(), a) { what -> _running.update { if (it[a.id] == STOPPING) it else it + (a.id to what) } }
            } finally {
                Background.set(getApplication(), "auto-${a.id}", null)
                _running.update { it - a.id }
                _runs.value = store.runs()
            }
        }
    }

    /** ■ Stop for a run on the phone (5.8.83), or on the NAS (5.8.86, agent 2.9.29): nothing of it is kept; models unloaded for it come back. */
    fun stopRun(a: Automation) {
        if (a.where == "nas") {
            if (!canStopOnNas()) return
            val tracked = a.id in _running.value
            _running.update { it + (a.id to STOPPING) }
            viewModelScope.launch {
                val was = try {
                    withContext(Dispatchers.IO) { NasAgent.stopRun(_conn.value, a.id) }
                } catch (e: Exception) {
                    _note.value = "Couldn't stop it on the NAS: ${e.message}"
                    if (tracked) _running.update { it + (a.id to "Running on the NAS…") } else _running.update { it - a.id }
                    return@launch
                }
                ApiLog.add("Automation \"${a.name}\": ■ Stop sent to the NAS" + if (was) "" else " (it had ended already)", "Automate")
                if (!was) _note.value = "\"${a.name.ifBlank { "Automation" }}\" had ended already on the NAS."
                // One the app didn't start itself (started by its schedule): its line goes once the NAS no longer lists it.
                if (!tracked) {
                    repeat(30) {
                        kotlinx.coroutines.delay(2_000)
                        runCatching { withContext(Dispatchers.IO) { NasAgent.runs(_conn.value) } }.onSuccess { _nasRuns.value = it }
                        _nasRunning.value = NasAgent.runningNow.orEmpty()
                        if (NasAgent.runningNow?.contains(a.id) != true) { _running.update { it - a.id }; return@launch }
                    }
                    _running.update { it - a.id }
                }
            }
            return
        }
        if (a.id !in _running.value) return
        _running.update { it + (a.id to STOPPING) }
        AutoRunner.stop(a.id)
    }

    /** Can a run on the NAS be stopped: the agent has "stop_run" (2.9.29). */
    fun canStopOnNas(): Boolean = NasAgent.featuresKnown(_conn.value)?.contains("stop_run") == true

    private val _nasRunning = MutableStateFlow<Set<String>>(emptySet())
    /** The automations the NAS says are running now (agent 2.9.29), also those its schedule started. */
    val nasRunning: StateFlow<Set<String>> = _nasRunning.asStateFlow()

    private val _hidden = MutableStateFlow<Set<String>>(emptySet())
    /** Results deleted a moment ago: hidden at once, gone for good after a few seconds unless Undo. */
    val hidden: StateFlow<Set<String>> = _hidden.asStateFlow()
    private val _undo = MutableStateFlow<Int?>(null)
    /** How many results the Undo bar offers to bring back (null: no bar). */
    val undo: StateFlow<Int?> = _undo.asStateFlow()
    private var pendingDelete: kotlinx.coroutines.Job? = null
    private var pendingRuns: List<AutoRun> = emptyList()

    /** Deletes results, the phone's and the NAS's, as the Gallery does: at once, with a few seconds to Undo. */
    fun deleteRuns(rs: List<AutoRun>) {
        if (rs.isEmpty()) return
        pendingDelete?.cancel()
        commitDelete(pendingRuns)
        pendingRuns = rs
        // Added to what is hidden (5.8.112): an earlier delete's NAS results stay hidden until the NAS has answered.
        _hidden.value = _hidden.value + rs.map { it.id }
        _undo.value = rs.size
        pendingDelete = viewModelScope.launch {
            kotlinx.coroutines.delay(6_000)
            commitDelete(rs)
            pendingRuns = emptyList()
            _undo.value = null
        }
    }

    fun undoDelete() {
        pendingDelete?.cancel()
        _hidden.value = _hidden.value - pendingRuns.map { it.id }.toSet()
        pendingRuns = emptyList()
        _undo.value = null
    }

    private fun commitDelete(rs: List<AutoRun>) {
        if (rs.isEmpty()) return
        store.deleteRuns(rs.filter { it.where != "nas" }.map { it.id }.toSet())
        _runs.value = store.runs()
        val nas = rs.filter { it.where == "nas" }
        if (nas.isNotEmpty()) viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { NasAgent.deleteRuns(_conn.value, nas.map { it.id }) }
                _nasRuns.value = _nasRuns.value.filter { r -> nas.none { it.id == r.id } }
            } catch (e: Exception) {
                _note.value = "Couldn't delete the NAS's results: ${e.message}"
            } finally {
                // Shown again only now: gone from the list, or still there because the NAS didn't delete them.
                _hidden.value = _hidden.value - nas.map { it.id }.toSet()
            }
        }
        _hidden.value = _hidden.value - rs.filter { it.where != "nas" }.map { it.id }.toSet()
    }

    /** The page is closed for good within the Undo time (5.8.112): the delete is carried out, not forgotten. */
    override fun onCleared() {
        val rs = pendingRuns
        pendingRuns = emptyList()
        if (rs.isNotEmpty()) runCatching {
            store.deleteRuns(rs.filter { it.where != "nas" }.map { it.id }.toSet())
            val nas = rs.filter { it.where == "nas" }.map { it.id }
            val conn = _conn.value
            if (nas.isNotEmpty()) Thread({ runCatching { NasAgent.deleteRuns(conn, nas) } }, "delete-runs").apply { isDaemon = true; start() }
        }
        super.onCleared()
    }

    /** Saves; answerAt names the card ("email", "nas") whose Save was tapped: the answer shows right under its button. */
    /** The connector secrets this phone stored but can't open now (5.8.85), and forgetting them. */
    fun unopenedSecrets(): List<String> = store.unopenedSecrets()
    fun forgetUnopened() { store.forgetUnopened(); _conn.value = store.connectors() }

    /** Kept only (no settings sent to the NAS): before 🔑 New key, whose own check sends them after. */
    fun keepConnectors(c: Connectors) {
        store.saveConnectors(c.copy(mail = c.mail.map { m -> m.copy(ok = store.connectors().mail.any { it.same(m) && it.ok }) }))
        _conn.value = store.connectors()
    }

    fun saveConnectors(c: Connectors, answerAt: String? = null) {
        // An account keeps "tested ✓" only while nothing in it changed.
        val before = store.connectors().mail
        store.saveConnectors(c.copy(mail = c.mail.map { m -> m.copy(ok = before.any { it.same(m) && it.ok }) }))
        _conn.value = store.connectors()
        if (c.nasReady) pushNas(answerAt)
        else answerAt?.let { _tests.value = _tests.value + (it to TestResult(true, "Saved.")) }
    }

    /** Tests every set-up account, one after another; each answer shows under its account (key "email:<user>"). */
    fun testEmail(c: Connectors) = viewModelScope.launch {
        // Really one after another: two accounts on the same server at once (two Gmail ones) made one of them time out.
        c.mailboxes.forEach { b -> _testing.value = _testing.value + "email:${b.user}"; _tests.value = _tests.value + ("email:${b.user}" to null) }
        c.mailboxes.forEach { b -> runTest("email:${b.user}", "Email ${b.user}") { testMailbox(b) } }
    }

    private fun testMailbox(b: Mailbox): String {
        val r = try {
            try {
                Mail.test(b)
            } catch (e: Exception) {
                // A slow answer once (Gmail now and then): one more try before it counts.
                if (generateSequence<Throwable>(e) { it.cause }.none { it is java.net.SocketTimeoutException || "timed out" in (it.message ?: "") }) throw e
                ApiLog.add("Email ${b.user}: no answer in time, trying once more", "Automate", isProblem = false)
                Mail.test(b)
            }
        } catch (e: Exception) {
            val why = generateSequence<Throwable>(e) { it.cause }.toList()
            throw MediaException("Didn't work: " + when {
                why.any { it is java.net.UnknownHostException } -> "the server ${b.host} wasn't found. Check its address."
                why.any { it is java.net.SocketTimeoutException || "timed out" in (it.message ?: "") } ->
                    "${b.host} didn't answer in time, twice. Try again in a minute; if it stays, check the address and port."
                why.any { it is java.net.ConnectException } ->
                    "no answer from ${b.host} on port ${b.port}. Check the address, port and SSL/TLS."
                why.any { "pinned certificate differs" in (it.message ?: "") } ->
                    "the server's certificate differs from the pinned one. If you set the Bridge up anew, tap Forget certificate, then Test."
                why.any { it is javax.mail.AuthenticationFailedException } ->
                    "the server refused the user or password. Most services need an app password, not your normal one."
                else -> e.message ?: e.javaClass.simpleName
            })
        }
        // Worked: the account folds to one line from now on.
        val now = store.connectors()
        if (now.mail.any { it.same(b) && !it.ok }) {
            store.saveConnectors(now.copy(mail = now.mail.map { if (it.same(b)) it.copy(ok = true) else it }))
            _conn.value = store.connectors()
        }
        return r
    }

    /** A test's answer, shown under its Test button (ok: it worked). */
    data class TestResult(val ok: Boolean, val text: String)

    /** Tests in progress or answered, per connector ("email", "nas"): null = not tested since the screen opened. */
    private val _tests = MutableStateFlow<Map<String, TestResult?>>(emptyMap())
    val tests: StateFlow<Map<String, TestResult?>> = _tests.asStateFlow()
    private val _testing = MutableStateFlow<Set<String>>(emptySet())
    val testing: StateFlow<Set<String>> = _testing.asStateFlow()

    private fun test(key: String, label: String, block: () -> String) = viewModelScope.launch { runTest(key, label, block) }

    private suspend fun runTest(key: String, label: String, block: () -> String) {
        _testing.value = _testing.value + key
        _tests.value = _tests.value + (key to null)
        val r = try {
            TestResult(true, withContext(Dispatchers.IO) { block() })
        } catch (e: Exception) {
            TestResult(false, e.message ?: e.javaClass.simpleName)
        }
        ApiLog.add("$label test: ${r.text}", "Automate", isProblem = !r.ok)
        _tests.value = _tests.value + (key to r)
        _testing.value = _testing.value - key
    }

    // The settings go first (5.8.22): right after Save they may still be on the way, and the test push would find
    // no ntfy address yet. The same settings within a minute aren't sent twice.
    fun testNas(c: Connectors) = test("nas", "NAS agent") {
        if (c.nasUrl.trim() == store.connectors().nasUrl.trim()) runCatching { NasAgent.push(getApplication()) }
        NasAgent.test(c)
    }

    /** 🔑 New key for the agent: a new token and certificate, kept here at once ([onToken] fills the field). */
    fun rotateNas(c: Connectors, onToken: (String) -> Unit) = test("nas", "NAS agent: new key") {
        val t = NasAgent.rotate(c)
        // Kept at once (only here: the agent takes the new key when it starts again, a moment later)…
        store.saveConnectors(store.connectors().copy(nasToken = t))
        _conn.value = store.connectors()
        viewModelScope.launch { onToken(t) }
        // …then, with the agent back, a check with the new key, and the settings sent with it.
        Thread.sleep(5_000)
        val back = runCatching { NasAgent.test(_conn.value) }
        viewModelScope.launch { if (back.isSuccess) pushNas(null) }
        "New key made and kept here" + (if (back.isSuccess) "; the agent works with it." else "; the agent is starting again: Test in a moment.") +
            " Another app using this agent needs the new token: on the NAS, sudo docker exec tiiny-agent cat /data/token " +
            "(then ⊘ Forget certificate there)."
    }

    /** A card's answer goes once one of its fields changes: it was about what was there before. */
    fun clearTest(key: String) {
        if (_tests.value[key] != null) _tests.value = _tests.value - key
    }

    private fun pushNas(answerAt: String? = null) {
        if (!_conn.value.nasReady) return
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { NasAgent.push(getApplication()) }
                val push = if (_conn.value.ntfyUrl.isNotBlank()) " Results also come as ntfy pushes (Test sends one)." else ""
                answerAt?.let { _tests.value = _tests.value + (it to TestResult(true, "Saved and sent to the NAS agent.$push")) }
            } catch (e: Exception) {
                val msg = "Saved on this phone, but the NAS agent couldn't be updated: ${e.message}"
                if (answerAt != null) _tests.value = _tests.value + (answerAt to TestResult(false, msg)) else _note.value = msg
            }
        }
    }
}

/** Of the list as it was [before], those an Undo brings back or changes: not in [now], or different there. */
internal fun changedBy(before: List<Automation>, now: List<Automation>): List<Automation> {
    val byId = now.associateBy { it.id }
    return before.filter { byId[it.id] != it }
}

/** What is said when a run started on the NAS showed no result while the app checked for it. */
/** A run's line while its ■ Stop is under way. */
internal const val STOPPING = "Stopping…"

internal fun nasRunLate(name: String) =
    "No result from the NAS for \"${name.take(40).ifBlank { "unnamed" }}\" after 16 minutes. If it still comes, it shows under Results; Connectors has the NAS agent's log."
