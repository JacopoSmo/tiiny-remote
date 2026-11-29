package app.tiinyremote

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val day = DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.ENGLISH)
private fun n1(v: Double) = if (v.isNaN()) "—" else String.format(Locale.ROOT, "%.1f", v)
private fun pc(v: Double) = if (v.isNaN()) "—" else "${Math.round(v)}%"
private fun short(name: String) = name.substringAfterLast('/')
private fun median(l: List<Double>) = l.sorted().let { s -> if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2 }

/** Test → 📊 Statistics: every speed test in a table, the best pairs, and each model's speed over all tests. */
@Composable
fun SpeedHistoryDialog(st: StudioViewModel, onClose: () -> Unit) {
    val all by st.tests.speedHistory.collectAsState()
    val chats by st.chatSpeeds.collectAsState()
    var sort by remember { mutableStateOf("new") }
    var confirmClear by remember { mutableStateOf(false) }
    val rows = when (sort) {
        "pair" -> all.sortedByDescending { it.bothGain }
        "speed" -> all.sortedByDescending { it.bigRate }
        else -> all
    }
    ScaledAlertDialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.96f).widthIn(max = 720.dp),
        title = { ClosableTitle(onClose) { Text("Speed statistics") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Measured in normal chats, no test needed: alone, and beside another model writing.
                val rated = chats.filter { !it.rate.isNaN() }
                if (rated.isNotEmpty()) {
                    Text("From your chats (tokens per second)", style = MaterialTheme.typography.titleMedium)
                    for ((m, l) in rated.groupBy { it.model }.entries.sortedByDescending { (_, l) -> l.map { it.rate }.average() }) {
                        val alone = l.filter { it.alone }.map { it.rate }
                        val beside = l.filter { !it.alone }.map { it.rate }
                        Text(
                            "${short(m)}: " + listOfNotNull(
                                alone.takeIf { it.isNotEmpty() }?.let { "${n1(median(it))} alone (${it.size})" },
                                beside.takeIf { it.isNotEmpty() }?.let { "${n1(median(it))} beside another model (${it.size})" },
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Text(
                        "Every chat answer of 50 tokens or more is measured (the middle value is shown, so one odd answer " +
                            "doesn't count much). Thinking counts as writing.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    HorizontalDivider()
                }
                // The wait before an answer, as you feel it: until anything appears, and until the answer itself.
                val waited = chats.filter { it.wait > 0 }
                if (waited.isNotEmpty()) {
                    Text("Waiting in your chats (seconds, middle value)", style = MaterialTheme.typography.titleMedium)
                    for ((m, l) in waited.groupBy { it.model }.entries.sortedBy { (_, l) -> median(l.map { it.wait }) }) {
                        val answers = l.filter { it.answerWait > 0 }.map { it.answerWait }
                        Text(
                            "${short(m)}: first word ${n1(median(l.map { it.wait }))} s" +
                                (answers.takeIf { it.isNotEmpty() }?.let { " · answer starts ${n1(median(it))} s" } ?: "") + " (${l.size})",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        // Measured, not guessed: how much of the chat the Tiiny reused (it says so in every answer).
                        ChatWaits.reuse(l.map { it.prompt to it.cached })?.let { (pc, n) ->
                            Text(
                                "Reused from before: ${Math.round(pc)}% of the chat ($n answer${if (n != 1) "s" else ""} in chats of ${ChatWaits.REUSE_FROM}+ tokens)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        // How the wait grows with the chat: short, medium and long chats (what was sent).
                        val bands = ChatWaits.bands(l.map { it.chars to it.wait })
                        if (bands.size > 1) Text(
                            bands.joinToString(" · ") { (label, secs, n) -> "$label: ${n1(secs)} s ($n)" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        "First word: until anything appears, thinking included. Answer starts: until the answer itself, after any thinking. " +
                            "Long chats wait longer when the Tiiny reads everything again. Reused: how much of the chat it kept from the answer before (its own count); " +
                            "high is good. Qwen3.5, 3.6 and 3.8 keep a chat only from about 4,000 tokens on. When the long-chat wait is much higher, a fresh chat is quicker.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    HorizontalDivider()
                }
                if (all.isEmpty()) {
                    Text("No speed tests yet. Run one in Test → Speed test.")
                    return@Column
                }
                // Best pairs: averaged over all their tests.
                Text("Pairs, best first", style = MaterialTheme.typography.titleMedium)
                val pairs = all.groupBy { it.big to it.small }.map { (k, l) ->
                    Triple(k, l.map { it.bothGain }.filter { !it.isNaN() }.average(), l.size)
                }.sortedByDescending { it.second }
                for ((k, gain, count) in pairs) {
                    val pagesToo = all.firstOrNull { it.big == k.first && it.small == k.second }?.let { it.smallRate >= it.bigRate * 1.25 } == true
                    val jobs = all.filter { it.big == k.first && it.small == k.second && !it.smallJob.isNaN() }
                    Text(
                        "${short(k.first)} + ${short(k.second)}: ${pc(gain)} sooner together · $count test${if (count == 1) "" else "s"}" +
                            (if (jobs.isNotEmpty()) " · helper job ${n1(jobs.map { it.smallJob }.average())} s (main ${n1(jobs.map { it.bigJob }.average())} s)" else "") +
                            if (pagesToo) " · helper condenses pages" else "",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                // The helper job: seconds until a condensed chat is done, as the app asks for it (thinking included).
                val jobTimes = (all.map { it.small to it.smallJob } + all.map { it.big to it.bigJob })
                    .filter { !it.second.isNaN() }
                    .groupBy({ it.first }, { it.second })
                    .map { (m, l) -> Triple(m, l.average(), l.size) }
                    .sortedBy { it.second }
                if (jobTimes.isNotEmpty()) {
                    Text("Helper job, quickest first (seconds to condense a chat)", style = MaterialTheme.typography.titleMedium)
                    for ((m, secs, count) in jobTimes) {
                        Text("${short(m)}: ${n1(secs)} s · $count measurement${if (count == 1) "" else "s"}", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                // Each model's speed alone, whichever role it had.
                Text("Models, fastest first (alone, tokens per second)", style = MaterialTheme.typography.titleMedium)
                val speeds = (all.map { it.big to it.bigRate } + all.map { it.small to it.smallRate })
                    .filter { !it.second.isNaN() }
                    .groupBy({ it.first }, { it.second })
                    .map { (m, l) -> Triple(m, l.average(), l.size) }
                    .sortedByDescending { it.second }
                for ((m, rate, count) in speeds) {
                    Text("${short(m)}: ${n1(rate)} tok/s · $count measurement${if (count == 1) "" else "s"}", style = MaterialTheme.typography.bodyMedium)
                }
                HorizontalDivider()
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("All tests:", style = MaterialTheme.typography.titleMedium)
                    FilterChip(selected = sort == "new", onClick = { sort = "new" }, label = { Text("Newest") })
                    FilterChip(selected = sort == "pair", onClick = { sort = "pair" }, label = { Text("Best together") })
                    FilterChip(selected = sort == "speed", onClick = { sort = "speed" }, label = { Text("Fastest main") })
                }
                // The table scrolls sideways on narrow screens.
                Column(Modifier.horizontalScroll(rememberScrollState())) {
                    val cols = listOf("When" to 92.dp, "Main" to 150.dp, "Helper" to 150.dp, "Main t/s" to 64.dp, "Helper t/s" to 72.dp,
                        "Together" to 70.dp, "Helper ×2" to 70.dp, "Helper job" to 72.dp, "Main job" to 64.dp, "Runs" to 44.dp)
                    Row { for ((h, w) in cols) Cell(h, w, bold = true) }
                    HorizontalDivider()
                    for (r in rows) Row {
                        Cell(day.format(Instant.ofEpochMilli(r.at).atZone(ZoneId.systemDefault())), cols[0].second)
                        Cell(short(r.big), cols[1].second)
                        Cell(short(r.small), cols[2].second)
                        Cell(n1(r.bigRate), cols[3].second)
                        Cell(n1(r.smallRate), cols[4].second)
                        Cell(pc(r.bothGain), cols[5].second)
                        Cell(pc(r.helperGain), cols[6].second)
                        Cell(if (r.smallJob.isNaN()) "—" else "${n1(r.smallJob)} s", cols[7].second)
                        Cell(if (r.bigJob.isNaN()) "—" else "${n1(r.bigJob)} s", cols[8].second)
                        Cell(r.runs.toString() + (if (r.outliers > 0) "*" else "") + if (r.note.isNotBlank()) " ⚠" else "", cols[9].second)
                    }
                }
                Text(
                    "Together: how much sooner both models finished at once than one after the other. Helper ×2: the same for " +
                        "the helper twice (usually 0%: the Tiiny takes one model's requests in turn). Helper job / Main job: seconds until " +
                        "each condenses the same chat, as the app asks (with any thinking): the real wait for a side job. * outliers were left out. " +
                        "⚠ an NPU fault or a hot Tiiny (80 °C or more) during the test: its numbers may be low." +
                        rows.firstOrNull { it.note.isNotBlank() }?.let { " Latest: ${it.note}." }.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            StatsActions("Speed statistics", { speedText(all, chats) }, all.isNotEmpty() || chats.isNotEmpty(), { st.tests.clearSpeedHistory() }, onClose)
        },
    )
}

/**
 * The same three at the foot of every statistics window: Share (as text), Clear history (asks first: red, tap
 * again) and Close.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun StatsActions(title: String, text: () -> String, canClear: Boolean, onClear: () -> Unit, onClose: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(confirm) { if (confirm) { kotlinx.coroutines.delay(4000); confirm = false } }
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
        TextButton(onClick = {
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                .putExtra(android.content.Intent.EXTRA_SUBJECT, "Tiiny Remote: $title")
                .putExtra(android.content.Intent.EXTRA_TEXT, "Tiiny Remote: $title\n\n" + text())
            ctx.startActivity(android.content.Intent.createChooser(send, title).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }) { BtnLabel("Share", androidx.compose.material.icons.Icons.Filled.Share) }
        if (canClear) TextButton(onClick = { if (confirm) { confirm = false; onClear() } else confirm = true }) {
            if (confirm) Text("Really clear?", color = MaterialTheme.colorScheme.error)
            else BtnLabel("Clear history", androidx.compose.material.icons.Icons.Filled.Delete)
        }
        TextButton(onClick = onClose) { BtnLabel("Close", androidx.compose.material.icons.Icons.Filled.Close) }
    }
}

/** The speed statistics as text, to share: every test, then the speeds measured in chats. */
internal fun speedText(all: List<SpeedRecord>, chats: List<StudioViewModel.ChatSpeed>): String = buildString {
    val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMM HH:mm", java.util.Locale.ENGLISH)
    fun t(v: Double) = if (v.isNaN()) "—" else SpeedMath.f(v)
    append("Every test (main + helper: main t/s, helper t/s, together, helper job s, main job s)\n")
    for (r in all) {
        append(java.time.Instant.ofEpochMilli(r.at).atZone(java.time.ZoneId.systemDefault()).format(fmt))
            .append("  ").append(r.big).append(" + ").append(r.small).append(": ")
            .append(t(r.bigRate)).append(", ").append(t(r.smallRate)).append(", ")
            .append(if (r.bothGain.isNaN()) "—" else "${Math.round(r.bothGain)}%").append(", ")
            .append(t(r.smallJob)).append(", ").append(t(r.bigJob))
            .append(" · ${r.runs} run${if (r.runs != 1) "s" else ""}")
            .append(if (r.by == "nas") " · on the NAS" else "")
            .append(if (r.note.isNotBlank()) " · ⚠ ${r.note}" else "").append('\n')
    }
    if (all.isEmpty()) append("(none yet)\n")
    val rated = chats.filter { !it.rate.isNaN() }.groupBy { it.model }
    if (rated.isNotEmpty()) {
        append("\nIn your chats (tokens per second, median)\n")
        for ((m, l) in rated) append(m).append(": ").append(SpeedMath.f(SpeedMath.median(l.map { it.rate }))).append(" · ${l.size} answers\n")
    }
}

@Composable
private fun Cell(text: String, width: Dp, bold: Boolean = false) = Text(
    text,
    modifier = Modifier.width(width).padding(vertical = 3.dp, horizontal = 2.dp),
    style = MaterialTheme.typography.bodySmall,
    fontWeight = if (bold) FontWeight.Bold else null,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
)

/** Settings → In the background → Load ahead → 📊 Statistics: which model it expects when. */
@Composable
fun LoadAheadDialog(onClose: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val learned = remember { LoadAheadMath.describe(LoadAhead.slots(ctx)) }
    ScaledAlertDialog(
        onDismissRequest = onClose,
        title = { ClosableTitle(onClose) { Text("Load ahead statistics") } },
        confirmButton = {
            StatsActions("Load ahead statistics", { learned.ifEmpty { listOf("Nothing learned yet.") }.joinToString("\n") }, learned.isNotEmpty(), {
                LoadAhead.clear(ctx)
                onClose()
            }, onClose)
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("What it has learned", style = MaterialTheme.typography.titleMedium)
                if (learned.isEmpty()) Text(
                    "Nothing yet: a model counts for a weekday and hour once you've used it then on two different days in the last four weeks.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                for (line in learned) Text(line, style = MaterialTheme.typography.bodyMedium)
            }
        },
    )
}
