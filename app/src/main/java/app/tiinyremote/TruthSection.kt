package app.tiinyremote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// The Truth test (5.8.161): a part of its own on the Tests page. Does a model make things up when asked about
// something that doesn't exist, does it correct a false claim, and does it still know what is real? It runs through
// the Quality test's machinery, so only one of them runs at a time, and both show the same line while a test runs.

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
    var chosen by remember(chatModels.isEmpty()) { mutableStateOf(t.truthSet().filter { id -> chatModels.any { it.id == id } }) }
    var results by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    val testing = quality?.startsWith("Testing") == true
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
    Box {
        var pick by remember { mutableStateOf(false) }
        OutlinedButton(onClick = { pick = true }, modifier = Modifier.whyOff(off((testing && !nas) to WhyOff.TESTING)).fillMaxWidth().hint("Choose which models take the Truth test, up to $TRUTH_MOST"), enabled = !testing || nas) {
            Text(
                "Models: " + (if (chosen.isEmpty()) "choose up to $TRUTH_MOST" else "${chosen.size} of ${chatModels.size}") + "  ▾",
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        ScaledDropdownMenu(expanded = pick, onDismissRequest = { pick = false }) {
            MenuTop("Models for the Truth test") { pick = false }
            DropdownMenuItem(text = { Text("Clear the list") }, onClick = { chosen = emptyList(); t.setTruthSet(chosen) })
            HorizontalDivider()
            for (m in chatModels) {
                val on = m.id in chosen
                WideMenuItem(
                    text = { MarkedModel(m.testKey in testedHere, on, m.name) },
                    enabled = on || chosen.size < TRUTH_MOST, modifier = Modifier.whyOff(off((!on && chosen.size >= TRUTH_MOST) to "At most $TRUTH_MOST models: take one off first.")),
                    onClick = { chosen = if (on) chosen - m.id else chosen + m.id; t.setTruthSet(chosen) },
                )
            }
            MarksKey("✓" to "has a Truth result", "?" to "not yet", "☑" to "chosen", modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
        }
    }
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
    StartRow(start = {
        if (testing) StopAsking(
            "the test",
            "The answers and marks finished so far are kept; the rest can be asked again later. Models loaded before are loaded back.",
            onStop = { t.stopQualityTest(now = true) },
            text = "Stop the test",
        ) else OutlinedButton(
            onClick = { judge?.let { t.truthStart(models, it, judge2, nas, night = false) } },
            enabled = none == null,
            modifier = Modifier.whyOff(none).hint("Each chosen model answers the questions in turn; a grader marks them right or wrong"),
        ) { BtnLabel(/* shown beside: the Models button above says how many */ "Truth test: " + count(chosen.size, "model"), symbol = SIGN_PLAY) }
    }) {
        TextButton(onClick = { results = true }) { BtnLabel("Statistics", symbol = "📊", note = "Every model's newest Truth result") }
        TonightButton(onClick = { judge?.let { t.truthStart(models, it, judge2, nas = true, night = true) } }, enabled = none == null, modifier = Modifier.whyOff(none))
        IconButton(onClick = { info = true }, modifier = Modifier.hint("What the Truth test asks")) {
            Icon(androidx.compose.material.icons.Icons.Filled.Info, contentDescription = "What the Truth test asks", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    quality?.let {
        SignText(it, style = MaterialTheme.typography.bodyMedium); if (it.isQueued()) { NasJobState(st, "truth"); QueueLink() }
    }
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
    val installedOnly = remember { mutableStateOf(st.tests.statsInstalledOnly()) }
    val on = st.tests.installedMatcher(installedOnly.value)
    val rows = TruthMath.rows(all0.filter { on(it.model) })
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.96f).widthIn(max = 720.dp),
        title = { StatsTitle("Truth statistics", st, installedOnly, onClose) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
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
        },
        confirmButton = {
            StatsActions("Truth statistics", { TruthMath.text(rows) }, rows.isNotEmpty(), { st.tests.clearQualitySet(QualityMath.TRUTH, "Truth") })
        },
    )
}
