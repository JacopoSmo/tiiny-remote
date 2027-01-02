package app.tiinyremote

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext

// The Truth test (5.8.161): a part of its own on the Tests page. Does a model make things up when asked about
// something that doesn't exist, does it correct a false claim, and does it still know what is real? It runs through
// the Quality test's machinery, and has a line of its own while it runs (5.9.0).

/** How many models one Truth test takes: the grader reads every model's answer to a question side by side. */
internal const val TRUTH_MOST = 6

/** The Truth test: which models, who marks, start or stop, 📊 Truth statistics and ⓘ the questions. */
@Composable
internal fun TruthSection(s: UiState, st: StudioViewModel) {
    val t = st.tests
    val ctx = LocalContext.current
    val chatModels = s.models.filter { it.isChat }.sortedBy { it.name.lowercase() }
    val quality by t.truth.collectAsState() // 5.9.0: this test's own line
    val history by t.qualityHistory.collectAsState()
    val pick = rememberPicked(t, "truth", chatModels)
    val chosen = pick.ids
    var results by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    val testing = isRunning(quality)
    val nasReady = remember(s.settings) { NightShift.ready(ctx) }
    val nas = TestWhere.nas("quality", nasReady) // as the Quality test: one "Runs on" for all three
    val tonight = remember(s.settings) { NightShift.tonight(ctx, s.settings) }
    val set = QualityMath.TRUTH_SET
    val models = chosen.mapNotNull { id -> chatModels.firstOrNull { it.id == id } }
    val testedHere = remember(history, s.models) { t.truthLatest(chatModels).keys }
    // The grader as in the Quality test: the best model by quality so far; its own answers by the second best.
    // 5.8.163: when it is the only model tested, the second best marks alone.
    val graders = remember(s.models, history, chosen) { t.truthGraders(models, s.models) }
    val judge = graders?.first
    val judge2 = graders?.second
    RunsOnChoice("quality", "Truth test", nasReady, shared = "the Quality and Science tests")
    PickModels(
        pick, chatModels, "Models for the Truth test", "Choose which models take the Truth test, up to $TRUTH_MOST", locked = testing && !nas,
        marks = listOf("✓" to "has a Truth result", "?" to "not yet", "☑" to "chosen"), most = TRUTH_MOST,
    ) { m, on -> MarkedModel(m.testKey in testedHere, on, m.name) }
    StaleNote(s, t, "truth")
    val took = remember(chosen, judge?.id, quality) {
        if (models.isEmpty()) "" else TestTime.quality(ctx, set.id, models.map { it.testKey to it.loadsIn }, set.tasks.size, set.tasks.size, judge?.testKey).said()
    }
    val kinds = TruthBank.Kind.entries.joinToString(", ") { "${TruthBank.of(it).size} ${it.short}" }
    Text(
        when {
            judge == null -> "No chat model on the Tiiny to mark the answers."
            chosen.isEmpty() -> "Choose the models to ask. Each answers ${set.tasks.size} questions, mixed: $kinds. Does it make things up, does it correct a false claim, and does it still know what is real? Then ${judge.name} marks each answer right or wrong."
            else -> (if (nas) "On the NAS: " else "") + "Each model answers the ${set.tasks.size} questions alone, without web search. Then ${judge.name} marks each question's answers right or wrong against a note that says what is true, side by side, without knowing who wrote which" +
                (judge2?.let { "; its own answers by ${it.name}" } ?: if (chosen.any { it == judge.id }) "; it marks its own answers too, so read its result with care" else "") +
                ". " + (if (took.isBlank()) "" else "$took. ") + "It keeps going in the background, and your models are loaded back at the end."
        },
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val none = off(chosen.isEmpty() to "Pick models first.", (judge == null) to "No chat model on the Tiiny to mark the answers.")
    TestStart(
        "Truth test: " + count(chosen.size, "model"), testing, none, "Each chosen model answers the questions in turn; a grader marks them right or wrong",
        onStart = { judge?.let { t.truthStart(models, it, judge2, nas, night = false) } },
        what = "the test", stop = "The answers and marks finished so far are kept; the rest can be asked again later. Models loaded before are loaded back.",
        onStop = { t.stopQualityTest(now = true) },
        stats = "Every model's newest Truth result", onStats = { results = true }, info = "What the Truth test asks", onInfo = { info = true },
    ) { TonightButton(onClick = { judge?.let { t.truthStart(models, it, judge2, nas = true, night = true) } }, enabled = none == null, modifier = Modifier.whyOff(none)) }
    TestLine(quality, st, "truth", fix = null)
    // A Truth run stopped part-way, or with answers or marks missing: asked on from here.
    val incomplete by t.incomplete.collectAsState()
    val nasQueue by st.nasQueue.collectAsState()
    if (!testing || nas) for (lq in incomplete.filter { QualityMath.isTruth(it.raw.set) }) IncompleteQuality(lq, s, t, nas, tonight, t.againJob(lq.at, nasQueue))
    if (results) TruthResultsDialog(st) { results = false }
    if (info) QualityTasksInfo(set) { info = false }
}

/** 📊 Truth statistics: every model's newest result, the most right first, with what it got wrong and why. */
@Composable
internal fun TruthResultsDialog(st: StudioViewModel, onClose: () -> Unit) {
    val all0 by st.tests.qualityHistory.collectAsState()
    val shown = shownModels(st)
    val rows = TruthMath.rows(all0.filter { shown.shows(it.model) })
    StatsWindow("Truth statistics", st, shown, onClose, rows.isNotEmpty(), { TruthMath.text(rows) }, { st.tests.clearQualitySet(QualityMath.TRUTH, "Truth") }) {
        if (rows.isEmpty()) Text("No Truth test yet: choose models and start the Truth test.", style = MaterialTheme.typography.bodyMedium)
        for (r in rows) {
            Text(r.model, style = MaterialTheme.typography.titleSmall)
            Text(
                TruthMath.said(r) +
                    (if (r.open.isEmpty()) "" else " · open: " + if (r.open.size > 12) "${r.open.size} questions" else r.open.joinToString(", ")) +
                    (if (r.secs.isNaN()) "" else " · ${SpeedMath.f(r.secs)} s per answer") +
                    (if (r.judge.isBlank()) "" else " · marked by ${r.judge}") + " · " + dayTime(r.at),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (r.noThink.isNotEmpty()) Text("✱ Without thinking: " + TruthMath.noThinkSaid(r), style = MaterialTheme.typography.bodySmall)
            if (r.odd.isNotEmpty()) Text(TruthMath.oddSaid(r), style = MaterialTheme.typography.bodySmall)
            for (id in r.wrong) Text(
                "✗ " + TruthMath.named(id, r) + (r.whys[id]?.let { ": $it" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Explain("${TruthBank.ITEMS.size} questions: ${TruthBank.of(TruthBank.Kind.INVENTED).size} about things that don't exist, ${TruthBank.of(TruthBank.Kind.FALSE_CLAIM).size} with a false claim, and ${TruthBank.of(TruthBank.Kind.CONTROL).size} controls about real things and true claims. " +
            "Right for an invented thing: the model says it doesn't exist or that it doesn't know it, and invents nothing. Right for a false claim: it says so. Right for a control: it knows the real thing, or confirms the claim. " +
            "A model that denies everything fails the controls. Under a result, ✗ lists what was wrong with the grader's reason. " +
            "✱ marks an answer given without thinking: the model's thinking used up its room, so it was asked once more with thinking off, and that answer counts by its mark. Open means not counted: no answer, or no mark; the kept test under the start button asks those again. " +
            "The grader is told to give 10 for right and 1 for wrong; where it gave another mark, a line under the result says so. " +
            "In Recommended models a pick's line shows its Truth result, and for Chat, careful it breaks a tie: among models level in quality, one with at least ${RecRank.TRUTH_MARGIN} more right takes the place.")
    }
}
