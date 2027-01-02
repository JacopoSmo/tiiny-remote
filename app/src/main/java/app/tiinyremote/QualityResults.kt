package app.tiinyremote

import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.List
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.Locale

// 📊 Quality statistics.

/** "graded by Qwen3.8-27B", or "checked by the app" for tasks with one right answer. */
internal fun gradedBy(judge: String) = if (judge == CHECKED_BY) "checked by the app" else "graded by $judge"

/** 📊 Quality statistics: each model's latest grades, per task, and every test. */
@Composable
internal fun QualityResultsDialog(st: StudioViewModel, onClose: () -> Unit) {
    val all0 by st.tests.qualityHistory.collectAsState()
    val installedOnly = remember { mutableStateOf(st.tests.statsInstalledOnly()) }
    val on = st.tests.installedMatcher(installedOnly.value)
    // 5.8.154: without the Science results: they have their statistics in the Science test's part (he, 30 Dec 2026).
    val all = all0.filter { on(it.model) && !QualityMath.isApart(it.set) } // 5.8.161: nor the Truth test's
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.96f).widthIn(max = 720.dp),
        title = { StatsTitle("Quality statistics", st, installedOnly, onClose) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                if (all.isEmpty()) Text("No quality test yet: choose models above and start the Quality test or the Quick check.", style = MaterialTheme.typography.bodyMedium)
                else Explain("Tap a mark to read the grader's reason for it. Reasons are kept for tests from 5.8.127 on.")
                // Per level (grades compare only within one set of tasks): each model's latest grade, a column per task.
                val beforeId = st.tests.setBefore()?.id // read once for the window (5.8.83)
                for (set in st.tests.statSets()) {
                    val inSet = all.filter { it.set == set.id }
                    if (inSet.isEmpty()) continue
                    val latest = inSet.groupBy { it.model }.values.map { l -> l.maxBy { it.at } }
                    fun g(v: Double?) = v?.takeIf { !it.isNaN() }?.let { SpeedMath.f(it) } ?: "—"
                    StatsTable(
                        set.title, latest,
                        listOf(
                            StatCol<QualityRecord>("Model", { it.model.substringAfterLast('/') }, cap = NAME_CAP),
                            StatCol("Grade", { g(it.average) }, { it.average }),
                        ) + set.tasks.map { t ->
                            StatCol<QualityRecord>(t.title, { g(it.perTask[t.id]) + (if (t.id in it.noThink) " ✱" else if (t.id in it.doubleRoom) " ◆" else "") + (if (t.id in it.cut) " ⋯" else "") + (if (it.oldToolMark(t.id)) " °" else "") + if (t.id in it.same) " =" else if (t.id in it.differ) " ≠" else "" }, { it.perTask[t.id] },
                                // The grader's reason for this mark (5.8.127), where one was kept.
                                tap = { r -> r.whys[t.id]?.let { why -> "${r.model.substringAfterLast('/')} · ${t.title} ${g(r.perTask[t.id])}" to "The grader's reason: $why" } })
                        } + listOf(
                            StatCol("s per answer", { if (it.secs.isNaN()) "—" else SpeedMath.f(it.secs) }, { it.secs }, higherBetter = false),
                            StatCol("Graded by", { it.judge.substringAfterLast('/') }, cap = NAME_CAP),
                            StatCol("Where", { (if (it.by == "nas") "NAS" else "Phone") + if (it.note.isNotBlank()) " ⚠" else "" }),
                        ),
                        listOf(
                            StatSort("Best", compareByDescending<QualityRecord> { it.average.real() ?: -1.0 }),
                            StatSort("Fastest", compareBy<QualityRecord> { it.secs.real() ?: Double.MAX_VALUE }),
                        ), centre = true
                    )
                    // This table's results alone (5.8.128): "Clear history" below takes every table.
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        DangerButton("Clear this table", onClick = { st.tests.clearQualitySet(set.id, set.title) }, twice = true,
                            note = "Delete the kept results of ${set.title} only; the other tables stay. Tap twice")
                    }
                    if (set.id != QualityMath.QUICK && set.id != QualityMath.QUICK_1 && set.id != beforeId && QualityMath.tooEasy(latest)) ErrorLine(
                        "Too easy now: most score 9 or more. Make a new Quality set on the Tests page.",
                    )
                    HorizontalDivider()
                }
                val latest = all.groupBy { it.model to it.set }.values.map { l -> l.maxBy { it.at } }
                if (all.size > latest.size) {
                    val fmt = java.time.format.DateTimeFormatter.ofPattern(DAY_TIME, SCREEN)
                    StatsTable(
                        "Last three tests", lastRuns(all),
                        listOf(
                            StatCol<QualityRecord>("When", { java.time.Instant.ofEpochMilli(it.at).atZone(java.time.ZoneId.systemDefault()).format(fmt) }),
                            StatCol("Model", { it.model.substringAfterLast('/') }, cap = NAME_CAP),
                            StatCol("Tasks", { st.tests.taskSet(it.set).title }),
                            StatCol("Grade", { if (it.average.isNaN()) "—" else SpeedMath.f(it.average) }),
                            StatCol("Graded by", { it.judge.substringAfterLast('/') }, cap = NAME_CAP),
                        ),
                        listOf(
                            StatSort("By model", compareBy<QualityRecord> { it.model.lowercase() }.thenByDescending { it.at }),
                            StatSort("Newest", compareByDescending<QualityRecord> { it.at }),
                        ),
                        start = 1, // Newest, as before
                    )
                }
                MarksKey(
                    "🏆" to "the best of a column", "—" to "not answered or not graded", "=" to "the same answer as last time",
                    "≠" to "another answer than last time", "◆" to "answered only with twice the room to think",
                    "✱" to "answered without thinking", "⋯" to "the answer stopped at the task's length limit and was graded as it was",
                    "°" to "marked by the rule until 5.8.102", "⚠" to "an NPU fault or a hot Tiiny during the test",
                )
                Explain("Grade: 1–10, the average of the tasks. — not answered or not graded (a failed request in a task " +
                        "the app checks is \"not answered\", not a 1: it's offered again under the test; an answer lost to an NPU fault " +
                        "is asked once more by itself). = the same answer as last time, word " +
                        "for word; ≠ another one (every answer is asked with the same seed, so a model should repeat itself: ≠ after a " +
                        "model or TiinyOS update is expected). ◆ answered only with twice the room to think; ✱ answered without thinking: the model's " +
                        "thinking ran out of room twice, so it was asked once more with thinking off. ⋯ the answer stopped at the task's length limit (a model " +
                        "that doesn't think, or one asked again without thinking, has only that room) and was graded as it was: a low grade there may be half an answer, not a poor one. " +
                        "° Choosing a tool, marked until 5.8.102: arguments in a block of their own lost points; they are right too now, from a model's next test on. " +
                        "Grades compare only within one set of tasks and " +
                        "with the same grader. The grader sees each task's answers side by side as A, B, C… in a shuffled order, not who " +
                        "wrote them; tasks with one right answer are checked by the app's code instead. One test is a small sample: " +
                        "differences under about one point are within chance. A grader that is also among the tested models may favour " +
                        "its own style.")
            }
        },
        confirmButton = {
            StatsActions("Quality statistics", { qualityText(st, all) }, all.isNotEmpty(), { st.tests.clearQualityHistory() })
        },
    )
}

/** Every row of the three latest test runs (a run's results share their time), newest first; the rest stays stored. */
internal fun lastRuns(all: List<QualityRecord>, runs: Int = 3): List<QualityRecord> {
    val keep = all.map { it.at }.distinct().sortedDescending().take(runs).toSet()
    return all.filter { it.at in keep }.sortedByDescending { it.at }
}

/** The quality statistics as text, to share: per set the latest grade per model with its tasks, then the last three tests. */
internal fun qualityText(st: StudioViewModel, all: List<QualityRecord>): String = buildString {
    val fmt = java.time.format.DateTimeFormatter.ofPattern(DAY_TIME, java.util.Locale.ENGLISH)
    for (set in st.tests.statSets()) {
        val inSet = all.filter { it.set == set.id }
        if (inSet.isEmpty()) continue
        append(set.title).append(": latest grade per model (1–10)\n")
        for (r in inSet.groupBy { it.model }.mapValues { (_, l) -> l.maxBy { it.at } }.values.sortedByDescending { if (it.average.isNaN()) -1.0 else it.average }) {
            append(r.model).append(": ").append(SpeedMath.f(r.average)).append(" · ${SpeedMath.f(r.secs)} s per answer · ${gradedBy(r.judge)}")
                .append(if (r.note.isNotBlank()) " · ⚠ ${r.note}" else "").append('\n')
            append("   ").append(set.tasks.joinToString(" · ") { t ->
                "${t.title} ${r.perTask[t.id]?.takeIf { !it.isNaN() }?.let { SpeedMath.f(it) } ?: "—"}" + (if (t.id in r.noThink) " ✱ (without thinking)" else if (t.id in r.doubleRoom) " ◆ (twice the room)" else "") + (if (t.id in r.cut) " ⋯ (stopped at the length limit)" else "") + if (r.oldToolMark(t.id)) " ° (marked by the rule until 5.8.102)" else ""
            }).append('\n')
        }
        append('\n')
    }
    append("Last three tests\n")
    for (r in lastRuns(all)) append(java.time.Instant.ofEpochMilli(r.at).atZone(java.time.ZoneId.systemDefault()).format(fmt))
        .append("  ${r.model}: ${SpeedMath.f(r.average)} · ${gradedBy(r.judge)}\n")
    if (all.isEmpty()) append("(none yet)\n")
}
