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
    val all by st.tests.speedHistory.collectAsState()
    val chats by st.chatSpeeds.collectAsState()
    ScaledAlertDialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.96f).widthIn(max = 720.dp),
        title = { ClosableTitle(onClose) { Text("Speed statistics") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val mine = ChatStats.of(chats)
                if (mine.isNotEmpty()) {
                    StatsTable(
                        "Your chats", mine,
                        listOf(
                            StatCol("Model", 150.dp, { short(it.model) }),
                            StatCol("Alone t/s", 66.dp, { n1(it.alone) }, { it.alone }),
                            StatCol("Beside t/s", 70.dp, { n1(it.beside) }, { it.beside }),
                            StatCol("First word", 72.dp, { secs(it.firstWord) }, { it.firstWord }, higherBetter = false),
                            StatCol("Answer starts", 92.dp, { secs(it.answerStarts) }, { it.answerStarts }, higherBetter = false),
                            StatCol("Reused", 60.dp, { pc(it.reused) }, { it.reused }),
                            StatCol("By chat length", 190.dp, { it.bands.ifBlank { "—" } }),
                            StatCol("Answers", 58.dp, { it.answers.toString() }),
                        ),
                        listOf(
                            StatSort("Fastest", compareByDescending<ChatStats> { it.alone.real() ?: -1.0 }),
                            StatSort("Shortest wait", compareBy<ChatStats> { it.firstWord.real() ?: Double.MAX_VALUE }),
                        ),
                    )
                    Text(
                        "Every chat answer of 50 tokens or more is measured; the middle value is shown, so one odd answer doesn't count much. " +
                            "Alone / Beside: tokens per second with no other model writing, and beside another. First word: seconds until anything " +
                            "appears, thinking included; Answer starts: until the answer itself. Reused: how much of the chat the Tiiny kept from " +
                            "the answer before (its own count, chats of ${ChatWaits.REUSE_FROM}+ tokens); high is good. Qwen3.5, 3.6 and 3.8 keep a chat " +
                            "only from about 4,000 tokens on. By chat length: the first word's wait in short, medium and long chats; when long is " +
                            "much higher, a fresh chat is quicker.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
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
                        StatCol("Main", 150.dp, { short(it.big) }),
                        StatCol("Helper", 150.dp, { short(it.small) }),
                        StatCol("Main t/s", 66.dp, { n1(it.bigRate) }, { it.bigRate }),
                        StatCol("Main code t/s", 92.dp, { n1(it.bigCode) }, { it.bigCode }),
                        StatCol("Main writes", 80.dp, { n1(it.bigDecode) + if (it.bigCodeDecode.isNaN()) "" else " / " + n1(it.bigCodeDecode) }, { it.bigDecode }),
                        StatCol("First word", 72.dp, { if (it.firstWait.isNaN()) "—" else n1(it.firstWait) + " s" }, { it.firstWait }),
                        StatCol("Draft gain", 72.dp, { if (it.draftGain.isNaN()) "—" else n1(it.draftGain) + "×" }, { it.draftGain }),
                        StatCol("Helper t/s", 72.dp, { n1(it.smallRate) }, { it.smallRate }),
                        StatCol("Together", 70.dp, { pc(it.together) }, { it.together }),
                        StatCol("Helper ×2", 70.dp, { pc(it.helperTwice) }),
                        StatCol("Helper job", 76.dp, { secs(it.smallJob) }, { it.smallJob }, higherBetter = false),
                        StatCol("Main job", 68.dp, { secs(it.bigJob) }, { it.bigJob }, higherBetter = false),
                        StatCol("Condenses pages", 110.dp, { if (it.condenses) "yes" else "no" }),
                        StatCol("Tests", 50.dp, { it.tests.toString() + (if (it.outliers) "*" else "") + if (it.note.isNotBlank()) " ⚠" else "" }),
                    ),
                    listOf(
                        StatSort("Best together", compareByDescending<PairStats> { it.together.real() ?: -1e9 }),
                        StatSort("Fastest main", compareByDescending<PairStats> { it.bigRate.real() ?: -1.0 }),
                        StatSort("Fastest at code", compareByDescending<PairStats> { it.bigCode.real() ?: -1.0 }),
                        StatSort("Quickest helper", compareBy<PairStats> { it.smallJob.real() ?: Double.MAX_VALUE }.thenByDescending { it.smallRate.real() ?: -1.0 }),
                    ),
                )
                Text(
                    "Each pair over all its tests (averages). Main t/s / Helper t/s: tokens per second, each alone, writing a story. " +
                        "Main code t/s: the main model writing code; with the Tiiny's speculative decoding it can be much faster than prose " +
                        "(the draft's guesses are accepted far more often), so it's the speed for Code. Main writes: the main model's own figure " +
                        "for writing alone (prose / code), without the wait for the first word, where the Tiiny reports it. " +
                        "First word: how long a 300-token answer waits before the first word (reading the prompt, the Tiiny's start); " +
                        "the time measured less the model's own writing time. Draft gain: code against prose by the model's own figures, " +
                        "how much the speculative decoding's guesses pay off for code. Together: how much sooner " +
                        "both finished at once than one after the other. Helper ×2: the same for the helper twice (usually 0%: the Tiiny takes one " +
                        "model's requests in turn). Helper job / Main job: seconds until each condenses the same chat, as the app asks (with any " +
                        "thinking): the real wait for a side job. Condenses pages: yes when the helper writes at least 25% faster than the main " +
                        "model, so it also condenses web pages for the chat. 🏆 the best of a column. * outliers were left out. ⚠ an NPU fault or " +
                        "a hot Tiiny (80 °C or more) during a test: its numbers may be low." +
                        pairs.firstOrNull { it.note.isNotBlank() }?.let { " Latest: ${it.note}." }.orEmpty(),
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

private fun secs(v: Double) = if (v.isNaN()) "—" else "${n1(v)} s"

/**
 * The same three at the foot of every statistics window: Share (as text), Clear history (asks first: red, tap
 * again) and Close.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun StatsActions(title: String, text: () -> String, canClear: Boolean, onClear: () -> Unit, onClose: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
        TextButton(onClick = {
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                .putExtra(android.content.Intent.EXTRA_SUBJECT, "Tiiny Remote: $title")
                .putExtra(android.content.Intent.EXTRA_TEXT, "Tiiny Remote: $title\n\n" + text())
            ctx.startActivity(android.content.Intent.createChooser(send, title).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }) { BtnLabel("Share", androidx.compose.material.icons.Icons.Filled.Share) }
        if (canClear) DangerButton("Clear history", onClick = onClear, twice = true)
        TextButton(onClick = onClose) { BtnLabel("Close", androidx.compose.material.icons.Icons.Filled.Close) }
    }
}

/** The speed statistics as text, to share: the same as the tables (your chats, then each pair over its tests). */
internal fun speedText(all: List<SpeedRecord>, chats: List<StudioViewModel.ChatSpeed>): String = buildString {
    fun t(v: Double) = if (v.isNaN()) "—" else SpeedMath.f(v)
    fun p(v: Double) = if (v.isNaN()) "—" else "${Math.round(v)}%"
    val mine = ChatStats.of(chats)
    if (mine.isNotEmpty()) {
        append("Your chats (model: alone t/s, beside t/s, first word s, answer starts s, reused, answers)\n")
        for (c in mine.sortedByDescending { it.alone.real() ?: -1.0 }) append(c.model).append(": ")
            .append(t(c.alone)).append(", ").append(t(c.beside)).append(", ").append(t(c.firstWord)).append(", ")
            .append(t(c.answerStarts)).append(", ").append(p(c.reused)).append(", ").append(c.answers).append('\n')
        append('\n')
    }
    append("Speed tests (main + helper: main t/s, main code t/s, main writes (own figure), first word s, draft gain, helper t/s, together, helper job s, main job s, condenses pages, tests)\n")
    for (r in PairStats.of(all).sortedByDescending { it.together.real() ?: -1e9 }) append(r.big).append(" + ").append(r.small).append(": ")
        .append(t(r.bigRate)).append(", ").append(t(r.bigCode)).append(", ").append(t(r.bigDecode)).append(", ")
        .append(t(r.firstWait)).append(", ").append(if (r.draftGain.isNaN()) "—" else t(r.draftGain) + "×").append(", ").append(t(r.smallRate)).append(", ").append(p(r.together)).append(", ")
        .append(t(r.smallJob)).append(", ").append(t(r.bigJob)).append(", ").append(if (r.condenses) "yes" else "no").append(", ")
        .append(r.tests).append(if (r.note.isNotBlank()) " · ⚠ ${r.note}" else "").append('\n')
    if (all.isEmpty()) append("(none yet)\n")
}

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
