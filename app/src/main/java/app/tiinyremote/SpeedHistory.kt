package app.tiinyremote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.Locale

private fun n1(v: Double) = if (v.isNaN()) "—" else String.format(Locale.ROOT, "%.1f", v)
private fun pc(v: Double) = if (v.isNaN()) "—" else "${Math.round(v)}%"
private fun short(name: String) = name.substringAfterLast('/')

/**
 * Test → 📊 Statistics: tables you sort with the chips above them, the best value of each column marked 🏆; what the
 * columns mean below each table. Your chats first (measured without a test), then the speed tests per pair.
 */
@Composable
fun SpeedHistoryDialog(st: StudioViewModel, onClose: () -> Unit) {
    val all0 by st.tests.speedHistory.collectAsState()
    val chats0 by st.chatSpeeds.collectAsState()
    val installedOnly = remember { mutableStateOf(st.tests.statsInstalledOnly()) }
    val on = st.tests.installedMatcher(installedOnly.value)
    val all = all0.filter { on(it.big) && on(it.small) }
    val chats = chats0.filter { on(it.model) }
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.96f).widthIn(max = 720.dp),
        title = { StatsTitle("Speed statistics", st, installedOnly, onClose) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                val mine = ChatStats.of(chats)
                if (mine.isNotEmpty()) {
                    StatsTable(
                        "Your chats", mine,
                        listOf(
                            StatCol("Model", { short(it.model) }, cap = NAME_CAP),
                            StatCol("Alone t/s", { n1(it.alone) }, { it.alone }),
                            StatCol("Beside t/s", { n1(it.beside) }, { it.beside }),
                            StatCol("First word", { secs(it.firstWord) }, { it.firstWord }, higherBetter = false),
                            StatCol("Answer starts", { secs(it.answerStarts) }, { it.answerStarts }, higherBetter = false),
                            StatCol("Reused", { pc(it.reused) }, { it.reused }),
                            StatCol("By chat length", { it.bands.ifBlank { "—" } }),
                            StatCol("Answers", { it.answers.toString() }),
                        ),
                        listOf(
                            StatSort("Fastest", compareByDescending<ChatStats> { it.alone.real() ?: -1.0 }),
                            StatSort("Shortest wait", compareBy<ChatStats> { it.firstWord.real() ?: Double.MAX_VALUE }),
                        ), centre = true
                    )
                    Explain("The speeds come from chat answers of 50 tokens or more, the waits from every answer; the middle value is shown, so one odd answer doesn't count much. " +
                            "Alone / Beside: tokens per second with no other model writing, and beside another. First word: seconds until anything " +
                            "appears, thinking included; Answer starts: until the answer itself. Reused: how much of the chat the Tiiny kept from " +
                            "the answer before (its own count, chats of ${ChatWaits.REUSE_FROM}+ tokens); high is good. Qwen3.5, 3.6 and 3.8 keep a chat " +
                            "only from about 4,000 tokens on. By chat length: the first word's wait in short, medium and long chats; when long is " +
                            "much higher, a fresh chat is quicker.")
                    HorizontalDivider()
                }
                if (all.isEmpty()) {
                    Text("No speed tests yet. Run one in Test → Speed test.")
                    return@Column
                }
                val pairs = PairStats.of(all)
                StatsTable(
                    "Speed tests", pairs,
                    listOf(
                        StatCol("Main", { short(it.big) }, cap = NAME_CAP),
                        StatCol("Helper", { short(it.small) }, cap = NAME_CAP),
                        StatCol("Main t/s", { n1(it.bigRate) }, { it.bigRate }),
                        StatCol("Main code t/s", { n1(it.bigCode) }, { it.bigCode }),
                        StatCol("Main writes", { n1(it.bigDecode) + if (it.bigCodeDecode.isNaN()) "" else " / " + n1(it.bigCodeDecode) }, { it.bigDecode }),
                        StatCol("First word", { if (it.firstWait.isNaN()) "—" else n1(it.firstWait) + " s" }, { it.firstWait }, higherBetter = false),
                        StatCol("Draft gain", { if (it.draftGain.isNaN()) "—" else n1(it.draftGain) + "×" }, { it.draftGain }),
                        StatCol("Long prompt", { secs(it.longStart) }, { it.longStart }, higherBetter = false),
                        StatCol("Main reads", { reads(it.bigReads) }, { it.bigReads }),
                        StatCol("Helper reads", { reads(it.smallReads) }, { it.smallReads }),
                        StatCol("Helper t/s", { n1(it.smallRate) }, { it.smallRate }),
                        StatCol("Together", { pc(it.together) }, { it.together }),
                        StatCol("Helper ×2", { pc(it.helperTwice) }),
                        StatCol("Helper job", { secs(it.smallJob) }, { it.smallJob }, higherBetter = false),
                        StatCol("Main job", { secs(it.bigJob) }, { it.bigJob }, higherBetter = false),
                        StatCol("Condenses pages", { if (it.condenses) "yes" else "no" }),
                        StatCol("Tests", { it.tests.toString() + (if (it.outliers) "*" else "") + if (it.note.isNotBlank()) " ⚠" else "" }),
                    ),
                    listOf(
                        StatSort("Best together", compareByDescending<PairStats> { it.together.real() ?: -1e9 }),
                        StatSort("Fastest at code", compareByDescending<PairStats> { it.bigCode.real() ?: -1.0 }),
                        StatSort("Fastest main", compareByDescending<PairStats> { it.bigRate.real() ?: -1.0 }),
                        StatSort("Fastest reader", compareByDescending<PairStats> { it.bigReads.real() ?: -1.0 }),
                        StatSort("Newest", compareByDescending<PairStats> { it.last }),
                        StatSort("Quickest helper", compareBy<PairStats> { it.smallJob.real() ?: Double.MAX_VALUE }.thenByDescending { it.smallRate.real() ?: -1.0 }),
                    ), centre = true
                )
                // The last three tests one by one (5.8.30), as in Quality and Decision: the table above is averages, so a
                // new test only moved its pair's numbers and looked as if it were missing.
                StatsTable(
                    "Last three tests", lastSpeed(all),
                    listOf(
                        StatCol<SpeedRecord>("When", { speedWhen(it.at, SCREEN) }),
                        StatCol("Main", { short(it.big) }, cap = NAME_CAP),
                        StatCol("Helper", { short(it.small) }, cap = NAME_CAP),
                        StatCol("Main t/s", { n1(it.bigRate) }),
                        StatCol("Helper t/s", { n1(it.smallRate) }),
                        StatCol("Together", { pc(it.bothGain) }),
                        StatCol("Took", { TestTime.took(it.took) }),
                        StatCol("Where", { if (it.by == "nas") "NAS" else "Phone" }),
                    ),
                    listOf(StatSort("Newest", compareByDescending<SpeedRecord> { it.at })),
                )
                MarksKey(
                    "🏆" to "the best of a column", "—" to "not measured", "*" to "outliers were left out",
                    "⚠" to "an NPU fault or a hot Tiiny (80 °C or more) during a test: its numbers may be low",
                )
                Explain("Each pair over all its tests (averages): a new test of a pair moves its numbers and adds one to Tests; sort by Newest to see the pair tested last on top. Last three tests: the latest tests one by one (a test on the NAS: when it finished there). Main t/s / Helper t/s: tokens per second, each alone, writing a story. " +
                        "Main code t/s: the main model writing code; with the Tiiny's speculative decoding it can be much faster than prose " +
                        "(the draft's guesses are accepted far more often), so it's the speed for Code. Main writes: the main model's own figure " +
                        "for writing alone (prose / code), without the wait for the first word, where the Tiiny reports it. " +
                        "First word: how long a 300-token answer waits before the first word (reading the prompt, the Tiiny's start); " +
                        "the time measured less the model's own writing time. Draft gain: code against prose by the model's own figures, " +
                        "how much the speculative decoding's guesses pay off for code (1.0×: the main model has no draft, as models without \"-Turbo\"). " +
                        "Long prompt: the main model's wait for the first word after a long text it reads for the first time (the repeated-start check's text). " +
                        "Main reads / Helper reads: that text's characters over that wait, in thousands a second; what a long document costs before the answer begins. Together: how much sooner " +
                        "both finished at once than one after the other. Helper ×2: the same for the helper twice (usually 0%: the Tiiny takes one " +
                        "model's requests in turn). Helper job / Main job: seconds until each condenses the same chat, as the app asks (with any " +
                        "thinking): the real wait for a side job. Condenses pages: yes when the helper writes at least 25% faster than the main " +
                        "model, so it also condenses web pages for the chat." +
                        pairs.firstOrNull { it.note.isNotBlank() }?.let { " Latest: ${it.note}." }.orEmpty())
            }
        },
        confirmButton = {
            StatsActions("Speed statistics", { speedText(all, chats) }, all.isNotEmpty() || chats.isNotEmpty(), { st.tests.clearSpeedHistory() })
        },
    )
}

private fun secs(v: Double) = if (v.isNaN()) "—" else "${n1(v)} s"

/** Reading speed for a table cell: thousands of characters a second ("1.6k/s"). */
private fun reads(v: Double) = if (v.isNaN()) "—" else "${n1(v / 1000)}k/s"

/**
 * The same two at the foot of every statistics window: Share (as text) and Clear history (asks first: red, tap
 * again). The window's ✕ is in its title.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun StatsActions(title: String, text: () -> String, canClear: Boolean, onClear: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
        if (canClear) DangerButton("Clear history", onClick = onClear, twice = true, note = "Delete these kept results; tap twice")
        TextButton(onClick = {
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                .putExtra(android.content.Intent.EXTRA_SUBJECT, "Tiiny Remote: $title")
                .putExtra(android.content.Intent.EXTRA_TEXT, "Tiiny Remote: $title\n\n" + text())
            ctx.startActivity(android.content.Intent.createChooser(send, title).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }) { BtnLabel("Share", androidx.compose.material.icons.Icons.Filled.Share, note = "Send this table as text to another app") }
    }
}

/** The speed statistics as text, to share: the same as the tables (your chats, then each pair over its tests). */
internal fun speedText(all: List<SpeedRecord>, chats: List<StudioViewModel.ChatSpeed>): String = buildString {
    fun t(v: Double) = if (v.isNaN()) "—" else SpeedMath.f(v)
    fun p(v: Double) = if (v.isNaN()) "—" else "${Math.round(v)}%"
    val mine = ChatStats.of(chats)
    if (mine.isNotEmpty()) {
        append("Your chats (model: alone t/s, beside t/s, first word s, answer starts s, reused, answers; by chat length where known)\n")
        for (c in mine.sortedByDescending { it.alone.real() ?: -1.0 }) append(c.model).append(": ")
            .append(t(c.alone)).append(", ").append(t(c.beside)).append(", ").append(t(c.firstWord)).append(", ")
            .append(t(c.answerStarts)).append(", ").append(p(c.reused)).append(", ").append(c.answers).append(if (c.bands.isBlank()) "" else "; ${c.bands}").append('\n')
        append('\n')
    }
    append("Speed tests (main + helper: main t/s, main code t/s, main writes (own figure), first word s, draft gain, helper t/s, together, helper ×2, helper job s, main job s, condenses pages, tests; long prompt: main's first word s, main reads, helper reads)\n")
    for (r in PairStats.of(all).sortedByDescending { it.together.real() ?: -1e9 }) append(r.big).append(" + ").append(r.small).append(": ")
        .append(t(r.bigRate)).append(", ").append(t(r.bigCode)).append(", ").append(t(r.bigDecode)).append(", ")
        .append(t(r.firstWait)).append(", ").append(if (r.draftGain.isNaN()) "—" else t(r.draftGain) + "×").append(", ").append(t(r.smallRate)).append(", ").append(p(r.together)).append(", ").append(p(r.helperTwice)).append(", ")
        .append(t(r.smallJob)).append(", ").append(t(r.bigJob)).append(", ").append(if (r.condenses) "yes" else "no").append(", ")
        .append(r.tests).append(if (r.note.isNotBlank()) " · ⚠ ${r.note}" else "")
        .append(if (r.longStart.isNaN()) "" else "; long prompt: ${t(r.longStart)}, ${SpeedMath.readsText(r.bigReads)}, ${SpeedMath.readsText(r.smallReads)}").append('\n')
    if (all.isEmpty()) append("(none yet)\n")
    else {
        append("\nLast three tests (when: main + helper: main t/s, helper t/s, together, where)\n")
        for (r in lastSpeed(all)) append(speedWhen(r.at)).append(": ").append(r.big).append(" + ").append(r.small).append(": ")
            .append(t(r.bigRate)).append(", ").append(t(r.smallRate)).append(", ").append(p(r.bothGain)).append(", ")
            .append(if (r.by == "nas") "NAS" else "phone").append('\n')
    }
}

/** The tests of the last [runs] times a speed test was kept (a test of several pairs on the NAS is one), newest first. */
internal fun lastSpeed(all: List<SpeedRecord>, runs: Int = 3): List<SpeedRecord> {
    val keep = all.map { it.at }.distinct().sortedDescending().take(runs).toSet()
    return all.filter { it.at in keep }.sortedByDescending { it.at }
}

/** [locale]: the phone's for the table on screen; English for the shared text. */
private fun speedWhen(at: Long, locale: java.util.Locale = java.util.Locale.ENGLISH): String =
    java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("d MMM HH:mm", locale))

/** Settings → In the background → Load ahead → 📊 Statistics: which model it expects when. */
@Composable
fun LoadAheadDialog(onClose: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val learned = remember { LoadAheadMath.describe(LoadAhead.slots(ctx)) }
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        title = { ClosableTitle(onClose) { Text("Load ahead statistics") } },
        confirmButton = {
            StatsActions("Load ahead statistics", { learned.ifEmpty { listOf("Nothing learnt yet.") }.joinToString("\n") }, learned.isNotEmpty(), {
                LoadAhead.clear(ctx)
                onClose()
            })
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                Text("What it has learnt", style = MaterialTheme.typography.titleMedium)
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


/** Statistics' title with the "Installed on Tiiny" switch beside it (one setting for Speed and Quality statistics). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun StatsTitle(title: String, st: StudioViewModel, installedOnly: androidx.compose.runtime.MutableState<Boolean>, onClose: () -> Unit) {
    ClosableTitle(onClose) {
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Space.gap),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(title, modifier = Modifier.align(androidx.compose.ui.Alignment.CenterVertically))
            androidx.compose.material3.FilterChip(
                selected = installedOnly.value,
                onClick = { installedOnly.value = !installedOnly.value; st.tests.setStatsInstalledOnly(installedOnly.value) },
                label = { Text("Installed on Tiiny") }, modifier = Modifier.hint("Only models installed on your Tiiny now")
            )
        }
    }
}

/** Statistics show only models installed on the Tiiny (ranks counted among them); the others stay stored. */
internal fun Tests.statsInstalledOnly(): Boolean = prefs.getBoolean("stats_installed", false)

internal fun Tests.setStatsInstalledOnly(on: Boolean) = prefs.edit().putBoolean("stats_installed", on).apply()

/** Whether a result's model name is shown: always, or [only] when it's installed (by test name, name or id). */
internal fun Tests.installedMatcher(only: Boolean): (String) -> Boolean {
    if (!only) return { true }
    val keys = (installedModels + knownModels).flatMap { listOf(it.testKey, it.name, it.id, it.id.substringAfterLast('/')) }.filter { it.isNotBlank() }.toSet()
    return { n -> n in keys || n.substringAfterLast('/') in keys }
}
