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

/** An agent's tools, alphabetical: key, sign, name. */
private val AGENT_TOOLS = listOf(
    Triple("calendar", "📅", "Calendar"), Triple("email", "✉️", "Email"), Triple("news", "📰", "News"),
    Triple("pages", "📄", "Open pages"), Triple("web", SIGN_WEB, "Web search"),
)

// What each tool lets the agent do, on a long press (5.8.25).
private val TOOL_NOTES = mapOf(
    "calendar" to "Read your calendar: today, tomorrow or the next 7 days",
    "email" to "Read your recent emails (needs email under Connectors)",
    "news" to "Today's news on a topic",
    "pages" to "Open pages from its search or news results (only those links)",
    "web" to "Search the web",
)

private val runTime get() = DateTimeFormatter.ofPattern("EEE d MMM HH:mm", SCREEN)
/** For a shared result: English, as every shared text. */
private fun shareTime(ms: Long) = DateTimeFormatter.ofPattern("EEE d MMM HH:mm", Locale.ENGLISH).format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

private fun fmtTime(ms: Long) = runTime.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutomationsScreen(s: UiState, st: StudioViewModel, av: AutoViewModel, openChat: () -> Unit, openLogs: () -> Unit = {}) {
    val list by av.list.collectAsState()
    val runs by av.runs.collectAsState()
    val nasRuns by av.nasRuns.collectAsState()
    val nasRunning by av.nasRunning.collectAsState()
    val running by av.running.collectAsState()
    val conn by av.connectors.collectAsState()
    val note by av.note.collectAsState()
    var editing by remember { mutableStateOf<Automation?>(null) }
    var section by av::section // list, results, connectors; kept in the view model, so coming back opens the same one
    var agentInfo by remember { mutableStateOf(false) }
    // The automations' 🔍 Search and sorting (newest first unless chosen otherwise; kept).
    var autoSearching by remember { mutableStateOf(false) }
    var autoQuery by remember { mutableStateOf("") }
    var autoSort by rememberSaveable { mutableStateOf(st.setting("auto.sort", "new")) }
    LaunchedEffect(Unit) {
        if (av.cameBack) av.cameBack = false
        else {
            section = "list"
            av.scroll.scrollTo(0)
        }
        av.refresh()
    }
    // The NAS agent said a result came: read again (agent 2.9.0).
    val nasNews by NasEvents.runs.collectAsState()
    LaunchedEffect(nasNews) { if (nasNews > 0) av.refresh(force = true) }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().verticalScroll(av.scroll).padding(Space.page), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
        // ↶ Undo the last change or deletion (5.8.21).
        val listUndo by av.listUndo.collectAsState()
        listUndo?.let { (what, _) -> UndoBar(what, onUndo = { av.undoListChange() }, onClose = { av.listUndoSeen() }) }
        // Automate and Results on the left, Connectors (their set-up) at the right edge.
        // On a narrow phone Connectors goes on the next line (5.8.41: it was squeezed to 10 dp, a letter a line).
        TextWithButtons(text = { Row(horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
            FilterChip(selected = section == "list", onClick = { section = "list" }, label = { SignText(sign("Automate") + " Automate") }, modifier = Modifier.hint("Your agents and processes, and examples to start from"))
            FilterChip(selected = section == "results", onClick = { section = "results"; av.refresh() }, label = { SignText("📬 Results") }, modifier = Modifier.hint("What the automations brought back, newest first"))
        } }) {
            FilterChip(selected = section == "connectors", onClick = { section = "connectors" }, label = { SignText("🔗 Connectors") }, modifier = Modifier.hint("Calendar, email, NAS agent: where automations fetch from"))
        }
        note?.let { n ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Row(Modifier.padding(Space.card), verticalAlignment = Alignment.CenterVertically) {
                    Text(n, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { av.noteShown() }) { BtnLabel("OK", symbol = "✓") }
                }
            }
        }
        when (section) {
            "results" -> {
                val hidden by av.hidden.collectAsState()
                ResultsList((runs + nasRuns).filter { it.id !in hidden }, st, av, openChat, kinds = list.associate { it.id to it.kind })
            }
            "connectors" -> ConnectorsCard(conn, av, openLogs)
            else -> {
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                    // Alphabetical: Agent, then Process.
                    OutlinedButton(onClick = { editing = Automation("", "New agent", kind = "agent", time = "", tools = setOf("web", "pages")) }) {
                        BtnLabel("Agent", AgentIcon, note = "New agent: gets a goal and tools, and decides its own steps")
                    }
                    OutlinedButton(onClick = { editing = Automation("", "New process") }) { BtnLabel("Process", ProcessIcon, note = "New process: fetches something (news, calendar, email); a model works on it") }
                    TextButton(onClick = { agentInfo = true }, modifier = Modifier.hint("Agents and processes: what they are")) { SignText(SIGN_INFO) }
                }
                Text("Start from an example:", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
                    for (t in AUTOMATION_TEMPLATES) {
                        TextButton(onClick = { editing = t }) { BtnLabel(t.name, symbol = SIGN_ADD, tag = t.name, note = "Start from this example; change anything before saving") }
                    }
                }
                if (list.isEmpty()) Text("No automations yet. Agent or Process makes one: a morning summary of your email, today's news, a reminder.", style = MaterialTheme.typography.bodyMedium)
                val lastAt = (runs + nasRuns).groupBy { it.automationId }.mapValues { (_, r) -> r.maxOf { it.at } }
                if (list.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { SettingDropdown("Sort", AUTO_SORTS, autoSort) { autoSort = it; st.setSetting("auto.sort", it) } }
                    if (!autoSearching) SearchButton("Find automations by name or instruction") { autoSearching = true }
                }
                if (autoSearching) SearchField(autoQuery, { autoQuery = it }, onClose = { autoSearching = false; autoQuery = "" }, hint = "Names and instructions")
                val created = list.withIndex().associate { (i, a) -> a.id to i } // saved in the order they were made
                val shownList = list.filter { Find.matchesAny(autoQuery, it.name, it.instruction, it.sourceArg) }.let { l ->
                    when (autoSort) {
                        "name" -> l.sortedBy { it.name.lowercase() }
                        "kind" -> l.sortedWith(compareBy<Automation> { it.kind }.thenBy { it.name.lowercase() }) // agents, then processes
                        "last" -> l.sortedByDescending { lastAt[it.id] ?: 0L }
                        "next" -> l.sortedBy { a -> (if (a.enabled) AutoScheduler.next(a) else null)?.atZone(java.time.ZoneId.systemDefault())?.toEpochSecond() ?: Long.MAX_VALUE }
                        else -> l.sortedByDescending { created[it.id] ?: 0 }
                    }
                }
                if (autoQuery.isNotBlank() && shownList.isEmpty()) Text("No automation matches.", style = MaterialTheme.typography.bodyMedium)
                for (a in shownList) {
                    val last = (runs + nasRuns).filter { it.automationId == a.id }.maxByOrNull { it.at }
                    // One its schedule started on the NAS shows as running too (5.8.86, agent 2.9.29).
                    val doing = running[a.id] ?: if (a.where == "nas" && a.id in nasRunning) "Running on the NAS (by its schedule)…" else null
                    val stoppable = a.where == "phone" || av.canStopOnNas()
                    AutomationCard(a, doing, last, stoppable, onEdit = { editing = a }, onRun = { av.runNow(a) }, onEnable = { av.setEnabled(a, it) }, onStop = { av.stopRun(a) })
                }
                if (list.any { it.where == "phone" && it.scheduled }) {
                    Explain("Phone automations run about at their time, even with the app closed, when the phone can reach the Tiiny " +
                            "(home Wi-Fi, or the VPN already on). Android may delay them by some minutes while the phone sleeps.")
                }
            }
        }
    }
    JumpButtons(av.scroll, "screen") // ⤒ ⤓ (5.8.67): a screen up or down; twice quickly, top or end
    }
    editing?.let { e -> AutomationEditor(e, s.models, conn, onSave = { av.save(it); editing = null }, onDelete = { av.delete(it); editing = null }) { editing = null } }
    if (agentInfo) AgentInfo { agentInfo = false }
}

@Composable
private fun AutomationCard(a: Automation, doing: String?, last: AutoRun?, stoppable: Boolean, onEdit: () -> Unit, onRun: () -> Unit, onEnable: (Boolean) -> Unit, onStop: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onEdit)) {
        Column(Modifier.padding(Space.card), verticalArrangement = Arrangement.spacedBy(Space.tight)) {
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onEdit) { BtnLabel("Edit", symbol = "✎", note = "Change what it does, when, and with which model") }
                // A run has the red ■ Stop: on the phone (5.8.83), on the NAS with agent 2.9.29 (5.8.86).
                if (doing != null && stoppable && doing != STOPPING) StopAsking("this run", "Nothing of it is kept. Models unloaded for it are loaded back.", onStop = onStop)
                else TextButton(onClick = onRun, enabled = doing == null, modifier = Modifier.whyOff(off((doing != null) to WhyOff.WORKING))) { BtnLabel("Run now", symbol = "▶", note = "Run it once now, outside its schedule") }
            }
        }
    }
}

/** How Automate's results can be ordered. */
private val RESULT_SORTS = listOf(
    // A sort menu: the standard choice first, the rest A to Z. A named exception to A to Z (his choice A of 30 Dec 2026).
    "new" to "Newest first", "name" to "By automation", "kind" to "By type", "old" to "Oldest first", "problems" to "Problems first",
)

/** The automations' order (newest first is the standard). */
private val AUTO_SORTS = listOf(
    "new" to "Newest first", "name" to "A–Z", "kind" to "By type", "last" to "Last run", "next" to "Next run",
)

/**
 * Automate → Results: sorted as chosen (by automation: grouped under its name), long-press to mark (as in the
 * Gallery): All, Share, Delete (with Undo), ✕.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ResultsList(all0: List<AutoRun>, st: StudioViewModel, av: AutoViewModel, openChat: () -> Unit, kinds: Map<String, String> = emptyMap()) {
    // 🔍 Search the results (name and text), and From: one automation's results only.
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var fromPicked by rememberSaveable { mutableStateOf("") }
    // By automation (its id; the newest name shown). One whose results are all gone stops filtering by itself.
    val sources = all0.sortedByDescending { it.at }.distinctBy { it.automationId }.map { it.automationId to it.name }.sortedBy { it.second.lowercase() }
    val from = fromPicked.takeIf { f -> sources.any { it.first == f } } ?: ""
    val all = all0.filter { (from.isEmpty() || it.automationId == from) && Find.matchesAny(query, it.name, it.text) }
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val ctx = LocalContext.current
    var sort by rememberSaveable { mutableStateOf("new") }
    var selected by remember { mutableStateOf(setOf<String>()) }
    val undo by av.undo.collectAsState()
    val runs = when (sort) {
        "old" -> all.sortedBy { it.at }
        "name" -> all.sortedWith(compareBy<AutoRun> { it.name.lowercase() }.thenByDescending { it.at })
        "problems" -> all.sortedWith(compareBy<AutoRun> { it.ok }.thenByDescending { it.at })
        "kind" -> all.sortedWith(compareBy<AutoRun> { kinds[it.automationId] ?: "~" }.thenByDescending { it.at })
        else -> all.sortedByDescending { it.at }
    }
    val marked = runs.filter { it.id in selected }
    androidx.activity.compose.BackHandler(enabled = marked.isNotEmpty()) { selected = emptySet() }
    fun share(rs: List<AutoRun>) {
        val text = rs.joinToString("\n\n---\n\n") { "${it.name} · ${shareTime(it.at)}\n\n${it.text}" }
        ctx.startActivity(android.content.Intent.createChooser(
            android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text),
            "Share results",
        ))
    }
    undo?.let { n ->
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
            Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${count(n, "result")} deleted", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                TextButton(onClick = { av.undoDelete() }) { BtnLabel("Undo", symbol = "↶", note = "Bring the deleted results back") }
            }
        }
    }
    if (marked.isNotEmpty()) androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp),
        ) {
        Text("${marked.size} marked", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        TextButton(onClick = { selected = runs.map { it.id }.toSet() }) { BtnLabel("All", symbol = "☑", note = "Mark every result") }
        TextButton(onClick = { av.deleteRuns(marked); selected = emptySet() }) { BtnLabel("Delete", androidx.compose.material.icons.Icons.Filled.Delete, note = "Delete the marked results (Undo brings them back)") }
        TextButton(onClick = { share(marked) }) { BtnLabel("Share", androidx.compose.material.icons.Icons.Filled.Share, note = "Send the marked results to another app") }
        TextButton(onClick = { selected = emptySet() }) { BtnLabel("Done", symbol = "✕", note = "Done choosing: nothing stays marked") }
    } else if (all0.isNotEmpty()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { SettingDropdown("Sort", RESULT_SORTS, sort) { sort = it } }
            if (!searching) SearchButton("Find results by name or text") { searching = true }
        }
        if (sources.size > 1) SettingDropdown("From", listOf("" to "All automations") + sources, from) { fromPicked = it }
        if (searching) SearchField(query, { query = it }, onClose = { searching = false; query = "" }, hint = "Names and results")
    }
    // 🪙 Token budget: what the automations used today and in the last 7 days, the biggest first (counted from 5.8.14
    // and NAS agent 2.9.2 on), so one that runs away (a loop, a too-broad email rule) shows.
    if (marked.isEmpty() && all0.any { it.tokens > 0 }) {
        var budgetOpen by remember { mutableStateOf(false) }
        val now = System.currentTimeMillis()
        val dayStart = java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val week = all0.filter { now - it.at < 7 * 86_400_000L }
        val today = week.filter { it.at >= dayStart }.sumOf { it.tokens }
        // 5.8.156: by the automation itself (its id), under its newest name. By name alone, two automations of one name
        // were added together and a renamed one stood there twice.
        val perName = week.groupBy { it.automationId.ifBlank { it.name } }.values
            .map { l -> l.maxBy { it.at }.name to (l.sumOf { it.tokens } to l.size) }.sortedByDescending { it.second.first }
        TextButton(onClick = { budgetOpen = !budgetOpen }, modifier = Modifier.hint("Tokens the automations used, per automation")) {
            SignText((if (budgetOpen) "▾ " else "▸ ") + "🪙 Tokens: ${fmtTokens(today)} today · ${fmtTokens(week.sumOf { it.tokens })} in 7 days")
        }
        if (budgetOpen) Column(Modifier.padding(start = 12.dp)) {
            for ((name, v) in perName) Text(
                "$name: ${fmtTokens(v.first)} in ${count(v.second, "run")}",
                style = MaterialTheme.typography.bodySmall,
            )
            Explain("Prompts and answers, as the Tiiny counted them; runs before 5.8.14 (NAS: agent 2.9.2) weren't counted.")
        }
    }
    if (all0.isEmpty()) Text("No results yet. Run an automation, or wait for its time.", style = MaterialTheme.typography.bodyMedium)
    else if (all.isEmpty()) Text("No result matches.", style = MaterialTheme.typography.bodyMedium)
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
            Column(Modifier.padding(Space.card), verticalArrangement = Arrangement.spacedBy(Space.tight)) {
                Text(
                    (if (on) "✓ " else "") + (if (r.ok) "" else "⚠ ") + r.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (r.ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                )
                Text(
                    fmtTime(r.at) + (if (r.where == "nas") " · NAS" else " · phone") + (r.model.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "") +
                        (if (r.tokens > 0) " · ${fmtTokens(r.tokens)} tokens" else ""),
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
                    // 5.8.155: a wrapping row; with words shown on a narrow phone the three were squeezed.
                    androidx.compose.foundation.layout.FlowRow {
                        if (r.ok) TextButton(onClick = { st.startChatWith(r.name, r.text); openChat() }) { BtnLabel("Continue in chat", symbol = "💬", note = "Open a new chat with this result, to ask about it", link = true) }
                        TextButton(onClick = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(r.text)) }) { BtnLabel("Copy", symbol = "⧉", note = "Copy this result") }
                        TextButton(onClick = { av.deleteRuns(listOf(r)) }) { BtnLabel("Delete", androidx.compose.material.icons.Icons.Filled.Delete, note = "Delete this result (Undo brings it back)") }
                    }
                } else Text(r.text.replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1").replace(Regex("[#*_`>]"), "").replace(Regex("\\s+"), " ").trim().take(140), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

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
        "The automation is removed${if (start.where == "nas") " from this app and the NAS" else ""}. ↶ Undo at the top brings it back; its results stay under Results.",
        onDelete = { confirmDelete = false; onDelete(start) }, onCancel = { confirmDelete = false },
    )
    // Recommended (👍) first, then alphabetically, as in the other model menus.
    val recIds = Recs.forTasks(listOf("tools") + Recs.tasksFor("chat")).map { it.id }.distinct() // 5.8.113: the picks for using tools first
    val chatModels = models.filter { it.isChat }
        .sortedWith(compareBy({ recIds.indexOf(it.id).let { i -> if (i < 0) Int.MAX_VALUE else i } }, { it.name.lowercase() }))
    val dayNames = listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su")
    // Closing with changes not saved (✕, a tap outside, Back) asks first: a long goal isn't lost to a stray tap.
    var discardAsk by remember { mutableStateOf(false) }
    val close = { if (a != start || timed != start.time.isNotBlank()) discardAsk = true else onClose() }
    if (discardAsk) ConfirmDelete(
        "Discard your changes?", "What you changed in this automation isn't saved.",
        onDelete = { discardAsk = false; onClose() }, onCancel = { discardAsk = false }, deleteText = "Discard", cancelText = "Keep editing",
    )
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = close,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.94f).widthIn(max = 640.dp),
        title = { ClosableTitle(close) { SignText(if (a.kind == "agent") "$SIGN_AGENT Agent" else "$SIGN_PROCESS Process") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                OutlinedTextField(a.name, { a = a.copy(name = it.take(60)) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                // 1. When
                Text("When", style = MaterialTheme.typography.titleMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // One label that doesn't flip: a switch saying "Only when I tap Run" while off read as the opposite.
                    Text("At a set time" + if (timed) "" else " (off: only when you tap Run now)", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(Space.section))
                    Switch(checked = timed, onCheckedChange = { timed = it; a = a.copy(time = if (it) a.time.ifBlank { "07:00" } else "") })
                }
                if (timed) {
                    OutlinedTextField(
                        a.time, { t -> a = a.copy(time = t.filter { it.isDigit() || it == ':' }.take(5)) },
                        label = { Text("Time (HH:MM)") }, singleLine = true, isError = normTime(a.time) == null,
                        modifier = Modifier.width(160.dp),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                        for (d in 1..7) FilterChip(
                            selected = d in a.days,
                            onClick = { a = a.copy(days = if (d in a.days) a.days - d else a.days + d) },
                            label = { Text(dayNames[d - 1]) },
                        )
                    }
                }
                SettingDropdown("Runs on", listOf("nas" to "NAS agent" + (if (conn.nasReady) "" else ": not set up"), "phone" to "This phone"), a.where) {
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
                        listOf("calendar" to "Calendar", "email" to "Email" + if (conn.emailReady) "" else ": not set up", "news" to "News", "none" to "Nothing", "web" to "Web search"),
                        a.source,
                    ) { if (it != "email" || conn.emailReady) a = a.copy(source = it, sourceArg = if (it == "calendar") "today" else if (it == "email") "24" else "") }
                    when (a.source) {
                        "news", "web" -> OutlinedTextField(a.sourceArg, { a = a.copy(sourceArg = it.take(200)) },
                            label = { Text(if (a.source == "news") "Topic (blank: top stories)" else "Search for") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        "calendar" -> SettingDropdown("Range", listOf("today" to "Today", "tomorrow" to "Tomorrow", "week" to "Next 7 days"), a.sourceArg) { a = a.copy(sourceArg = it) }
                        "email" -> {
                            SettingDropdown("From the last", listOf("12" to "12 hours", "24" to "24 hours", "72" to "3 days", "168" to "7 days"), a.sourceArg) { a = a.copy(sourceArg = it) }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Only unread", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                Spacer(Modifier.width(Space.section))
                                Switch(checked = a.unreadOnly, onCheckedChange = { a = a.copy(unreadOnly = it) })
                            }
                            if (!conn.emailReady) Text("Set up email under Connectors first.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else {
                    Text("Tools the agent may use", style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                        for ((k, label) in AGENT_TOOLS.map { (k, sign, name) -> k to "$sign $name" }) {
                            // Email needs its connector: greyed until it's set up (one chosen before can still be taken off).
                            val can = k != "email" || conn.emailReady || k in a.tools
                            FilterChip(selected = k in a.tools, enabled = can, onClick = { a = a.copy(tools = if (k in a.tools) a.tools - k else a.tools + k) }, label = { SignText(label) }, modifier = Modifier.whyOff(off(!can to "Email needs email set up under Connectors.")).hint(TOOL_NOTES[k] ?: label))
                        }
                    }
                    if (!conn.emailReady) Text("✉️ Email needs email set up under Connectors.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (a.tools.any { it in setOf("calendar", "email") } && a.tools.any { it in setOf("web", "news", "pages") }) {
                        Explain("Safety: once the agent has read your calendar or email in a run, it can't search or open pages for the " +
                                "rest of that run, so nothing private can leak out in a search.")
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
                    Text("Load it if needed", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(Space.section))
                    Switch(checked = a.loadModel, onCheckedChange = { a = a.copy(loadModel = it) })
                }
                // 5.8.54: this automation may make room for its model itself.
                if (a.model.isNotBlank() && a.loadModel) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("May unload other models", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(Space.section))
                        Switch(checked = a.mayUnload, onCheckedChange = { a = a.copy(mayUnload = it) })
                    }
                    Explain(
                        "Off: if its model doesn't fit beside the loaded ones, this ${a.kind} fails and says so. On: it unloads what is in the way, and loads it back when it's done; not while an answer is being written or something is being made (that run then fails and says so)." +
                            if (a.where == "nas") " On the NAS this needs NAS agent 2.9.17 or newer; until then it runs as if off." else ""
                    )
                }
                // 4. Task
                Text(if (a.kind == "agent") "Goal" else "What to do with it", style = MaterialTheme.typography.titleMedium)
                Box {
                    OutlinedTextField(a.instruction, { a = a.copy(instruction = it.take(2000)) }, minLines = 3, modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(if (a.kind == "agent") "e.g. Find this week's best offers for a wing foil board under 900 CHF" else "e.g. Summarise in 5 bullet points") }, clear = false)
                    ClearX(a.instruction.isNotEmpty(), { a = a.copy(instruction = "") }, Modifier.align(Alignment.BottomEnd))
                }
                // 5. Result
                // Android 13 on: notices need the permission, asked here (without it, no result and no failure showed).
                val notifyCtx = LocalContext.current
                val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Notify me with the result (failures always notify)", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(Space.section))
                    Switch(checked = a.notify, onCheckedChange = {
                        a = a.copy(notify = it)
                        if (it && android.os.Build.VERSION.SDK_INT >= 33 &&
                            androidx.core.content.ContextCompat.checkSelfPermission(notifyCtx, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                        ) askNotify.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    })
                }
            }
        },
        // Delete, Save: A to Z, both in one slot (5.8.112: Save stood first, and the check could not read the other slot).
        confirmButton = {
            if (start.id.isNotBlank()) TextButton(onClick = { confirmDelete = true }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error), modifier = Modifier.hint("Delete this automation; its results stay")) { BtnLabel("Delete", androidx.compose.material.icons.Icons.Filled.Delete) }
            val valid = a.name.isNotBlank() && a.instruction.isNotBlank() &&
                (!timed || normTime(a.time) != null && a.days.isNotEmpty()) &&
                (a.kind != "agent" || a.tools.isNotEmpty()) && (a.where != "nas" || conn.nasReady)
            TextButton(onClick = { onSave(a.copy(time = if (timed) normTime(a.time) ?: "" else "")) }, enabled = valid, modifier = Modifier.whyOff(
                    off(
                        a.name.isBlank() to "Give it a name.",
                        a.instruction.isBlank() to "Say what it should do.",
                        (timed && normTime(a.time) == null) to "Enter a time, e.g. 07:00.",
                        (timed && a.days.isEmpty()) to "Pick at least one day.",
                        (a.kind == "agent" && a.tools.isEmpty()) to "Pick at least one tool.",
                        (a.where == "nas" && !conn.nasReady) to WhyOff.NAS,
                    ),
                )) { BtnLabel("Save", symbol = "✓", note = "Keep the changes") }
        },
    )
}

@Composable
private fun AgentInfo(onClose: () -> Unit) {
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.92f).widthIn(max = 640.dp),
        title = { ClosableTitle(onClose) { Text("Agents and processes") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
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

/** A typed time as HH:MM ("7:00", "0700" and "07:00" all work), or null if it isn't one. */
private fun normTime(t: String): String? {
    val m = Regex("""^(\d{1,2}):?(\d{2})$""").matchEntire(t.trim()) ?: return null
    val h = m.groupValues[1].toInt(); val min = m.groupValues[2].toInt()
    return if (h in 0..23 && min in 0..59) String.format(java.util.Locale.ROOT, "%02d:%02d", h, min) else null
}

/** A token count with English thousands marks (12,345), as every number in the app. */
internal fun fmtTokens(n: Int): String = "%,d".format(java.util.Locale.ENGLISH, n)
