@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.tiinyremote

import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.filled.Info
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.DropdownMenuItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.unit.dp
import android.content.Context
import java.util.Locale

// The night shift: its settings, the queue on the NAS, a job's details, Load ahead.

/** Marks a message about something put in tonight's queue: [QueueLink] goes with it. */
internal const val QUEUED = "tonight's queue"

/** A test for now, sent behind the one the NAS is running (5.8.101). */
internal const val QUEUED_BEHIND = "🏠 Queued on the NAS behind the running test"

/** A test's line that says it waits in the NAS's queue: for tonight, or behind a running test. */
internal fun String.isQueued() = QUEUED in this || QUEUED_BEHIND in this

/** How the NAS job a line waits for is doing right now: running (with its step) or failed; nothing while it waits. */
@Composable
internal fun NasJobState(st: StudioViewModel, line: String) {
    val pending by st.tests.pending.collectAsState()
    val queue by st.nasQueue.collectAsState()
    val j = queue.firstOrNull { it.id == pending[line] } ?: return
    when (j.status) {
        "running" -> SignText(
            "Running on the NAS now" + j.progress.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty(),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
        )
        "failed" -> SignText(
            "Failed on the NAS: ${j.summary.take(200)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
        )
    }
}

/** "Open the queue →": to Settings → Night shift, where the queue is listed. */
@Composable
internal fun QueueLink() {
    TextButton(onClick = { Nav.request.value = "nightqueue" }) { BtnLabel("Open the queue", symbol = "🌙", note = "Settings → Night shift: what waits for tonight", link = true) }
}

/** Settings → Night shift: the NAS agent works the night queue in the hours set here; the queue itself. */
@Composable
internal fun NightShiftSettings(s: UiState, vm: MainViewModel, st: StudioViewModel) {
    val cur = s.settings
    val ctx = LocalContext.current
    val nas = remember(cur) { NightShift.ready(ctx) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Use the night shift", style = MaterialTheme.typography.bodyLarge)
            Explain("In these hours the NAS agent works through the night queue (🌙 Tonight beside a start button in Create, and on the Tests page). " +
                    "It loads the models each job needs and puts yours back after. In the morning the results are in the app and a report comes as a notice.")
        }
        // Without the NAS agent there's no one to work at night: greyed (on still turns off).
        Switch(checked = cur.nightShift, enabled = nas || cur.nightShift, modifier = Modifier.whyOff(off((!nas && !cur.nightShift) to WhyOff.NAS)), onCheckedChange = { vm.setDisplay(cur.copy(nightShift = it)) })
    }
    if (!cur.nightShift && !nas) Text(
        WhyOff.NAS,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (cur.nightShift) {
        if (!nas) Text(
            "It needs the NAS agent (2.0 or newer): Automate → Connectors → NAS agent.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
            val hours = (0..23).map { it.toString() to "%02d:00".format(it) }
            Box(Modifier.weight(1f)) { SettingDropdown("From", hours, cur.nightFrom.toString()) { vm.setDisplay(cur.copy(nightFrom = it.toInt())) } }
            Box(Modifier.weight(1f)) { SettingDropdown("To", hours, cur.nightTo.toString()) { vm.setDisplay(cur.copy(nightTo = it.toInt())) } }
        }
        // The same hour twice is no time at all, for the app and the NAS alike (5.8.44: nothing said so).
        if (cur.nightShift && cur.nightFrom == cur.nightTo) Text(
            "From and To are the same hour, so the night shift never opens: nothing in its queue starts. Choose two different hours.",
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
        )
        if (nas) NightQueue(st)
    }
}

/** Settings → In the background → Load ahead: Off, Suggest or Automatic, and 📊 what it has learned. */
@Composable
internal fun LoadAheadSettings(s: UiState, vm: MainViewModel) {
    val cur = s.settings
    var stats by remember { mutableStateOf(false) }
    Text("Load ahead", style = MaterialTheme.typography.bodyLarge)
    Explain("Learns when you use which model and loads it shortly before, so you don't wait for loading. It needs one to two " +
            "weeks of use to guess well. Suggest: a line offers to load. Automatic: loads by itself, into free room only (it never unloads a model).")
    val options = listOf("off" to "Off", "suggest" to "Suggest", "auto" to "Automatic")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            SettingDropdown("", options, cur.loadAhead, shown = { v -> options.firstOrNull { it.first == v }?.second?.substringBefore(" (") ?: v }) {
                vm.setDisplay(cur.copy(loadAhead = it))
            }
        }
        TextButton(onClick = { stats = true }) { BtnLabel("Statistics", symbol = "📊", note = "What Load ahead has learnt about when you use which model") }
    }
    if (stats) LoadAheadDialog { stats = false }
}

/**
 * Load ahead's Suggest line (Chat and Start): a model you usually use in the coming hour, not loaded yet, offered
 * with Load; ✕ hides it for this hour.
 */
@Composable
internal fun LoadAheadLine(s: UiState, vm: MainViewModel) {
    if (s.settings.loadAhead != "suggest" || s.device != DeviceState.ONLINE) return
    val ctx = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(60_000); tick++ } }
    val due = remember(tick, s.models) {
        LoadAhead.dueNow(ctx).mapNotNull { slot -> s.models.firstOrNull { it.id == slot.model && !it.onNpu && it.id !in s.working } }
    }
    val m = due.firstOrNull() ?: return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SignText(
            "🕘 You usually use ${m.name} around now",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = { vm.load(m) }) { BtnLabel("Load", symbol = SIGN_PLAY, note = "Load this model onto the Tiiny now") }
        IconButton(onClick = { LoadAhead.dismiss(ctx, m.id); tick++ }, modifier = Modifier.hint("Not now")) {
            Icon(Icons.Filled.Close, contentDescription = "Not now", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A queued (or running, or failed) NAS job: when, how far, and what it will do. */
@Composable
internal fun NasJobDialog(j: NasAgent.NasJob, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val time = java.text.SimpleDateFormat("EEE HH:mm", SCREEN)
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        title = { ClosableTitle(onClose) { SignText((if (j.whenToRun == "night") "🌙 " else "") + j.title) } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                Text(
                    listOfNotNull(
                        when (j.status) {
                            "running" -> "Running" + (j.progress.ifBlank { null }?.let { ": $it" } ?: "")
                            "failed" -> "Failed: ${j.summary}"
                            else -> if (j.whenToRun == "night") "Waiting for the night shift" else "Waiting for the Tiiny to be free"
                        },
                        "Sent ${time.format(java.util.Date(j.created))}" + (j.started.takeIf { it > 0 }?.let { ", started ${time.format(java.util.Date(it))}" } ?: ""),
                        if (j.status != "failed") JobTime.text(ctx, j) else null,
                    ).joinToString("\n"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(j.about.ifBlank { "What it will do wasn't kept for this job: it was sent before app 5.3.7 and agent 2.5.3." })
            }
        },
        confirmButton = {},
    )
}

/** The NAS agent's queue: what waits for the night (or runs), each with ✕ to take it out; tap one for what it will do. */
@Composable
internal fun NightQueue(st: StudioViewModel) {
    val queue by st.nasQueue.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // Read again every 5 s while shown: a running job's step and characters move on (read once, it lagged behind
    // what ⏳ in the status panel showed, which reads every 3 s).
    LaunchedEffect(Unit) {
        st.syncNas()
        while (true) { kotlinx.coroutines.delay(5000); st.refreshQueue() }
    }
    SignText(
        if (queue.isEmpty()) "Queue on the NAS: empty." else "Queue on the NAS: ${count(queue.size, "job")}" +
            queue.count { it.status == "failed" }.let { n -> if (n > 0) " ($n failed: $SIGN_REFRESH tries one again)" else "" },
        style = MaterialTheme.typography.bodyMedium,
    )
    // Does tonight's work fit into the night (5.8.89)? From each job's own estimate.
    val fit = remember(queue) {
        val night = queue.filter { it.active && it.whenToRun == "night" }
        val left = night.mapNotNull { JobTime.left(ctx, it) }
        val set = Store(ctx).load()
        JobTime.fitSaid(left.sum(), left.size, night.size, JobTime.nightHours(set.nightFrom, set.nightTo))
    }
    fit?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if ("won't" in it) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) }
    var shown by remember { mutableStateOf<NasAgent.NasJob?>(null) }
    var out by remember { mutableStateOf<NasAgent.NasJob?>(null) }
    shown?.let { j -> NasJobDialog(queue.firstOrNull { it.id == j.id } ?: j) { shown = null } }
    for (j in queue) Row(verticalAlignment = Alignment.CenterVertically) {
        // Tap the entry: what it will do (which models, for what, the prompt).
        SignText(
            (if (j.status == "failed") "✗ " else if (j.whenToRun == "night") "🌙 " else "") + j.title +
                when (j.status) {
                    "running" -> " · running${j.progress.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""}"
                    "failed" -> " · failed: ${j.summary.take(120)}"
                    else -> ""
                },
            modifier = Modifier.weight(1f).clickable { shown = j }.padding(vertical = 6.dp),
            style = MaterialTheme.typography.bodySmall,
            color = if (j.status == "failed") MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color.Unspecified,
        )
        // A failed one: queued again as it was (now or tonight, as first sent).
        if (j.status == "failed") IconButton(onClick = {
            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    NasAgent.retryJob(NightShift.connectors(ctx), j.id)
                    ctx.getSharedPreferences("nas_failed", android.content.Context.MODE_PRIVATE).edit().remove(j.id).apply()
                } catch (e: Exception) {
                    ApiLog.add("Couldn't queue \"${j.title}\" again: ${e.message}", "Automate", isProblem = true)
                    st.note("Couldn't queue \"${j.title}\" again: ${e.message}") // on the page too (5.8.44: the log alone had it)
                }
                st.syncNas()
            }
        }, modifier = Modifier.hint("Send again")) { SignText(SIGN_REFRESH, color = MaterialTheme.colorScheme.primary) }
        // A night job waiting: run it now instead of tonight (agent 2.6.9).
        if (j.status == "queued" && j.whenToRun == "night") IconButton(onClick = {
            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    NasAgent.runJobNow(NightShift.connectors(ctx), j.id)
                    ApiLog.add("\"${j.title}\" runs now instead of tonight", "Automate")
                } catch (e: Exception) {
                    ApiLog.add("Couldn't run \"${j.title}\" now: ${e.message}" +
                        if ("404" in (e.message ?: "")) " (needs NAS agent 2.6.9)" else "", "Automate", isProblem = true)
                    st.note("Couldn't run \"${j.title}\" now: ${e.message}")
                }
                st.syncNas()
            }
        }, modifier = Modifier.hint("Run now")) { Icon(Icons.Filled.PlayArrow, contentDescription = "Run now", tint = MaterialTheme.colorScheme.primary) }
        // ⏩ Answer now (agent 2.9.5): a chat job writing right now ends with what it has, as done.
        // Not for a review (5.8.22): its rounds build on each other, and a round cut short spoils the verdict.
        if (j.status == "running" && j.kind == "chat" && !NightShift.isRecs(j.title) && NasAgent.featuresKnown(NightShift.connectors(ctx))?.contains("answer") == true) TextButton(onClick = {
            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    NasAgent.answerNow(NightShift.connectors(ctx), j.id)
                    ApiLog.add("\"${j.title}\": ⏩ ends with what it has written", "Automate")
                } catch (e: Exception) {
                    ApiLog.add("Couldn't end \"${j.title}\" now: ${e.message}", "Automate", isProblem = true)
                    st.note("Couldn't end \"${j.title}\" now: ${e.message}")
                }
                st.syncNas()
            }
        }) { BtnLabel("Answer now", symbol = "⏩", note = "End this job's writing: it finishes with what it has") }
        IconButton(onClick = { out = j }, modifier = Modifier.hint("Take it out")) { Icon(Icons.Filled.Close, contentDescription = "Take it out", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    // ✕ asks first: a job taken out by mistake (a night's quality test) can't be put back.
    out?.let { j ->
        fun takeOut() = scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val there = NasAgent.deleteJob(NightShift.connectors(ctx), j.id)
                // Said in words (5.8.30): the log only had the request, which read as if the app had done it by itself.
                ApiLog.add("\"${j.title}\": " + (if (!there) "was out of the NAS queue already" else if (j.status == "running") "stopped by you and taken out of the NAS queue, unfinished" else "taken out of the NAS queue by you"), "Automate")
                // Sent by Gaps: its gaps are open again (else they'd count as tried and never come back).
                st.tests.gapsUntry(j.id)
                // A Science job: its models aren't "at the NAS" any more (5.9.1).
                st.tests.scienceUntry(j.id)
            } catch (e: Exception) {
                ApiLog.add("Couldn't take \"${j.title}\" out of the NAS queue: ${e.message}", "Automate", isProblem = true)
                st.note("Couldn't take \"${j.title}\" out of the NAS queue: ${e.message}")
            }
            st.syncNas()
        }
        if (j.status == "running") StopAsk(
            "\"${j.title}\"",
            "It's running: it stops at once and is taken out of the queue, unfinished. Your models are loaded back afterwards.",
            onStop = { takeOut() }, onClose = { out = null }, stopText = "Stop and take out",
        ) else ConfirmDelete(
            "Take \"${j.title}\" out of the queue?",
            if (j.status == "failed") "It failed; taken out, it can't be tried again." else "It won't run" + (if (j.whenToRun == "night") " tonight" else "") + "; to run it later, send it again.",
            onDelete = { takeOut(); out = null }, onCancel = { out = null }, deleteText = "Take it out", cancelText = "Keep it",
        )
    }
}
