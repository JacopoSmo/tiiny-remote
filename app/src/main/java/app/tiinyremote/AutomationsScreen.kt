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
import androidx.compose.material3.OutlinedTextField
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

    fun refresh() {
        _list.value = store.automations()
        _runs.value = store.runs()
        // One question to the NAS at a time, and none again within 5 s: opening the page doesn't ask twice.
        val now = System.currentTimeMillis()
        if (_conn.value.nasReady && asking?.isActive != true && now - askedAt > 5_000) asking = viewModelScope.launch {
            askedAt = now
            _nasRuns.value = try {
                withContext(Dispatchers.IO) { NasAgent.runs(_conn.value) }
            } catch (e: Exception) {
                emptyList()
            }
        }
    }

    fun save(a: Automation) {
        val item = if (a.id.isBlank()) a.copy(id = Automation.newId()) else a
        val old = _list.value.firstOrNull { it.id == item.id }
        val next = if (old == null) _list.value + item else _list.value.map { if (it.id == item.id) item else it }
        store.saveAutomations(next)
        _list.value = next
        AutoScheduler.schedule(getApplication(), item)
        // The NAS gets its list again when a NAS automation changed (or one moved away from it).
        if (item.where == "nas" || old?.where == "nas") pushNas()
    }

    fun delete(a: Automation) {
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
                // at most 16 minutes: an automation's own limit is 15).
                _running.update { it + (a.id to "Running on the NAS…") }
                try {
                    repeat(96) {
                        kotlinx.coroutines.delay(10_000)
                        val runs = try {
                            withContext(Dispatchers.IO) { NasAgent.runs(_conn.value) }
                        } catch (e: Exception) {
                            return@repeat
                        }
                        _nasRuns.value = runs
                        if (runs.any { it.automationId == a.id && it.id !in before }) return@launch
                    }
                } finally {
                    _running.update { it - a.id }
                }
            }
            return
        }
        _running.update { it + (a.id to "Starting…") }
        // Kept alive in the background (the app may be left while the model loads and writes).
        Background.set(getApplication(), "auto-${a.id}", "Running \"${a.name.take(40)}\"")
        viewModelScope.launch {
            try {
                AutoRunner.run(getApplication(), a) { what -> _running.update { it + (a.id to what) } }
            } finally {
                Background.set(getApplication(), "auto-${a.id}", null)
                _running.update { it - a.id }
                _runs.value = store.runs()
            }
        }
    }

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
        _hidden.value = rs.map { it.id }.toSet()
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
        pendingRuns = emptyList()
        _hidden.value = emptySet()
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
            }
        }
        _hidden.value = _hidden.value - rs.map { it.id }.toSet()
    }

    /** Saves; answerAt names the card ("email", "nas") whose Save was tapped: the answer shows right under its button. */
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

    fun testNas(c: Connectors) = test("nas", "NAS agent") { NasAgent.test(c) }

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

/** An agent's tools, alphabetical: key, sign, name. */
private val AGENT_TOOLS = listOf(
    Triple("calendar", "📅", "Calendar"), Triple("email", "✉️", "Email"), Triple("news", "📰", "News"),
    Triple("pages", "📄", "Open pages"), Triple("web", SIGN_WEB, "Web search"),
)

private val runTime = DateTimeFormatter.ofPattern("EEE d MMM HH:mm", Locale.ENGLISH)

private fun fmtTime(ms: Long) = runTime.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutomationsScreen(s: UiState, st: StudioViewModel, av: AutoViewModel, openChat: () -> Unit, openLogs: () -> Unit = {}) {
    val list by av.list.collectAsState()
    val runs by av.runs.collectAsState()
    val nasRuns by av.nasRuns.collectAsState()
    val running by av.running.collectAsState()
    val conn by av.connectors.collectAsState()
    val note by av.note.collectAsState()
    var editing by remember { mutableStateOf<Automation?>(null) }
    var section by av::section // list, results, connectors; kept in the view model, so coming back opens the same one
    var agentInfo by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (av.cameBack) av.cameBack = false
        else {
            section = "list"
            av.scroll.scrollTo(0)
        }
        av.refresh()
    }

    Column(Modifier.fillMaxSize().verticalScroll(av.scroll).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = section == "list", onClick = { section = "list" }, label = { SignText(sign("Automate") + " Automate") })
            FilterChip(selected = section == "results", onClick = { section = "results"; av.refresh() }, label = { Text("Results") })
            FilterChip(selected = section == "connectors", onClick = { section = "connectors" }, label = { Text("Connectors") })
        }
        note?.let { n ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(n, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { av.noteShown() }) { Text("OK") }
                }
            }
        }
        when (section) {
            "results" -> {
                val hidden by av.hidden.collectAsState()
                ResultsList((runs + nasRuns).filter { it.id !in hidden }, st, av, openChat)
            }
            "connectors" -> ConnectorsCard(conn, av, openLogs)
            else -> {
                Text(
                    "A process fetches something (news, your calendar, email), a model works on it, and you get the result. " +
                        "An agent gets a goal and tools and decides its own steps.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Alphabetical: Agent, then Process.
                    OutlinedButton(onClick = { editing = Automation("", "New agent", kind = "agent", time = "", tools = setOf("web", "pages")) }) {
                        BtnLabel("Agent", AgentIcon)
                    }
                    OutlinedButton(onClick = { editing = Automation("", "New process") }) { BtnLabel("Process", ProcessIcon) }
                    TextButton(onClick = { agentInfo = true }) { SignText(SIGN_INFO) }
                }
                Text("Start from an example:", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (t in AUTOMATION_TEMPLATES) {
                        TextButton(onClick = { editing = t }) { Text("+ ${t.name}") }
                    }
                }
                if (list.isEmpty()) Text("No automations yet.", style = MaterialTheme.typography.bodyMedium)
                for (a in list) {
                    val last = (runs + nasRuns).filter { it.automationId == a.id }.maxByOrNull { it.at }
                    AutomationCard(a, running[a.id], last, onEdit = { editing = a }, onRun = { av.runNow(a) }, onEnable = { av.setEnabled(a, it) })
                }
                if (list.any { it.where == "phone" && it.scheduled }) {
                    Text(
                        "Phone automations run about at their time, even with the app closed, when the phone can reach the Tiiny " +
                            "(home Wi-Fi, or the VPN already on). Android may delay them by some minutes while the phone sleeps.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
    editing?.let { e -> AutomationEditor(e, s.models, conn, onSave = { av.save(it); editing = null }, onDelete = { av.delete(it); editing = null }) { editing = null } }
    if (agentInfo) AgentInfo { agentInfo = false }
}

@Composable
private fun AutomationCard(a: Automation, doing: String?, last: AutoRun?, onEdit: () -> Unit, onRun: () -> Unit, onEnable: (Boolean) -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onEdit)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SignText((if (a.kind == "agent") "$SIGN_AGENT " else "$SIGN_PROCESS ") + a.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Switch(checked = a.enabled, onCheckedChange = onEnable)
            }
            val what = if (a.kind == "agent") "Tools: " + AGENT_TOOLS.filter { it.first in a.tools }.joinToString(", ") { it.third }.ifBlank { "none" }
            else mapOf("web" to "Web search", "news" to "News", "calendar" to "Calendar", "email" to "Email")[a.source] ?: "No input"
            Text(
                "${a.whenText()} · ${if (a.where == "nas") "on the NAS" else "on the phone"} · $what",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (doing != null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(doing, style = MaterialTheme.typography.bodySmall)
            } else last?.let {
                Text(
                    "Last: ${fmtTime(it.at)} · " + if (it.ok) "done" else "failed: ${it.text.take(80)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (it.ok) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row {
                TextButton(onClick = onRun, enabled = doing == null) { BtnLabel("Run now", symbol = "▶") }
                TextButton(onClick = onEdit) { BtnLabel("Edit", symbol = "✎") }
            }
        }
    }
}

/** How Automate's results can be ordered. */
private val RESULT_SORTS = listOf("new" to "Newest first", "old" to "Oldest first", "name" to "By automation", "problems" to "Problems first")

/**
 * Automate → Results: sorted as chosen (by automation: grouped under its name), long-press to mark (as in the
 * Gallery): All, Share, Delete (with Undo), ✕.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ResultsList(all: List<AutoRun>, st: StudioViewModel, av: AutoViewModel, openChat: () -> Unit) {
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val ctx = LocalContext.current
    var sort by rememberSaveable { mutableStateOf("new") }
    var selected by remember { mutableStateOf(setOf<String>()) }
    val undo by av.undo.collectAsState()
    val runs = when (sort) {
        "old" -> all.sortedBy { it.at }
        "name" -> all.sortedWith(compareBy<AutoRun> { it.name.lowercase() }.thenByDescending { it.at })
        "problems" -> all.sortedWith(compareBy<AutoRun> { it.ok }.thenByDescending { it.at })
        else -> all.sortedByDescending { it.at }
    }
    val marked = runs.filter { it.id in selected }
    androidx.activity.compose.BackHandler(enabled = marked.isNotEmpty()) { selected = emptySet() }
    fun share(rs: List<AutoRun>) {
        val text = rs.joinToString("\n\n---\n\n") { "${it.name} · ${fmtTime(it.at)}\n\n${it.text}" }
        ctx.startActivity(android.content.Intent.createChooser(
            android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text),
            "Share results",
        ))
    }
    undo?.let { n ->
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
            Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("$n result${if (n != 1) "s" else ""} deleted", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                TextButton(onClick = { av.undoDelete() }) { Text("Undo") }
            }
        }
    }
    if (marked.isNotEmpty()) Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("${marked.size} marked", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        TextButton(onClick = { selected = runs.map { it.id }.toSet() }) { Text("All") }
        TextButton(onClick = { share(marked) }) { BtnLabel("Share", androidx.compose.material.icons.Icons.Filled.Share) }
        TextButton(onClick = { av.deleteRuns(marked); selected = emptySet() }) { BtnLabel("Delete", androidx.compose.material.icons.Icons.Filled.Delete) }
        TextButton(onClick = { selected = emptySet() }) { Text("✕") }
    } else if (all.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { SettingDropdown("Sort", RESULT_SORTS, sort) { sort = it } }
    }
    if (all.isEmpty()) Text("No results yet. Run an automation, or wait for its time.", style = MaterialTheme.typography.bodyMedium)
    else if (marked.isEmpty()) Text(
        "Long-press a result to mark it (then tap others): share or delete several at once.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    var lastGroup: String? = null
    for (r in runs) androidx.compose.runtime.key(r.id) {
        if (sort == "name" && r.name != lastGroup) {
            lastGroup = r.name
            Text("${r.name} (${runs.count { it.name == r.name }})", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
        }
        var open by remember { mutableStateOf(false) }
        val on = r.id in selected
        fun toggle() { selected = if (on) selected - r.id else selected + r.id }
        Card(
            Modifier.fillMaxWidth()
                .combinedClickable(onClick = { if (marked.isNotEmpty()) toggle() else open = !open }, onLongClick = { toggle() })
                .then(if (on) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)) else Modifier),
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    (if (on) "✓ " else "") + (if (r.ok) "" else "⚠ ") + r.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (r.ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                )
                Text(
                    fmtTime(r.at) + (if (r.where == "nas") " · NAS" else " · phone") + (r.model.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (open && marked.isEmpty()) {
                    androidx.compose.foundation.text.selection.SelectionContainer { MarkdownText(r.text) }
                    if (r.steps.isNotEmpty()) Text(
                        "Steps:\n" + r.steps.joinToString("\n") { "• $it" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row {
                        if (r.ok) TextButton(onClick = { st.startChatWith(r.name, r.text); openChat() }) { BtnLabel("Continue in chat", symbol = "💬") }
                        TextButton(onClick = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(r.text)) }) { BtnLabel("Copy", symbol = "⧉") }
                        TextButton(onClick = { av.deleteRuns(listOf(r)) }) { BtnLabel("Delete", androidx.compose.material.icons.Icons.Filled.Delete) }
                    }
                } else Text(r.text.replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1").replace(Regex("[#*_`>]"), "").replace(Regex("\\s+"), " ").trim().take(140), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun ConnectorsCard(conn: Connectors, av: AutoViewModel, openLogs: () -> Unit) {
    val ctx = LocalContext.current
    val testing by av.testing.collectAsState()
    val tests by av.tests.collectAsState()
    var calOk by remember { mutableStateOf(PhoneCalendar.allowed(ctx)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { calOk = it }
    // The email accounts as typed (port 0: the field is empty); at least one form.
    // The fields start again from what's saved only when something other than a test's "tested ✓" changed: a test
    // that passes while you type in another account doesn't throw your typing away.
    val connKey = remember(conn) { conn.copy(mail = conn.mail.map { it.copy(ok = false) }) }
    var boxes by remember(connKey) { mutableStateOf(conn.mail.ifEmpty { listOf(Mailbox()) }) }
    LaunchedEffect(conn) { boxes = boxes.map { b -> b.copy(ok = conn.mail.any { it.same(b) && it.ok }) } }
    var removing by remember { mutableStateOf<Int?>(null) }
    var nasUrl by remember(connKey) { mutableStateOf(conn.nasUrl) }
    var token by remember(connKey) { mutableStateOf(conn.nasToken) }
    // One field per calendar; at least one (empty) field.
    var ics by remember(connKey) { mutableStateOf(conn.icsLinks.ifEmpty { listOf("") }) }
    var dropped by remember(connKey) { mutableStateOf(0) }
    var ntfy by remember(connKey) { mutableStateOf(conn.ntfyUrl) }
    var ntfyToken by remember(connKey) { mutableStateOf(conn.ntfyToken) }
    var ntfyFull by remember(connKey) { mutableStateOf(conn.ntfyFull) }
    // An answer under Save/Test is about the fields as they were: it goes when one of them changes (not on coming back).
    val emailFields = listOf(boxes.map { it.copy(ok = false) }) // "tested ✓" coming in isn't an edit
    val nasFields = listOf(nasUrl, token, ics, ntfy, ntfyToken, ntfyFull)
    var seenEmail by remember(connKey) { mutableStateOf(emailFields) }
    var seenNas by remember(connKey) { mutableStateOf(nasFields) }
    if (emailFields != seenEmail) androidx.compose.runtime.SideEffect {
        (seenEmail.first() + boxes).forEach { av.clearTest("email:${it.user}") }
        seenEmail = emailFields; av.clearTest("email")
    }
    if (nasFields != seenNas) androidx.compose.runtime.SideEffect { seenNas = nasFields; av.clearTest("nas") }
    fun current() = Connectors(
        mail = boxes.map { b ->
            b.copy(host = b.host.filterNot { it.isWhitespace() }, user = b.user.trim(),
                port = b.port.takeIf { it in 1..65535 } ?: if (b.ssl) 993 else 143)
        }.filter { it.host.isNotBlank() || it.user.isNotBlank() || it.password.isNotBlank() },
        icsUrl = ics.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n"), nasUrl = nasUrl.trim(),
        nasToken = token.trim(), ntfyUrl = ntfy.trim(), ntfyToken = ntfyToken.trim(), ntfyFull = ntfyFull,
    )
    Text(
        "Choose how much to connect: nothing, the calendar, email, or both. Everything stays between your phone, your " +
            "Tiiny and (if you use it) your NAS.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    // As the parts of Test and Settings: a line between, no card around.
    androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 6.dp))
    Column(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // Each connector folds, with a line of where it stands; open at first only while it isn't set up.
            Fold("conn_calendar", "Calendar", if (calOk) "Allowed: the phone's calendars, read-only" else "Not allowed yet", open = !calOk) {
            Text(
                "Reads the calendars on this phone (Google, Exchange, … whatever is synced), read-only.",
                style = MaterialTheme.typography.bodySmall,
            )
            var revoking by remember { mutableStateOf(false) }
            var calRevoked by remember { mutableStateOf(false) }
            if (calOk && calRevoked) Text(
                "Revoked: Android takes the access back the next time the app is closed.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else if (calOk) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Allowed ✓", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.width(12.dp))
                TextButton(onClick = { revoking = true }) { BtnLabel("Revoke", symbol = "⊘") }
            }
            else OutlinedButton(onClick = { ask.launch(Manifest.permission.READ_CALENDAR) }) { Text("Allow calendar access") }
            // Android lets an app give a permission back only as it closes (13 on); before that, in the app's settings.
            // Nothing is closed by force: running work (a chat answer, a Create job, a test) isn't lost.
            if (revoking) androidx.compose.material3.AlertDialog(
                onDismissRequest = { revoking = false },
                title = { ClosableTitle({ revoking = false }) { Text("Revoke calendar access?") } },
                text = {
                    Text(
                        if (android.os.Build.VERSION.SDK_INT >= 33) "Automations then no longer see your calendar. Android takes the access back " +
                            "the next time Tiiny Remote is closed (swipe it away in the recent apps, or restart the phone)."
                        else "Android opens the app's settings: Permissions → Calendar → Don't allow.",
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        revoking = false
                        if (android.os.Build.VERSION.SDK_INT >= 33) {
                            ctx.revokeSelfPermissionOnKill(Manifest.permission.READ_CALENDAR)
                            ApiLog.add("Calendar: access revoked; Android takes it back when the app is next closed", "Automate", isProblem = false)
                            calRevoked = true
                        } else ctx.startActivity(
                            android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", ctx.packageName, null)),
                        )
                    }) { BtnLabel(if (android.os.Build.VERSION.SDK_INT >= 33) "Revoke" else "Open app settings", symbol = "⊘") }
                },
                dismissButton = { TextButton(onClick = { revoking = false }) { Text("Cancel") } },
            )
            }
        }
    }
    // As the parts of Test and Settings: a line between, no card around.
    androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 6.dp))
    Column(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Fold(
                "conn_email", "Email (IMAP, read-only)",
                if (conn.emailReady) conn.mailboxes.joinToString(" · ") { it.user } else "Not set up", open = !conn.emailReady,
            ) {
            Text(
                "Up to ${Mailbox.MAX} accounts, each with its server's IMAP address and, for most services, an app password (see " +
                    "Set up IMAP). Nothing is marked as read, moved or deleted.",
                style = MaterialTheme.typography.bodySmall,
            )
            boxes.forEachIndexed { i, b ->
                fun set(n: Mailbox) { boxes = boxes.toMutableList().also { it[i] = n } }
                // Tested and unchanged: one line with its address, folded; a new or changed one stays open.
                Fold(
                    if (b.ok) "conn_mail_ok_${b.user}" else "conn_mail_$i",
                    b.user.ifBlank { "New email account" },
                    when {
                        b.ok -> "${b.host} · tested ✓"
                        b.ready -> "${b.host.ifBlank { "?" }} · not tested yet"
                        else -> "Not filled in yet"
                    },
                    open = !b.ok, openNow = !b.ok && b.host.isBlank() && b.user.isBlank(),
                    modifier = Modifier.padding(start = 8.dp),
                ) {
                    Column(Modifier.padding(start = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(b.host, { set(b.copy(host = it)) }, label = { Text("IMAP server, e.g. imap.gmail.com") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                if (b.port == 0) "" else b.port.toString(),
                                { set(b.copy(port = it.filter(Char::isDigit).take(5).toIntOrNull() ?: 0)) },
                                label = { Text("Port") }, singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.width(110.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                            Switch(checked = b.ssl, onCheckedChange = { set(b.copy(ssl = it, port = if (it) 993 else 143, pin = if (it) false else b.pin)) })
                            Spacer(Modifier.width(6.dp))
                            Text(if (b.ssl) "SSL/TLS" else "STARTTLS", style = MaterialTheme.typography.bodySmall)
                        }
                        // Proton's Bridge (or another server with its own certificate): STARTTLS with the certificate pinned.
                        if (!b.ssl) Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(checked = b.pin, onCheckedChange = { set(b.copy(pin = it)) })
                            Spacer(Modifier.width(6.dp))
                            Text("Own certificate (Proton Bridge): pinned the first time", style = MaterialTheme.typography.bodySmall)
                        }
                        var forgetMail by remember { mutableStateOf(false) }
                        if (b.pin) TextButton(onClick = { forgetMail = true }) { BtnLabel("Forget certificate", symbol = "🔐") }
                        if (forgetMail) androidx.compose.material3.AlertDialog(
                            onDismissRequest = { forgetMail = false },
                            title = { ClosableTitle({ forgetMail = false }) { Text("Forget the Bridge's certificate?") } },
                            text = { Text("Only if you set the Bridge up again (its certificate is new then). The next Test trusts the certificate it meets, so do it at home on your own Wi-Fi.") },
                            confirmButton = { TextButton(onClick = { forgetMail = false; NasAgent.forgetMailPin(b); set(b.copy(ok = false, pinReset = b.pinReset + 1)) }) { Text("Forget") } },
                            dismissButton = { TextButton(onClick = { forgetMail = false }) { Text("Cancel") } },
                        )
                        OutlinedTextField(b.user, { set(b.copy(user = it)) }, label = { Text("User (your email address)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        SecretField(b.password, { set(b.copy(password = it)) }, if (b.pin) "Bridge password (from info)" else "App password")
                        if (boxes.size > 1 || b.ready) TextButton(onClick = { removing = i }) { BtnLabel("Remove this account", symbol = "✕") }
                    }
                }
            }
            removing?.let { i ->
                val b = boxes.getOrNull(i)
                if (b == null) removing = null
                else ConfirmDelete(
                    "Remove ${b.user.ifBlank { "this account" }}?",
                    "Its address and password are deleted from this phone${if (conn.nasReady) " and the NAS agent" else ""}. " +
                        "Automations stop reading its mail. To use it again, enter it anew.",
                    deleteText = "Remove",
                    onDelete = {
                        removing = null
                        boxes = boxes.filterIndexed { j, _ -> j != i }.ifEmpty { listOf(Mailbox()) }
                        av.saveConnectors(current(), "email")
                    },
                    onCancel = { removing = null },
                )
            }
            var imapGuide by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                    TextButton(onClick = { av.saveConnectors(current(), "email") }) { BtnLabel("Save", symbol = "✓") }
                    TextButton(onClick = { av.saveConnectors(current()); av.testEmail(current()) }, enabled = boxes.any { it.ready } && testing.none { it.startsWith("email") }) {
                        BtnLabel("Test", symbol = "🔌")
                    }
                    // Another account, while there's room and the last one has something in it.
                    if (boxes.size < Mailbox.MAX) TextButton(
                        onClick = { boxes = boxes + Mailbox() },
                        enabled = boxes.last().let { it.host.isNotBlank() || it.user.isNotBlank() },
                    ) { BtnLabel("New", symbol = "＋") }
                }
            }
            // Proton Mail through Proton's Bridge on the NAS: a guide, and the account filled in for it.
            var protonGuide by remember { mutableStateOf(false) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { imapGuide = true }) { BtnLabel("Set up IMAP", symbol = "📜") }
                TextButton(onClick = { protonGuide = true }) { BtnLabel("Set up Proton", symbol = "📜") }
                val nasHost = conn.nasUrl.substringAfter("://").substringBefore('/').substringBefore(':')
                if (nasHost.isNotBlank() && boxes.size <= Mailbox.MAX && boxes.none { it.pin }) TextButton(onClick = {
                    val p = Mailbox(host = nasHost, port = 1143, ssl = false, pin = true)
                    boxes = boxes.let { l -> if (l.last().host.isBlank() && l.last().user.isBlank()) l.dropLast(1) + p else if (l.size < Mailbox.MAX) l + p else l }
                }) { BtnLabel("Add Proton (Bridge on the NAS)", symbol = "＋") }
            }
            if (protonGuide) TerminalGuide(
                "Set up Proton (Bridge on the NAS)", PROTON_STEPS,
                "Proton Mail can't be read over IMAP directly: its Bridge decrypts it and offers IMAP. Run on your NAS, it serves only " +
                    "your home network; the app and the agent pin its certificate, read only, and never send the password unencrypted.",
            ) { protonGuide = false }
            TestAnswer("email", testing, tests, openLogs)
            // Each account's test answer, named by its address.
            current().mailboxes.forEach { b ->
                val key = "email:${b.user}"
                if (key in testing || tests[key] != null) {
                    Text(b.user, style = MaterialTheme.typography.labelMedium)
                    TestAnswer(key, testing, tests, openLogs)
                }
            }
            if (imapGuide) TerminalGuide(
                "Set up IMAP (email)", IMAP_STEPS,
                "The app only reads: nothing is marked as read, moved or deleted. Passwords stay encrypted on this phone and go only to " +
                    "your mail server (and to your NAS agent, if you use one).",
            ) { imapGuide = false }
            }
        }
    }
    // As the parts of Test and Settings: a line between, no card around.
    androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 6.dp))
    Column(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Fold(
                "conn_nas", "NAS agent (optional, runs 24/7)",
                if (!conn.nasReady) "Not set up" else listOfNotNull(
                    conn.nasUrl, conn.icsLinks.size.takeIf { it > 0 }?.let { "$it calendar link${if (it != 1) "s" else ""}" },
                    "ntfy push".takeIf { conn.ntfyUrl.isNotBlank() },
                ).joinToString(" · "),
                open = !conn.nasReady,
            ) {
            Text(
                "A small service in Docker on your NAS runs automations marked \"on the NAS\" even when your phone is off. " +
                    "Set it up from nas-agent/ in the Tiiny Remote repository on GitHub, then enter its address and token here. " +
                    "The app sends it the NAS automations, the Tiiny's address and key, and the email details.",
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedTextField(nasUrl, { nasUrl = it }, label = { Text("Address, e.g. http://192.168.3.10:8765") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            SecretField(token, { token = it.trim() }, "Token (AGENT_TOKEN on the NAS)")
            if (token.any { it.code !in 0x21..0x7e }) Text(
                NasAgent.TOKEN_WHY, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "The NAS can't read this phone's calendar: give it your calendars' private iCal links instead (optional, one per " +
                    "calendar, up to 10).",
                style = MaterialTheme.typography.bodySmall,
            )
            ics.forEachIndexed { i, link ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SecretField(
                        link,
                        { v ->
                            // Several links pasted at once (one per line) become several fields.
                            val parts = v.split('\n', '\r', ' ').filter { it.isNotBlank() }
                            if (parts.size > 1) {
                                val all = ics.take(i) + parts + ics.drop(i + 1)
                                dropped = (all.size - 10).coerceAtLeast(0)
                                ics = all.take(10)
                            } else ics = ics.toMutableList().also { it[i] = v.trim() }
                        },
                        if (ics.size > 1) "Private iCal (.ics) link ${i + 1}" else "Private iCal (.ics) link",
                        Modifier.weight(1f),
                    )
                    // ✕ removes a field; on the last one left it empties it.
                    if (ics.size > 1 || link.isNotBlank()) TextButton(onClick = {
                        ics = if (ics.size > 1) ics.filterIndexed { j, _ -> j != i } else listOf("")
                        dropped = 0
                    }) { Text("✕") }
                }
            }
            if (ics.size < 10 && ics.last().isNotBlank()) TextButton(onClick = { ics = ics + "" }) { BtnLabel("Another calendar", symbol = "＋") }
            if (dropped > 0) Text(
                "Up to 10 calendars: the last $dropped pasted link${if (dropped == 1) " was" else "s were"} left out.",
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
            )
            val icsBad = ics.any { it.isNotBlank() && !Regex("^(https?|webcals?)://", RegexOption.IGNORE_CASE).containsMatchIn(it.trim()) }
            if (icsBad) Text(
                "A calendar link starts with https:// (or webcal://).", color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
            // ntfy needs the whole address and a topic at its end (http://192.168.3.10:8090/tiiny).
            val nt = ntfy.trim()
            val ntfyWhy = when {
                nt.isBlank() -> null
                !nt.startsWith("https://") && !nt.startsWith("http://") -> "The whole address, starting with https:// or http://"
                Regex("^https?://[^/]+/?$").matches(nt) -> "Add the topic at the end, e.g. ${nt.trimEnd('/')}/tiiny"
                else -> null
            }
            OutlinedTextField(
                ntfy, { ntfy = it }, label = { Text("Push via ntfy (optional), e.g. https://ntfy.sh/your-topic") }, singleLine = true,
                isError = ntfyWhy != null, modifier = Modifier.fillMaxWidth(),
                supportingText = ntfyWhy?.let { w -> { Text(w) } },
            )
            if (nt.isNotBlank()) {
                OutlinedTextField(
                    ntfyToken, { ntfyToken = it }, label = { Text("ntfy access token (only for a topic with a login)") }, singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("The whole result in the push", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Off: only its name. On ntfy.sh anyone who guesses the topic can read a push, so runs that read your email or calendar push only their name either way.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = ntfyFull, onCheckedChange = { ntfyFull = it })
                }
            }
            Row {
                TextButton(onClick = { av.saveConnectors(current(), "nas") }) { BtnLabel("Save", symbol = "✓") }
                TextButton(onClick = { av.saveConnectors(current()); av.testNas(current()) }, enabled = nasUrl.isNotBlank() && token.isNotBlank() && "nas" !in testing) {
                    BtnLabel("Test", symbol = "🔌")
                }
                // The pinned certificate of the encrypted link (agent 1.7+): only needed after setting the agent up anew.
                var forget by remember { mutableStateOf(false) }
                if (NasAgent.pinOf(current()) != null) TextButton(onClick = { forget = true }) { BtnLabel("Forget certificate", symbol = "🔐") }
                if (forget) androidx.compose.material3.AlertDialog(
                    onDismissRequest = { forget = false },
                    title = { Text("Forget the agent's certificate?") },
                    text = {
                        Text(
                            "Only if you set the NAS agent up again (its certificate is new then). The next Test trusts the " +
                                "certificate it meets, so do it at home on your own Wi-Fi.",
                        )
                    },
                    confirmButton = { TextButton(onClick = { forget = false; NasAgent.forgetPin(current()) }) { Text("Forget") } },
                    dismissButton = { TextButton(onClick = { forget = false }) { Text("Cancel") } },
                )
            }
            TestAnswer("nas", testing, tests, openLogs)
            var guide by remember { mutableStateOf<String?>(null) }
            // The three set-up guides, side by side (scrolling sideways when the screen is narrow).
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                TextButton(onClick = { guide = "ical" }) { BtnLabel("Set up iCal", symbol = "📜") }
                TextButton(onClick = { guide = "nas" }) { BtnLabel("Set up NAS", symbol = "📜") }
                TextButton(onClick = { guide = "ntfy" }) { BtnLabel("Set up ntfy", symbol = "📜") }
                TextButton(onClick = { guide = "temps" }) { BtnLabel("Set up temperatures", symbol = "📜") }
            }
            when (guide) {
                "nas" -> TerminalGuide(
                    "Set up the NAS agent", NAS_STEPS,
                    "Keep port 8765 on your home network (don't forward it on the router); away from home you reach it through WireGuard.",
                    link = "The same guide on GitHub →" to "https://github.com/JacopoSmo/tiiny-remote/tree/main/nas-agent",
                ) { guide = null }
                "ical" -> TerminalGuide(
                    "Set up iCal (your calendar for the NAS)", ICAL_STEPS,
                    "The link is as good as a password: anyone with it can read your calendar. The app keeps it encrypted and sends " +
                        "it only to your NAS. Automations on the phone don't need it: they read the phone's calendar directly.",
                ) { guide = null }
                "temps" -> TempsGuide(current()) { guide = null }
                "ntfy" -> TerminalGuide(
                    "Set up ntfy (results as push messages)", NTFY_STEPS,
                    "Without ntfy, NAS results are under Automate → Results; with it, they also come to your phone as a notification, " +
                        "failures too.",
                    link = "ntfy's own documentation →" to "https://docs.ntfy.sh/",
                ) { guide = null }
            }
            }
        }
    }
}

/**
 * The Tiiny's temperatures through the NAS agent (2.1+). The steps show at once, also offline: the agent's key line from
 * its last answer is kept on the phone (a public key, nothing secret). Meanwhile the agent is asked how far it is: what
 * it reads, or what's wrong, shows on top when it answers.
 */
@Composable
private fun TempsGuide(c: Connectors, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("connectors", android.content.Context.MODE_PRIVATE) }
    var answer by remember { mutableStateOf<Result<NasTemps?>?>(null) }
    LaunchedEffect(Unit) {
        if (!c.nasReady) return@LaunchedEffect
        answer = withContext(Dispatchers.IO) { runCatching { NasAgent.temps(c, log = true) } }
        answer?.getOrNull()?.takeIf { it.line.isNotBlank() }?.let {
            prefs.edit().putString("temps_line", it.line).putString("temps_host", it.host).putInt("temps_port", it.port).apply()
        }
        if (answer?.isSuccess == true) NasTempsCache.forget() // the status panel asks afresh (not while the agent is away)
    }
    val a = answer
    val t = a?.getOrNull()
    val line = t?.line?.takeIf { it.isNotBlank() } ?: prefs.getString("temps_line", "") ?: ""
    val host = t?.host?.takeIf { it.isNotBlank() } ?: prefs.getString("temps_host", null)?.takeIf { it.isNotBlank() }
        ?: Store(ctx).load().tiinyUrl.substringAfter("://").substringBefore('/').substringBefore(':').ifBlank { "<Tiiny address>" }
    val port = t?.port ?: prefs.getInt("temps_port", 3588)
    val now: String = when {
        !c.nasReady -> "This needs the NAS agent: set it up first (Set up NAS), then the steps below."
        a == null -> "Asking the NAS agent… (the steps below work meanwhile)"
        a.isFailure -> "The NAS agent didn't answer right now (${a.exceptionOrNull()?.message ?: "no reason given"}). The steps " +
            "below still work; the NAS starts reading once it's back."
        t == null -> "This needs NAS agent 2.1 or newer: update it first (Set up NAS, step 5), then open this again."
        t.state == "ready" && t.temps.isNotEmpty() ->
            "✓ Set up: the NAS reads ${t.temps.size} sensors on the Tiiny every minute. Hottest now: " +
                "${t.temps.first().first.replace('_', ' ')}, ${Math.round(t.temps.first().second)} °C. They show in the status panel " +
                "(tap the status bar at the top)."
        t.state == "error" && t.why.isNotBlank() -> "Not set up yet. Right now: ${t.why}"
        else -> "Not set up yet."
    }
    val key = { win: Boolean -> if (line.isBlank()) "" else NasTemps.addCommand(line, host, port, windows = win) }
    val steps = listOf(
        now to "",
        "## What this does" to "",
        "The Tiiny doesn't hand out its temperatures over the network, but anyone logged in to it can read them. The NAS " +
            "agent has made its own key for this; you add it to the Tiiny once. There, the key may only print the " +
            "temperatures: no shell, nothing else. The AI module's own sensor isn't read (that could upset a stuck NPU)." to "",
        "## Once, on your computer" to "",
        "1. Connect the computer and the Tiiny (same Wi-Fi, or the USB cable). You need Tiiny support's log kit: it works " +
            "until the date in its folder name." to "",
    ) + (if (line.isBlank()) listOf(
        "2. The command holds the NAS agent's own key, which the app gets from the agent once: open this guide again when the " +
            "agent answers (at home, or with WireGuard on)." to "",
    ) else listOf(
        "2. Windows: open the kit's folder, hold Shift, right-click in it → \"Open PowerShell window here\", paste this, Enter:" to key(true),
        "   Mac: in Terminal, go into the kit's folder (cd, then drag the folder in), paste this, Enter:" to key(false),
    )) + listOf(
        "3. Asked \"Are you sure you want to continue connecting\"? Type yes. It ends with: Added." to "",
        "4. Within a minute the NAS reads the temperatures. Running it twice adds the key only once." to "",
    )
    TerminalGuide(
        "Set up temperatures", steps,
        "Close and open this guide again to check. To stop it later: on the Tiiny, delete the line ending in " +
            "tiiny-remote-nas-temperatures from ~/.ssh/authorized_keys.",
        onClose = onClose,
    )
}

/** IMAP for laymen: what it is, where the app password comes from, and each big service's settings. */
private val IMAP_STEPS = listOf(
    "IMAP is the standard way for an app to read a mailbox. The app needs three things per account: the server's address, " +
        "your email address, and a password. Most services don't accept your normal password here but an \"app password\": a " +
        "second password made only for this app, which you can delete at any time without changing your real one." to "",
    "## Gmail" to "",
    "1. 2-Step Verification must be on: myaccount.google.com → Security." to "",
    "2. Open myaccount.google.com/apppasswords, type a name (e.g. Tiiny Remote) → Create. Copy the 16 letters (spaces don't matter)." to "",
    "3. Here: server imap.gmail.com, port 993, SSL/TLS on, user your Gmail address, the app password." to "",
    "## GMX (gmx.ch, gmx.net…)" to "",
    "1. In GMX's webmail: Settings (⚙) → POP3 & IMAP → allow access via POP3 and IMAP → Save." to "",
    "2. Server imap.gmx.net, port 993, SSL/TLS on, user your GMX address, your GMX password (or an app password if you use two-factor sign-in)." to "",
    "## Bluewin (Swisscom)" to "",
    "Server imaps.bluewin.ch, port 993, SSL/TLS on, user your full bluewin address, your email password." to "",
    "## iCloud" to "",
    "1. account.apple.com → Sign-In and Security → App-Specific Passwords → ＋, a name → Create, copy it." to "",
    "2. Server imap.mail.me.com, port 993, SSL/TLS on, user your iCloud address, the app-specific password." to "",
    "## Yahoo" to "",
    "Account security → Generate app password. Server imap.mail.yahoo.com, port 993, SSL/TLS on." to "",
    "## Outlook.com, Hotmail, Microsoft 365" to "",
    "Microsoft no longer lets apps sign in with a password over IMAP, app passwords included. Way round: in Outlook's settings, " +
        "forward your mail to an account that works here (e.g. Gmail or GMX) and add that one. Proton Mail: through Proton's " +
        "Bridge on your NAS, see Set up Proton." to "",
    "## Then" to "",
    "Save, then Test. Once the test works, the account folds to one line with its address. ＋ New adds another, up to ${Mailbox.MAX}. " +
        "Automations that read email read all accounts and say which one each email came to." to "",
    "## If Test fails" to "",
    "\"Refused the user or password\": usually the normal password instead of an app password, or IMAP isn't allowed in the " +
        "service's settings. \"No answer\": check the server's address and port (993 with SSL/TLS, 143 with STARTTLS)." to "",
)

/** Proton Mail through Proton's Bridge in Docker on the NAS (dancwilliams/protonmail-bridge, a maintained fork of shenxn's), beside the agent. */
private val PROTON_STEPS = listOf(
    "Proton's Bridge needs a paid Proton plan. It runs in Docker on your NAS, logs in to Proton once, and then offers your " +
        "mailbox over IMAP on your home network, decrypted on the NAS. The app and the NAS agent read it like any other account. " +
        "Open a terminal on the NAS (Ugreen: Control Panel → Terminal → SSH on, then ssh from your computer)." to "",
    "## On the NAS" to "",
    "1. A clean start: remove an old Bridge container and its data (\"No such container/volume\" is fine)." to
        "sudo docker rm -f protonmail-bridge; sudo docker volume rm protonmail",
    "2. Get the Bridge (a maintained image; the older shenxn one breaks once the Bridge updates itself)." to
        "sudo docker pull dancwilliams/protonmail-bridge",
    "3. Start the one-time set-up and wait for the Bridge's >>> prompt (the first start prints some gpg lines and warnings: normal)." to
        "sudo docker run --rm -it -v protonmail:/root dancwilliams/protonmail-bridge init",
    "4. At the >>> prompt: log in with your Proton address, password and two-factor code; wait until the account is added." to "login",
    "5. Still at >>>: info shows the IMAP settings with the Bridge's own username and password (not your Proton password). Note both." to "info",
    "6. Leave the set-up (Ctrl+C if it hangs); you're back at the NAS's own prompt." to "exit",
    "7. Start the Bridge for good, with IMAP on the NAS's port 1143 (home network only: don't forward this port on the router)." to
        "sudo docker run -d --name=protonmail-bridge -v protonmail:/root -p 1143:143/tcp --restart=unless-stopped dancwilliams/protonmail-bridge",
    "8. After about 30 seconds: it should say Up, and its log shouldn't show FATA or \"Failed to launch\"." to
        "sudo docker ps --filter name=protonmail-bridge; sudo docker logs --tail 15 protonmail-bridge",
    "## Here" to "",
    "9. Tap ＋ Add Proton (Bridge on the NAS) (or edit your Proton account): server = your NAS's address, port 1143, SSL/TLS off, " +
        "\"Own certificate\" on; user and Bridge password from info." to "",
    "10. Save, then Test: the first test pins the Bridge's certificate. Tested before with another Bridge? Tap Forget certificate first." to "",
    "## If Test fails" to "",
    "\"Connection dropped\" or \"No answer\": the Bridge isn't running: step 8 shows why. \"Certificate differs\": the Bridge " +
        "was set up anew: Forget certificate, then Test. \"Refused the user or password\": use the password from info. " +
        "\"libfido2.so.1\" or \"another instance is running\" in its log: start again at step 1." to "",
    "## Updating" to "",
    "Now and then, for Proton's latest Bridge (your login stays in the protonmail volume):" to
        "sudo docker pull dancwilliams/protonmail-bridge && sudo docker rm -f protonmail-bridge && sudo docker run -d --name=protonmail-bridge -v protonmail:/root -p 1143:143/tcp --restart=unless-stopped dancwilliams/protonmail-bridge",
)

/** Where to find a calendar's private iCal link: it comes from the service the calendar syncs with, not from Android. */
private val ICAL_STEPS = listOf(
    "## Google Calendar" to "",
    "1. On the phone, open calendar.google.com in Chrome, and in Chrome's ⋮ menu tick \"Desktop site\" (the mobile view hides the settings)." to "",
    "2. ⚙ Settings → on the left, under \"Settings for my calendars\", your calendar → \"Integrate calendar\"." to "",
    "3. Copy \"Secret address in iCal format\" (it ends in /basic.ics). Each calendar has its own; the same page can reset it." to "",
    "## Outlook.com / Microsoft 365" to "",
    "outlook.live.com (or outlook.office.com) in the browser → ⚙ Settings → Calendar → Shared calendars → Publish a calendar → your " +
        "calendar, \"Can view all details\" → Publish → copy the ICS link. Work accounts sometimes have publishing switched off." to "",
    "## iCloud" to "",
    "Only from an iPhone, iPad or Mac: Calendar → the calendar's ⓘ → Public Calendar on → share the link. This link is public, not secret." to "",
    "## Then here" to "",
    "Paste the link into \"Private iCal (.ics) link\" above, then Save. For more calendars, tap \"＋ Another calendar\" and paste " +
        "the next link (up to 10). The NAS reads them whenever an automation needs your calendar, merges them by time and marks " +
        "each event with its calendar's name." to "",
)

/** ntfy: push messages for NAS results, from the public ntfy.sh or from ntfy on the NAS itself. */
private val NTFY_STEPS = listOf(
    "ntfy (\"notify\") is a free, open-source service for push messages: the NAS agent posts each result to your topic, and the " +
        "ntfy app on the phone shows it as a notification, also when Tiiny Remote isn't running." to "",
    "## Quick: the public server ntfy.sh" to "",
    "1. Install the ntfy app (Play Store or F-Droid), tap ＋ and subscribe to a topic with a long, random name, e.g. tiiny-7f3k9q2x-results " +
        "(anyone who knows the name can read it, so treat it like a password). Or make a name in the terminal:" to "echo tiiny-$(openssl rand -hex 6)",
    "2. Here, in \"Push via ntfy\" above: https://ntfy.sh/<your topic>, then Save. Results pass through ntfy.sh's server." to "",
    "## Private: ntfy on your NAS" to "",
    "1. Connect to the NAS with your SSH app, make a folder and the setup file (paste the whole block; it puts the NAS's address in):" to
        "mkdir -p ~/ntfy && cd ~/ntfy\nIP=$(hostname -I | awk '{print $1}'); echo \$IP\ncat > docker-compose.yml <<EOF\nservices:\n" +
        "  ntfy:\n    image: binwiederhier/ntfy:latest\n    container_name: ntfy\n    command: serve\n    restart: unless-stopped\n" +
        "    ports:\n      - \"8090:80\"\n    environment:\n      NTFY_BASE_URL: \"http://\$IP:8090\"\n" +
        "      NTFY_CACHE_FILE: \"/var/cache/ntfy/cache.db\"\n    volumes:\n      - ntfy-cache:/var/cache/ntfy\nvolumes:\n  ntfy-cache:\nEOF\ncat docker-compose.yml",
    "2. Start it (if \"compose\" isn't known: sudo docker-compose up -d):" to "sudo docker compose up -d",
    "3. In the ntfy app: ＋ → topic \"tiiny\" → \"Use another server\" → http://<NAS address>:8090 → Subscribe. In the subscription's " +
        "settings, turn on instant delivery (your own server has no Google push). Then send a test from the NAS terminal (the SSH app, as in step 1); it should pop up on the phone:" to
        "curl -d \"Hello from the NAS\" http://localhost:8090/tiiny",
    "4. Here, in \"Push via ntfy\" above: http://<NAS address>:8090/tiiny, then Save. Nothing leaves your home network; away from home " +
        "the phone gets the messages once WireGuard is on." to "",
    "5. Later, to update ntfy (and optionally delete the old image afterwards):" to
        "cd ~/ntfy && sudo docker compose pull && sudo docker compose up -d\nsudo docker image prune -f",
)

/** The commands to set up the NAS agent over SSH (Termius, Termux…), step by step, each with Copy. */
private val NAS_STEPS = listOf(
    "1. Connect to the NAS with your SSH app (on Ugreen: Control Panel → Terminal → SSH on). Then make a folder and a secret token, and copy the long token it prints:" to
        "mkdir -p ~/tiiny-agent && cd ~/tiiny-agent\nTOKEN=$(openssl rand -hex 24); echo \$TOKEN",
    "2. Write the setup file (paste the whole block; it puts the token in). The last line shows it: AGENT_TOKEN must not be empty." to
        "cat > docker-compose.yml <<EOF\nservices:\n  tiiny-agent:\n    image: ghcr.io/jacoposmo/tiiny-remote-agent:latest\n" +
        "    container_name: tiiny-agent\n    restart: unless-stopped\n    ports:\n      - \"8765:8765\"\n    environment:\n" +
        "      AGENT_TOKEN: \"\$TOKEN\"\n    volumes:\n      - tiiny-agent-data:/data\nvolumes:\n" +
        "  tiiny-agent-data:\nEOF\ncat docker-compose.yml",
    "3. Start it (if \"compose\" isn't known: sudo docker-compose up -d):" to "sudo docker compose up -d",
    "If it says denied or unauthorized while pulling the image, let the NAS build it itself instead:" to
        "sed -i 's#image: ghcr.io/jacoposmo/tiiny-remote-agent:latest#build: https://github.com/JacopoSmo/tiiny-remote.git\\#main:nas-agent#' docker-compose.yml\nsudo docker compose up -d --build",
    "4. Check it: the log says \"Tiiny Remote NAS agent … on port 8765\", the status comes back in {…}. The last line shows the NAS's address (192.168.…):" to
        "sudo docker logs tiiny-agent\ncurl -s -H \"Authorization: Bearer \$TOKEN\" http://localhost:8765/status\nhostname -I",
    "5. Here in the app: address http://<NAS address>:8765 and the token, Save, Test. Later, to update the agent:" to
        "cd ~/tiiny-agent && sudo docker compose pull && sudo docker compose up -d",
    "6. Optional, after an update: delete the old images nothing uses any more, to free space on the NAS (images of " +
        "running containers stay):" to "sudo docker image prune -f",
    "Lost the token? The NAS still has it: the first line shows it from the setup file, the second from the running agent " +
        "(they should be the same):" to
        "grep AGENT_TOKEN ~/tiiny-agent/docker-compose.yml\nsudo docker exec tiiny-agent printenv AGENT_TOKEN",
)


@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AutomationEditor(
    start: Automation, models: List<ModelInfo>, conn: Connectors,
    onSave: (Automation) -> Unit, onDelete: (Automation) -> Unit, onClose: () -> Unit,
) {
    var a by remember(start) { mutableStateOf(start) }
    // Its own switch: emptying the time field to retype it doesn't turn "At a set time" off.
    var timed by remember(start) { mutableStateOf(start.time.isNotBlank()) }
    var confirmDelete by remember(start) { mutableStateOf(false) }
    if (confirmDelete) ConfirmDelete(
        "Delete \"${start.name}\"?",
        "The automation is removed${if (start.where == "nas") " from this app and the NAS" else ""}. This can't be undone; its results stay under Results.",
        onDelete = { confirmDelete = false; onDelete(start) }, onCancel = { confirmDelete = false },
    )
    // Recommended (👍) first, then alphabetically, as in the other model menus.
    val recIds = Recs.forTasks(Recs.tasksFor("chat")).map { it.id }.distinct()
    val chatModels = models.filter { it.isChat }
        .sortedWith(compareBy({ recIds.indexOf(it.id).let { i -> if (i < 0) Int.MAX_VALUE else i } }, { it.name.lowercase() }))
    val dayNames = listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su")
    ScaledAlertDialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.94f).widthIn(max = 640.dp),
        title = { ClosableTitle(onClose) { SignText(if (a.kind == "agent") "$SIGN_AGENT Agent" else "$SIGN_PROCESS Process") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(a.name, { a = a.copy(name = it.take(60)) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                // 1. When
                Text("When", style = MaterialTheme.typography.titleMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = timed, onCheckedChange = { timed = it; a = a.copy(time = if (it) a.time.ifBlank { "07:00" } else "") })
                    Spacer(Modifier.width(8.dp))
                    Text(if (timed) "At a set time" else "Only when I tap Run", style = MaterialTheme.typography.bodyMedium)
                }
                if (timed) {
                    OutlinedTextField(
                        a.time, { t -> a = a.copy(time = t.filter { it.isDigit() || it == ':' }.take(5)) },
                        label = { Text("Time (HH:MM)") }, singleLine = true, isError = normTime(a.time) == null,
                        modifier = Modifier.width(160.dp),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (d in 1..7) FilterChip(
                            selected = d in a.days,
                            onClick = { a = a.copy(days = if (d in a.days) a.days - d else a.days + d) },
                            label = { Text(dayNames[d - 1]) },
                        )
                    }
                }
                SettingDropdown("Runs on", listOf("phone" to "This phone", "nas" to "The NAS agent (24/7)" + if (conn.nasReady) "" else ": not set up"), a.where) {
                    // Not set up: it can't be chosen (the line says so and where to set it up).
                    if (it != "nas" || conn.nasReady) a = a.copy(where = it)
                }
                if (!conn.nasReady && a.where != "nas") Text("The NAS agent runs it with the phone off: set it up under Connectors.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (a.where == "nas" && !conn.nasReady) Text("Set up the NAS agent under Connectors first.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                // 2. Input or tools
                if (a.kind == "process") {
                    Text("Input", style = MaterialTheme.typography.titleMedium)
                    SettingDropdown(
                        "Get",
                        listOf("none" to "Nothing", "news" to "News", "web" to "Web search", "calendar" to "Calendar", "email" to "Email" + if (conn.emailReady) "" else ": not set up"),
                        a.source,
                    ) { if (it != "email" || conn.emailReady) a = a.copy(source = it, sourceArg = if (it == "calendar") "today" else if (it == "email") "24" else "") }
                    when (a.source) {
                        "news", "web" -> OutlinedTextField(a.sourceArg, { a = a.copy(sourceArg = it.take(200)) },
                            label = { Text(if (a.source == "news") "Topic (blank: top stories)" else "Search for") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        "calendar" -> SettingDropdown("Range", listOf("today" to "Today", "tomorrow" to "Tomorrow", "week" to "Next 7 days"), a.sourceArg) { a = a.copy(sourceArg = it) }
                        "email" -> {
                            SettingDropdown("From the last", listOf("12" to "12 hours", "24" to "24 hours", "72" to "3 days", "168" to "7 days"), a.sourceArg) { a = a.copy(sourceArg = it) }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(checked = a.unreadOnly, onCheckedChange = { a = a.copy(unreadOnly = it) })
                                Spacer(Modifier.width(8.dp))
                                Text("Only unread", style = MaterialTheme.typography.bodyMedium)
                            }
                            if (!conn.emailReady) Text("Set up email under Connectors first.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else {
                    Text("Tools the agent may use", style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for ((k, label) in AGENT_TOOLS.map { (k, sign, name) -> k to "$sign $name" }) {
                            // Email needs its connector: greyed until it's set up (one chosen before can still be taken off).
                            val can = k != "email" || conn.emailReady || k in a.tools
                            FilterChip(selected = k in a.tools, enabled = can, onClick = { a = a.copy(tools = if (k in a.tools) a.tools - k else a.tools + k) }, label = { SignText(label) })
                        }
                    }
                    if (!conn.emailReady) Text("✉️ Email needs email set up under Connectors.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (a.tools.any { it in setOf("calendar", "email") } && a.tools.any { it in setOf("web", "news", "pages") }) {
                        Text(
                            "Safety: once the agent has read your calendar or email in a run, it can't search or open pages for the " +
                                "rest of that run, so nothing private can leak out in a search.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    SettingDropdown("Most steps", listOf("3", "6", "9", "12").map { it to it }, a.maxSteps.toString()) { a = a.copy(maxSteps = it.toInt()) }
                }
                // 3. Model
                Text("Model", style = MaterialTheme.typography.titleMedium)
                SettingDropdown(
                    "Use",
                    listOf("" to "Whichever chat model is loaded") + chatModels.map { it.id to ((if (it.running) "● " else "") + (if (it.id in recIds) "👍 " else "") + it.name) },
                    a.model,
                ) { a = a.copy(model = it) }
                if (a.model.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = a.loadModel, onCheckedChange = { a = a.copy(loadModel = it) })
                    Spacer(Modifier.width(8.dp))
                    Text("Load it if needed (never unloads another model)", style = MaterialTheme.typography.bodyMedium)
                }
                // 4. Task
                Text(if (a.kind == "agent") "Goal" else "What to do with it", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(a.instruction, { a = a.copy(instruction = it.take(2000)) }, minLines = 3, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(if (a.kind == "agent") "e.g. Find this week's best offers for a wing foil board under 900 CHF" else "e.g. Summarise in 5 bullet points") })
                // 5. Result
                // Android 13 on: notices need the permission, asked here (without it, no result and no failure showed).
                val notifyCtx = LocalContext.current
                val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = a.notify, onCheckedChange = {
                        a = a.copy(notify = it)
                        if (it && android.os.Build.VERSION.SDK_INT >= 33 &&
                            androidx.core.content.ContextCompat.checkSelfPermission(notifyCtx, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                        ) askNotify.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    })
                    Spacer(Modifier.width(8.dp))
                    Text("Notify me with the result (failures always notify)", style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            val valid = a.name.isNotBlank() && a.instruction.isNotBlank() &&
                (!timed || normTime(a.time) != null && a.days.isNotEmpty()) &&
                (a.kind != "agent" || a.tools.isNotEmpty()) && (a.where != "nas" || conn.nasReady)
            TextButton(onClick = { onSave(a.copy(time = if (timed) normTime(a.time) ?: "" else "")) }, enabled = valid) { BtnLabel("Save", symbol = "✓") }
        },
        dismissButton = if (start.id.isNotBlank()) ({ TextButton(onClick = { confirmDelete = true }) { Text("Delete", color = MaterialTheme.colorScheme.error) } }) else null,
    )
}

@Composable
private fun AgentInfo(onClose: () -> Unit) {
    ScaledAlertDialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.92f).widthIn(max = 640.dp),
        title = { ClosableTitle(onClose) { Text("Agents and processes") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SignText("$SIGN_AGENT Agent: a goal and tools", fontWeight = FontWeight.Bold)
                Text("You give a goal; the model decides itself what to search, which pages to read, what to look up, step by step, until it has an answer (or reaches the step limit). Good for research. Slower, and a smaller model can lose its way: a chat model of 20B or more works best.")
                SignText("$SIGN_PROCESS Process: fixed steps", fontWeight = FontWeight.Bold)
                Text("Always the same: get something (news, calendar, email), the model works on it, you get the result. Predictable and quick: the right choice for daily summaries.")
                Text("Where it runs", fontWeight = FontWeight.Bold)
                Text("• On the phone: nothing to set up. It runs when the phone is on and can reach the Tiiny (home or VPN).\n• On the NAS: a small Docker service runs it around the clock, even with the phone off. A bit of setup once (nas-agent/ on GitHub).")
                Text("Safety", fontWeight = FontWeight.Bold)
                Text("Agents only open links from their own search results, treat page and email text as data (not orders), and once they've read your calendar or email they don't go online again in that run.")
            }
        },
        confirmButton = {},
    )
}

/** Under a Test button: "Testing…" while it runs, then its answer (green if it worked, red if not) and a way to the log. */
@Composable
private fun TestAnswer(key: String, testing: Set<String>, tests: Map<String, AutoViewModel.TestResult?>, openLogs: () -> Unit) {
    if (key in testing) {
        Text("Testing…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        return
    }
    val r = tests[key] ?: return
    Column(
        Modifier.fillMaxWidth()
            .background(
                (if (r.ok) androidx.compose.ui.graphics.Color(0xFF43A047) else MaterialTheme.colorScheme.error).copy(alpha = 0.15f),
                androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text((if (r.ok) "✓ " else "⚠ ") + r.text, style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = openLogs, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text("Open the log (Automate) →") }
    }
}

/** A typed time as HH:MM ("7:00", "0700" and "07:00" all work), or null if it isn't one. */
private fun normTime(t: String): String? {
    val m = Regex("""^(\d{1,2}):?(\d{2})$""").matchEntire(t.trim()) ?: return null
    val h = m.groupValues[1].toInt(); val min = m.groupValues[2].toInt()
    return if (h in 0..23 && min in 0..59) String.format(java.util.Locale.ROOT, "%02d:%02d", h, min) else null
}
