package app.tiinyremote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Test → Decision test: which model decides how deeply to think (Thinking on Auto) and which questions go to the
 * helper. Chat and classification models answer the same 12 questions; the ranking puts those that fit beside the
 * chat model (at most 9% of the NPU) first. The decision model is chosen here, as the helper is in Speed test.
 */
@Composable
internal fun DecisionSection(s: UiState, vm: MainViewModel, st: StudioViewModel) {
    val cur = s.settings
    val t = st.tests
    val ctx = LocalContext.current
    val nas = remember(cur) { NightShift.ready(ctx) }
    val history by t.decisionHistory.collectAsState()
    if (history.isNotEmpty()) CopyAsText(s, "Decision tests (newest first)") { decisionLines(history) }
    val decision by t.decision.collectAsState()
    val testing = decision?.startsWith("Testing") == true
    val candidates = DecisionTest.candidates(s.models)
    val latest = remember(history) { history.groupBy { it.id }.mapValues { (_, l) -> l.maxBy { it.at } } }

    Text(
        "With Thinking on Auto, the decision model picks how deeply to think (Low, Medium, High) and which easy " +
            "questions the helper answers. The test asks each model 12 questions with known answers. Classification " +
            "models (like d3) only pick an option, so they're quick. Ranked first: those at most " +
            "${DecisionTest.NPU_LIMIT.toInt()}% of the NPU, as the decision model stays loaded.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    // The decision model: chosen here (a classification model), kept ready in Settings → Always ready.
    val deciders = s.models.filter { it.isClassifier }.sortedBy { it.name.lowercase() }
    var chosen by remember(cur.decisionModel) { mutableStateOf(cur.decisionModel) }
    val chosenM = deciders.firstOrNull { it.id == chosen }
    val active = s.models.firstOrNull { it.isDecider }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            SettingDropdown(
                "Decision model",
                listOf("" to "Automatic (a d3 model, by its name)") + deciders.map { m ->
                    m.id to (if (m.running) "● " else "") + m.name + " · ${Math.round(m.npuUsage ?: 0.0)}%" +
                        (if (DecisionTest.fits(m.npuUsage)) "" else " · too big") +
                        (latest[m.id]?.let { " · ${it.right}/${it.asked}" } ?: "")
                },
                chosen,
            ) {
                chosen = it
                vm.setDisplay(cur.copy(decisionModel = it))
            }
        }
        // Load (▶) or unload (■) it here, as the helper in Speed test.
        val m = chosenM ?: active
        if (m != null) Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            when {
                m.id in s.working || m.status == "loading" -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                m.running -> IconButton(onClick = { vm.unload(m) }, modifier = Modifier.hint("Unload")) { SignText("■", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                else -> IconButton(onClick = { vm.load(m) }, modifier = Modifier.hint("Load ${m.name}")) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = "Load ${m.name}", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
    // Warnings: too big to keep loaded, or no room left for the biggest chat model beside it.
    val pick = chosenM ?: active
    val biggestChat = s.models.filter { it.isChat }.maxOfOrNull { it.npuUsage ?: 0.0 } ?: 0.0
    when {
        pick != null && !DecisionTest.fits(pick.npuUsage) -> Text(
            "${pick.name} takes ${Math.round(pick.npuUsage ?: 0.0)}% of the NPU: more than ${DecisionTest.NPU_LIMIT.toInt()}%, so it's too big to keep loaded beside the chat model.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
        )
        pick != null && (pick.npuUsage ?: 0.0) + biggestChat > 100 - NPU_MARGIN -> Text(
            "Beside ${pick.name}, your biggest chat model (${Math.round(biggestChat)}%) has no room to load.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
        )
        else -> {}
    }
    Text(
        when {
            chosenM != null -> "${chosenM.name} decides when it's loaded; otherwise the helper (or the app's own rule)."
            chosen.isNotBlank() -> "The chosen model isn't on the Tiiny any more: none decides until you choose another."
            active != null -> "Automatic: ${active.name} decides when it's loaded."
            else -> "Automatic: no d3 model on the Tiiny. Choose a model that did well in the test, or download d3-lite (Models → Store)."
        },
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    // A link that always says where it goes (whatever the button style), the picto in front.
    TextButton(onClick = { Nav.request.value = "alwaysready" }) { SignText("⚙ Keep it loaded: Settings → Always ready", color = MaterialTheme.colorScheme.primary) }

    // Easy questions to the helper: the decision model rates the question; an easy one gets the faster helper's answer.
    val helperModel = s.models.firstOrNull { it.id == cur.helperModel && it.isChat }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("🔀 Easy questions to the helper", style = MaterialTheme.typography.bodyLarge)
            Text(
                "With Thinking on Auto and the decision model and the helper (${helperModel?.name ?: "none chosen: Test → Speed test"}) " +
                    "loaded, a question it rates easy (a greeting, a quick fact) is answered by the helper, which writes faster. Only in " +
                    "Chat, in chats up to about two pages, with nothing attached and no web search; the chat keeps its model. The test " +
                    "shows which questions would go there.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = cur.easyToHelper, onCheckedChange = { vm.setDisplay(cur.copy(easyToHelper = it)) })
    }

    // The models to test: chat and classification models; by default the ones that fit.
    var picked by remember(candidates.map { it.id }) {
        mutableStateOf(t.decisionSet().filter { id -> candidates.any { it.id == id } }
            .ifEmpty { candidates.filter { DecisionTest.fits(it.npuUsage) }.map { it.id } })
    }
    val chosenList = candidates.filter { it.id in picked }
    Box {
        var open by remember { mutableStateOf(false) }
        OutlinedButton(onClick = { open = true }, modifier = Modifier.whyOff(off((testing && !nas) to WhyOff.TESTING)).fillMaxWidth(), enabled = !testing || nas) {
            Text("Models: ${chosenList.size} of ${candidates.size}  ▾", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        ScaledDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Only those that fit (at most ${DecisionTest.NPU_LIMIT.toInt()}% of the NPU)") },
                onClick = { picked = candidates.filter { DecisionTest.fits(it.npuUsage) }.map { it.id }; t.setDecisionSet(picked); open = false },
            )
            for (m in candidates) {
                val on = m.id in picked
                val big = !DecisionTest.fits(m.npuUsage)
                WideMenuItem(
                    text = {
                        MarkedModel(
                            m.id in latest, on,
                            m.name + " · ${Math.round(m.npuUsage ?: 0.0)}%" + (if (m.isClassifier) " · classifies" else "") +
                                if (big) " · too big" else "",
                            if (big) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f) else androidx.compose.ui.graphics.Color.Unspecified,
                        )
                    },
                    onClick = { picked = if (on) picked - m.id else picked + m.id; t.setDecisionSet(picked) },
                )
            }
        }
    }
    var stats by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(
            onClick = { if (nas) t.decisionOnNas(chosenList, night = false) else t.decisionBatch(chosenList) },
            enabled = chosenList.isNotEmpty() && !testing,
            modifier = Modifier.whyOff(off(chosenList.isEmpty() to "Pick models first.", testing to WhyOff.TESTING)).weight(1f),
        ) {
            Text("▶ Decision test: ${chosenList.size} model${if (chosenList.size != 1) "s" else ""}", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TextButton(onClick = { stats = true }) { BtnLabel("Statistics", symbol = "📊") }
    }
    TonightButton(onClick = { t.decisionOnNas(chosenList, night = true) }, enabled = chosenList.isNotEmpty())
    Text(
        (if (nas) "On the NAS: " else "") + "each model loads in turn and answers 12 questions; your models come back " +
            "at the end. About a minute a model.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    decision?.let {
        SignText(it, style = MaterialTheme.typography.bodyMedium); if (QUEUED in it) { NasJobState(st, "decision"); QueueLink() }
        // A failed test: its likely fix as a button (5.8.21).
        if (Regex("(?i)failed|couldn't|can't|error|stopped").containsMatchIn(it)) NextStepButtons(it, analyse = true)
    }
    if (stats) DecisionStatsDialog(st) { stats = false }
}

/** 📊 Decision statistics: each model's latest result, ranked; then the last three tests. */
@Composable
internal fun DecisionStatsDialog(st: StudioViewModel, onClose: () -> Unit) {
    val all0 by st.tests.decisionHistory.collectAsState()
    val installedOnly = remember { mutableStateOf(st.tests.statsInstalledOnly()) }
    val on = st.tests.installedMatcher(installedOnly.value)
    val ids = st.tests.knownIds()
    val all = all0.filter { !installedOnly.value || it.id in ids || on(it.name) }
    val latest = all.groupBy { it.id }.values.map { l -> l.maxBy { it.at } }.sortedWith(DecisionTest.RANK)
    ScaledAlertDialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.96f).widthIn(max = 720.dp),
        title = { StatsTitle("Decision statistics", st, installedOnly, onClose) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (all.isEmpty()) Text("No decision test yet: tick the models above and tap Test.", style = MaterialTheme.typography.bodyMedium)
                else {
                    StatsTable(
                        "Ranking", latest,
                        listOf(
                            StatCol<DecisionRecord>("Model", { it.name }, cap = NAME_CAP),
                            StatCol("Right", { "${it.right}/${it.asked}" }, { it.right.toDouble() }),
                            StatCol("s per question", { if (it.medianSec.isNaN()) "—" else SpeedMath.f(it.medianSec) }, { it.medianSec }, higherBetter = false),
                            StatCol("NPU", { if (it.npu.isNaN()) "—" else "${Math.round(it.npu)}%" }, { it.npu }, higherBetter = false),
                            StatCol("Fits", { if (it.fits) "✓" else "too big" }),
                            StatCol("Easy to helper", { if (it.easySent < 0) "—" else "${it.easySent}/4" + if (it.wrongSent > 0) " (+${it.wrongSent})" else "" }),
                        ),
                        listOf(
                            StatSort("Best", DecisionTest.RANK),
                            StatSort("Fastest", compareBy<DecisionRecord> { if (it.medianSec.isNaN()) Double.MAX_VALUE else it.medianSec }),
                            StatSort("Smallest", compareBy<DecisionRecord> { if (it.npu.isNaN()) Double.MAX_VALUE else it.npu }),
                        ), centre = true,
                    )
                    val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMM HH:mm", java.util.Locale.ENGLISH)
                    val keep = all.map { it.at }.distinct().sortedDescending().take(3).toSet()
                    StatsTable(
                        "Last three tests", all.filter { it.at in keep }.sortedByDescending { it.at },
                        listOf(
                            StatCol<DecisionRecord>("When", { java.time.Instant.ofEpochMilli(it.at).atZone(java.time.ZoneId.systemDefault()).format(fmt) }),
                            StatCol("Model", { it.name }, cap = NAME_CAP),
                            StatCol("Right", { "${it.right}/${it.asked}" }),
                            StatCol("s per question", { if (it.medianSec.isNaN()) "—" else SpeedMath.f(it.medianSec) }),
                            StatCol("Where", { if (it.by == "nas") "NAS" else "Phone" }),
                        ),
                        listOf(StatSort("Newest", compareByDescending<DecisionRecord> { it.at })),
                    )
                }
                Text(
                    "Right: of 12 questions with a known depth (4 Low, 4 Medium, 4 High). s per question: the median. NPU: its " +
                        "share when loaded; fits = at most ${DecisionTest.NPU_LIMIT.toInt()}%, as a decision model stays loaded beside " +
                        "the chat model. Easy to helper (classification models): how many of the 4 easy questions it would send to " +
                        "the helper; (+n) harder ones it would send too, the mistake that counts. Ranked: fitting first, then right " +
                        "answers, time and size.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            StatsActions("Decision statistics", { DecisionTest.summary(latest) }, all.isNotEmpty(), { st.tests.clearDecisionHistory() }, onClose)
        },
    )
}
