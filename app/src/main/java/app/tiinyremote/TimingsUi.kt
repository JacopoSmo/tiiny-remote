package app.tiinyremote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** One kept series of [Timings] as a row: the model, the kind of work, its spread and its newest figure. */
internal class TimingRow(val work: String, val model: String, val spread: Timings.Spread, val newest: Double) {
    /** The kind of work in words. */
    val what: String get() = TIMING_WORK[work] ?: work

    /** A figure of this row as shown: seconds, tokens a second for a chat, times the rule of thumb for a making tool. */
    fun shown(v: Double): String = timingShown(work, v)
}

internal val TIMING_WORK = mapOf("chat" to "Chat answer", "image" to "Image", "load" to "Loading", "ocr" to "Reading (OCR)")

/** A figure of [work] as shown: "25 s", "21.4 tok/s" (a chat's seconds per token turned round), "×2.6" (times the rule of thumb). */
internal fun timingShown(work: String, v: Double): String = when {
    !v.isFinite() || v <= 0 -> "—"
    work == "chat" -> SpeedMath.f(1.0 / v) + " tok/s"
    work == "load" || work == "ocr" -> "${Math.round(v)} s"
    else -> "×" + String.format(java.util.Locale.ROOT, "%.2f", v)
}

internal fun timingRows(all: Map<Pair<String, String>, List<Double>>): List<TimingRow> = all.mapNotNull { (k, v) ->
    Timings.spread(v)?.let { TimingRow(k.first, k.second, it, v.first()) }
}.sortedWith(compareBy<TimingRow> { it.model.substringAfterLast('/').lowercase() }.thenBy { it.what })

/** Tests → Timings: what is kept, and the table. */
@Composable
internal fun TimingsSection(st: StudioViewModel) {
    var stats by remember { mutableStateOf(false) }
    Explain("How long things take on your Tiiny, per model: loading, reading, chat answers and images, the newest ${Timings.KEEP} successful " +
        "runs each. The estimates on the pages rest on them, among models of the same NPU share the one quickest to load again " +
        "makes room first, and a run that takes clearly longer than a model's usual is noted in the log.")
    Explain("When a model was updated, its figures here start afresh: the old version's times say nothing about the new one.")
    TextButton(onClick = { stats = true }) { BtnLabel("Statistics", symbol = "📊", note = "Every kept series: runs, middle and quartiles") }
    if (stats) TimingsDialog(st) { stats = false }
}

@Composable
internal fun TimingsDialog(st: StudioViewModel, onClose: () -> Unit) {
    var cleared by remember { mutableStateOf(0) }
    val installedOnly = remember { mutableStateOf(st.tests.statsInstalledOnly()) }
    val ids = st.tests.knownIds()
    val rows = remember(cleared, installedOnly.value) { timingRows(Timings.all()).filter { !installedOnly.value || it.model in ids } }
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.96f).widthIn(max = 720.dp),
        title = { StatsTitle("Timings", st, installedOnly, onClose) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                if (rows.isEmpty()) Text("Nothing measured yet: the figures come as you load models, chat, read and make images.", style = MaterialTheme.typography.bodyMedium)
                else StatsTable(
                    "By model and kind of work", rows,
                    listOf(
                        StatCol<TimingRow>("Model", { it.model.substringAfterLast('/') }, cap = NAME_CAP),
                        StatCol("Work", { it.what }),
                        StatCol("Runs", { "${it.spread.n}" }),
                        StatCol("Middle", { it.shown(it.spread.median) }),
                        StatCol("Lower quartile", { it.shown(it.spread.q1) }),
                        StatCol("Upper quartile", { it.shown(it.spread.q3) }),
                        StatCol("Newest", { it.shown(it.newest) }),
                    ),
                    listOf(StatSort("Model", compareBy<TimingRow> { it.model.substringAfterLast('/').lowercase() }.thenBy { it.what })),
                )
                MarksKey("—" to "not measured", "tok/s" to "tokens a second", "×" to "times the page's rule of thumb")
                Explain("Middle: half the runs were quicker, half slower. Quartiles: a quarter of the runs lie below the lower one, a " +
                    "quarter above the upper one. A chat answer's quartiles are of its seconds per token, so the lower one is the " +
                    "faster speed. An image counts as times the page's rule of thumb, so one figure serves every size.")
                Explain("A slow run: with ${Timings.MIN_RUNS} to ${Timings.SPREAD_RUNS - 1} runs, more than ${Timings.FEW_FACTOR} times the middle. " +
                    "From ${Timings.SPREAD_RUNS} runs: above the upper quartile by ${Timings.FENCE} times the distance between the quartiles, and at " +
                    "least ${Math.round((Timings.LEAST_FACTOR - 1) * 100)}% over the middle. A load must also be ${Math.round(Timings.LOAD_LEAST_S)} s over its middle. A slow run is noted in the log and stays out of " +
                    "these figures; ${Timings.NEW_USUAL} in a row become the new usual.")
            }
        },
        confirmButton = {
            StatsActions("Timings", {
                rows.joinToString("\n") { "${it.model.substringAfterLast('/')}, ${it.what}: ${count(it.spread.n, "run")}, middle ${it.shown(it.spread.median)}, quartiles ${it.shown(it.spread.q1)} and ${it.shown(it.spread.q3)}" }
            }, rows.isNotEmpty(), { Timings.clear(); ApiLog.add("Timings: cleared by you (Clear history)", "Test"); cleared++ })
        },
    )
}
