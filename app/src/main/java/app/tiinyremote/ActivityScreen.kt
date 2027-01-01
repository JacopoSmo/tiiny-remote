@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.tiinyremote

import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Context

// The Activity page: the device's state, unlocking, and the log.

/** Colours of the log's kinds. */
internal fun logColor(type: String): Color = when (type) {
    "Device" -> Color(0xFF1E88E5)
    "Models" -> Color(0xFF3949AB)
    "Unlock" -> Color(0xFF8E24AA)
    "VPN" -> Color(0xFF00897B)
    "Chat" -> Color(0xFFF4511E)
    "Search" -> Color(0xFF43A047)
    "Create" -> Color(0xFFFFB300)
    "Automate" -> Color(0xFF6D4C41)
    "Code" -> Color(0xFF00ACC1)
    "Test" -> Color(0xFF5E35B1)
    else -> Color.Gray
}

@Composable
internal fun UnlockScreen(s: UiState, vm: MainViewModel, st: StudioViewModel) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("log_ui", android.content.Context.MODE_PRIVATE) }
    val entries by ApiLog.entries.collectAsState()
    // Which kinds to show (empty = all), and "issues only"; remembered.
    var shown by remember { mutableStateOf(prefs.getStringSet("types", emptySet())!!.toSet()) }
    var problems by remember { mutableStateOf(prefs.getBoolean("problems", false)) }
    // 🔍 Search: within the chosen kinds, the entries holding every word.
    var searching by remember { mutableStateOf(false) }
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val found = entries.filter { (shown.isEmpty() || it.type in shown) && (!problems || it.error) && Find.matchesAny(query, it.text, it.type, ApiLog.shown(it.type)) }
    // The newest 1,500 of them are shown (5.8.98); the kinds and the search reach all 3,000 kept.
    val list = found.take(ApiLog.SHOWN)
    // Long-press picks entries: then Share and Copy send only those (an error with what came before and after it).
    var picked by remember { mutableStateOf(setOf<Long>()) }
    val pickedEntries = entries.filter { it.id in picked }
    // ✍ Note: what you know about the chosen entries, for every later 🔬 Analyse.
    var noteAsk by remember { mutableStateOf(false) }
    if (noteAsk) {
        var note by remember { mutableStateOf("") }
        ScaledAlertDialog(
            onDismissRequest = { noteAsk = false },
            title = { Text("Note for Analyse") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                    Text(
                        "What you know about the ${pickedEntries.size} chosen entr${if (pickedEntries.size == 1) "y" else "ies"}. Saved as a file of the project Log analysis: 🔬 Analyse finds it among the project's files and takes it into account. Change or remove it there.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Field(note, { note = it.take(1000) }, "Your note", lines = 3, placeholder = "e.g. This NPU warning right after loading is harmless.")
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { st.addLogNote(pickedEntries, note); noteAsk = false; picked = emptySet() },
                    enabled = note.isNotBlank(), modifier = Modifier.whyOff(off(note.isBlank() to "Write the note first.")),
                ) { BtnLabel("Save", symbol = "✓", note = "Keep the note; Analyse takes it into account") }
            },
            dismissButton = { TextButton(onClick = { noteAsk = false }) { BtnLabel("Cancel", symbol = "✕") } },
        )
    }
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var showFaults by remember { mutableStateOf(false) }
    var showTelemetry by remember { mutableStateOf(false) }
    if (showTelemetry) TelemetryDialog { showTelemetry = false }
    if (showFaults) ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = { showFaults = false },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.92f).widthIn(max = 640.dp),
        title = { ClosableTitle({ showFaults = false }) { Text("NPU faults") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) { FaultSection() }
        },
        confirmButton = {},
    )

    Column(
        Modifier
            .fillMaxSize()
            .padding(Space.page),
        verticalArrangement = Arrangement.spacedBy(Space.gap),
    ) {
        // 🐞 Bug reporter: a GitHub issue for the developer (Report.kt).
        var reporting by remember { mutableStateOf(false) }
        if (reporting) ReportDialog(s) { reporting = false }
        val logList = androidx.compose.foundation.lazy.rememberLazyListState()
        // The top of the page scrolls away with the log (5.8.79): fixed, it left a tall phone one line of log. It is the
        // list's first entry; only the bar of the chosen entries stays in place, to be reached from far down the log.
        val top: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                // The title, and its buttons on the right; on a narrow phone they wrap under each other instead of squeezing it.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Logs", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(end = 8.dp))
                    FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalArrangement = Arrangement.Center) {
                    // The faults kept across restarts (the log forgets them): per pair, with the warning before loading such a pair.
                    // Counted anew when the window closes and when the log changes (a new fault is logged).
                    val faultsN = remember(showFaults, entries.firstOrNull()?.id) { FaultLog.all(ctx).size }
                    TextButton(onClick = { reporting = true }) { BtnLabel("Bug reporter", symbol = "🐞", note = "Describe a fault; opens a GitHub issue with the cleaned log") }
                    TextButton(onClick = { showFaults = true }) { BtnLabel(if (faultsN > 0) "NPU faults $faultsN" else "NPU faults", symbol = "⚠", tag = if (faultsN > 0) "$faultsN" else null, note = "The faults the Tiiny's NPU reported, newest first") }
                    TextButton(onClick = { showTelemetry = true }) { BtnLabel("Telemetry", symbol = "📈", note = "The Tiiny's heat and load over the last hour, day or week, as the NAS agent read them") }
                    OutlinedButton(onClick = { vm.unlock() }, enabled = !s.unlocking, modifier = Modifier.whyOff(off(s.unlocking to "Unlocking already…"))) {
                        BtnLabel(if (s.unlocking) "Unlocking…" else "Unlock Tiiny", androidx.compose.material.icons.Icons.Filled.Lock, note = "Unlock the Tiiny after a restart, as set under Settings → Unlocking after a restart")
                    }
                    }
                }
                if (s.unlocking) LinearProgressIndicator(Modifier.fillMaxWidth())
                // Open while it holds text too (5.8.28: the text is kept when you leave the page, the open field wasn't, so the
                // log came back narrowed with nothing saying why).
                if (searching || query.isNotBlank()) SearchField(query, { query = it }, onClose = { searching = false; query = "" }, hint = "Search the log")
                // Filter buttons, each in its kind's colour.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                    FilterChip(
                        selected = shown.isEmpty(),
                        onClick = { shown = emptySet(); prefs.edit().putStringSet("types", shown).apply() },
                        label = { Text("All") },
                        modifier = Modifier.hint("Every kind of entry"),
                    )
                    for (t in ApiLog.TYPES) {
                        val c = logColor(t)
                        val n = entries.count { it.type == t }
                        FilterChip(
                            selected = t in shown,
                            onClick = {
                                shown = if (t in shown) shown - t else shown + t
                                prefs.edit().putStringSet("types", shown).apply()
                            },
                            label = { Text(ApiLog.shown(t).let { if (n > 0) "$it $n" else it }) },
                            modifier = Modifier.hint("Only ${ApiLog.shown(t)} entries; tap more kinds to add them"),
                            leadingIcon = { Box(Modifier.size(10.dp).background(c, CircleShape)) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = c.copy(alpha = 0.25f)),
                        )
                    }
                    FilterChip(
                        selected = problems,
                        onClick = { problems = !problems; prefs.edit().putBoolean("problems", problems).apply() },
                        label = { Text("⚠ Issues") },
                        modifier = Modifier.hint("Only problems"),
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.errorContainer),
                    )
                }
                if (pickedEntries.isEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${list.size} entr${if (list.size == 1) "y" else "ies"}" + (if (shown.isNotEmpty() || problems || query.isNotBlank()) " shown" else "") + searchNote(query),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ClearSearch(query) { searching = false; query = "" }
                }
                androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalArrangement = Arrangement.Center) {
                    TextButton(
                        onClick = { st.analyseLog(buildReport(ctx, s, shown.takeIf { it.isNotEmpty() }, problems, picked = list.takeIf { query.isNotBlank() })) },
                        enabled = list.isNotEmpty(),
                        modifier = Modifier.whyOff(off(list.isEmpty() to "Nothing shown to analyse.")),
                    ) { BtnLabel("Analyse", symbol = "🔬", note = "A model looks into the shown entries (project Log analysis)") }
                    DangerButton("Clear", onClick = { vm.clearLog() }, icon = androidx.compose.material.icons.Icons.Filled.Clear, twice = true, note = "Empty the whole log; tap twice")
                    if (!searching && query.isBlank()) SearchButton("Find words in the log") { searching = true }
                    TextButton(onClick = { shareLog(ctx, s, shown.takeIf { it.isNotEmpty() }, problems, picked = list.takeIf { query.isNotBlank() }) }) { BtnLabel("Share", androidx.compose.material.icons.Icons.Filled.Share, note = "Send the shown entries to another app") }
                    // The Tiiny's own request statistics, added to the log as one entry.
                    TextButton(onClick = { vm.logTiinyStats() }, enabled = s.device == DeviceState.ONLINE, modifier = Modifier.whyOff(off((s.device != DeviceState.ONLINE) to WhyOff.TIINY))) { BtnLabel("Tiiny stats", symbol = "📊", note = "Add the Tiiny's own request counts to the log") }
                }
                }
            }
        }
        // The count on its own line and the buttons wrapping, A to Z (5.8.22): on a narrow phone the row squeezed the
        // count into a tall column and pushed Share and Clear off the screen.
        if (pickedEntries.isNotEmpty()) {
            Text("${pickedEntries.size} chosen", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
            androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalArrangement = Arrangement.Center) {
                TextButton(onClick = { st.analyseLog(buildReport(ctx, s, picked = pickedEntries)); picked = emptySet() }) { BtnLabel("Analyse", symbol = "🔬", note = "A model looks into the chosen entries (project Log analysis)") }
                TextButton(onClick = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(buildReport(ctx, s, picked = pickedEntries))); picked = emptySet() }) {
                    BtnLabel("Copy", symbol = "⧉", note = "Copy the chosen entries as a report")
                }
                TextButton(onClick = { noteAsk = true }) { BtnLabel("Note", symbol = "✍", note = "What you know about these entries, for Analyse") }
                TextButton(onClick = { shareLog(ctx, s, picked = pickedEntries) }) { BtnLabel("Share", androidx.compose.material.icons.Icons.Filled.Share, note = "Send the chosen entries to another app") }
                TextButton(onClick = { picked = emptySet() }) { BtnLabel("Cancel", symbol = "✕", note = "Unchoose the entries") }
            }
        }
        // While choosing: what to do now (always). Otherwise an explanation (Settings → Display → Explanations).
        if (pickedEntries.isNotEmpty()) Text("Tap entries to add or remove them. Analyse, Share and Copy use only the chosen ones.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // Read again every half minute: over midnight "Today" becomes "Yesterday" without leaving the page.
        val today by androidx.compose.runtime.produceState(java.time.LocalDate.now()) {
            while (true) { kotlinx.coroutines.delay(30_000); value = java.time.LocalDate.now() }
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
        LazyColumn(Modifier.fillMaxSize(), state = logList, verticalArrangement = Arrangement.spacedBy(Space.tight)) {
            item(key = "top", contentType = "top") { top() }
            if (list.isEmpty()) item { Text("Nothing here yet.", style = MaterialTheme.typography.bodyMedium) }
            // A heading where the day changes (5.8.85), inside the entry's own item: the list's positions stay the entries'.
            itemsIndexed(list, key = { _, e -> e.id }) { i, e ->
                val k = e.id
                Column(verticalArrangement = Arrangement.spacedBy(Space.tight)) {
                    if (LogDays.starts(list, i)) Text(
                        LogDays.heading(LogDays.dayOf(e.ms), today, SCREEN),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LogRow(
                        e,
                        chosen = k in picked,
                        choosing = picked.isNotEmpty(),
                        onChoose = { picked = if (k in picked) picked - k else picked + k },
                    )
                }
            }
            if (found.size > list.size) item(key = "more", contentType = "more") {
                Text("The newest ${"%,d".format(java.util.Locale.UK, list.size)} of ${"%,d".format(java.util.Locale.UK, found.size)} entries are shown. Pick a kind or search to reach the older ones.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // The day of the entry at the top stays in view once the page's top has scrolled away: on the right, where an
        // entry's first line (time and kind) is empty.
        val topDay by remember(list) { derivedStateOf { logList.firstVisibleItemIndex.takeIf { it >= 1 }?.let { list.getOrNull(it - 1) }?.let { LogDays.dayOf(it.ms) } } }
        topDay?.let { d ->
            Surface(
                color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(bottomStart = 8.dp),
                modifier = Modifier.align(Alignment.TopEnd),
            ) {
                Text(LogDays.heading(d, today, SCREEN), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
            }
        }
        // ⤒ ⤓ (5.8.67): one entry up or down; twice quickly, to the newest entry at the top or the oldest at the end.
        JumpButtons(logList, "entry")
        }
    }
}

/** One log line: a bar in its kind's colour, time and kind, and the text (tap to see all of a long one). */
@Composable
internal fun LogRow(e: LogEntry, chosen: Boolean, choosing: Boolean, onChoose: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val c = logColor(e.type)
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .background(
                when {
                    chosen -> MaterialTheme.colorScheme.primaryContainer
                    e.error -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                    else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                },
            )
            // Tap opens a long entry (or, while choosing, adds or removes it); long-press starts choosing.
            .combinedClickable(onClick = { if (choosing) onChoose() else open = !open }, onLongClick = onChoose),
    ) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(c))
        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(e.time, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(Space.gap))
                Text(ApiLog.shown(e.type), style = MaterialTheme.typography.labelSmall, color = c)
                if (chosen) {
                    Spacer(Modifier.width(Space.gap))
                    Text("✓", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
                if (e.error) {
                    Spacer(Modifier.width(Space.gap))
                    Text("⚠", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
            }
            Text(
                e.text,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                maxLines = if (open) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
