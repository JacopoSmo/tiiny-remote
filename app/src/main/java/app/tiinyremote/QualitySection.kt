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
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.DropdownMenuItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.Button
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

// The quality test: models, tasks and grader, the tests still to finish, the switches, statistics.

/** How many models one quality test takes (5.8.31: 12, was 9; the grader's room grows with them, see gradeRoom). */
internal const val QUALITY_MOST = 12

/** Four values in one, for a list of rows. */
internal data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

/** The quality test: which models, who grades, start or stop, the latest result and 📊 Quality statistics. */
@Composable
internal fun QualitySection(s: UiState, st: StudioViewModel) {
    val t = st.tests
    val chatModels = s.models.filter { it.isChat }.sortedBy { it.name.lowercase() }
    // Who grades each task (taskGraders) is worked out from the models on the Tiiny.
    androidx.compose.runtime.SideEffect { t.knownModels = chatModels }
    val quality by t.quality.collectAsState()
    // Read again once the model list is there (5.8.28: opened before it arrived, the saved selection came up empty).
    var chosen by remember(chatModels.isEmpty()) { mutableStateOf(t.qualitySet().filter { id -> chatModels.any { it.id == id } }) }
    var results by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    val testing = quality?.startsWith("Testing") == true
    val history0 by t.qualityHistory.collectAsState()
    // 5.8.165: without the Science and Truth results (they have statistics of their own to copy): the newest 20 of
    // all three were copied here, each as "x/10 (graded by …)".
    val ownHistory = remember(history0) { history0.filter { !QualityMath.isApart(it.set) } }
    if (ownHistory.isNotEmpty()) CopyAsText(s, "Quality tests (newest first)") { qualityLines(ownHistory) }
    var graderTick by remember { mutableStateOf(0) }
    val ctx = LocalContext.current
    val nasReady = remember(s.settings) { NightShift.ready(ctx) }
    val nas = TestWhere.nas("quality", nasReady) // "Runs on" (5.8.90): the NAS agent unless the phone was chosen
    val tonight = remember(s.settings) { NightShift.tonight(ctx, s.settings) }
    val recMains = if (s.settings.showRecs) Recs.forTasks(Recs.tasksFor("chat")).map { it.id }.toSet() else emptySet()
    val freshSets by t.freshSets.collectAsState()
    var setId by remember(freshSets) { mutableStateOf(t.chosenTaskSet().id) }
    val set = t.taskSet(setId)
    // The Quick check (5.8.28: chosen here to run it again by hand) needs no grader: the app checks every answer.
    // The Science questions likewise (5.8.142).
    val science = QualityMath.isScience(setId)
    val quick = setId == QualityMath.QUICK || science
    // The same grader as the tests by themselves: the Reference's kept one, else the best model by quality so far.
    // For the Quick check a model stands in (the request needs one named; it grades nothing).
    val judge = remember(s.models, history0, setId, graderTick, chosen) {
        if (quick) chatModels.firstOrNull { it.id in chosen } ?: chatModels.firstOrNull() else t.graderFor(setId, s.models)
    }
    val history by t.qualityHistory.collectAsState()
    // ✓ / ?: has this model been graded on the chosen set of tasks?
    val gradedHere = remember(history, setId) { history.filter { it.set == setId && !it.average.isNaN() }.map { it.model }.toSet() }
    RunsOnChoice("quality", "Quality test", nasReady, shared = "the Science and Truth tests")
    Box {
        var pick by remember { mutableStateOf(false) }
        // A test on the NAS leaves the phone free: the next one can be chosen meanwhile (for 🌙 Tonight).
        OutlinedButton(onClick = { pick = true }, modifier = Modifier.whyOff(off((testing && !nas) to WhyOff.TESTING)).fillMaxWidth().hint("Choose which models take the test, up to $QUALITY_MOST"), enabled = !testing || nas) {
            Text(
                "Models: " + (if (chosen.isEmpty()) "choose up to $QUALITY_MOST" else "${chosen.size} of ${chatModels.size}") + "  ▾",
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        ScaledDropdownMenu(expanded = pick, onDismissRequest = { pick = false }) {
            MenuTop("Models for the test") { pick = false }
            // The list stays open (5.8.45: it closed, and had to be opened again to choose anew).
            DropdownMenuItem(text = { Text("Clear the list") }, onClick = { chosen = emptyList(); t.setQualitySet(chosen) })
            HorizontalDivider()
            for (m in chatModels) {
                val on = m.id in chosen
                WideMenuItem(
                    text = {
                        MarkedModel(m.testKey in gradedHere, on, m.name, marks = if (m.id in recMains) "\u00A0\u00A0👍" else "")
                    },
                    enabled = on || chosen.size < QUALITY_MOST, modifier = Modifier.whyOff(off((!on && chosen.size >= QUALITY_MOST) to "At most $QUALITY_MOST models: take one off first.")),
                    onClick = { chosen = if (on) chosen - m.id else chosen + m.id; t.setQualitySet(chosen) },
                )
            }
            MarksKey("✓" to "graded already on these tasks", "?" to "not yet", "☑" to "chosen", "👍" to "recommended", modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
        }
    }
    // Which tasks: the Reference (fixed, comparable over months) or the current Quality set the best model wrote.
    SettingDropdown(
        "Tasks",
        t.taskSets().map { it.id to (it.title + if (it.id != QualityMath.REFERENCE && it.id != QualityMath.QUICK && !QualityMath.isScience(it.id)) " · by ${it.by}" else "") },
        setId,
    ) { setId = it; t.chooseTaskSet(it) }
    // The Reference keeps its grader, so its results compare over months; it can be changed here.
    if (setId == QualityMath.REFERENCE && judge != null) {
        GraderMenu("Reference graded by", t, s.models, judge, graderTick) { t.setReferenceGrader(it); graderTick++ }
        Explain("Kept, so Reference results compare over months. Another grader: Gaps (if on) grades the Reference results again by it.")
    }
    val latestInSet = remember(history, setId) {
        history.filter { it.set == setId }.groupBy { it.model }.mapValues { (_, l) -> l.maxBy { it.at } }.values.toList()
    }
    val fresh by t.fresh.collectAsState()
    val writing = freshMaking(fresh) // 5.8.144: while the second model checks, too
    if (!science && QualityMath.tooEasy(latestInSet)) Text(
        "Most models score 9 or more on these tasks: they no longer tell the models apart. A new, harder Quality set helps.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
    )
    // The Quality set is written by the best model by quality (not the fastest).
    val writer = remember(history, s.models) { t.bestModel(s.models) }
    // Greyed out while a tap would write nothing (5.8.55), with the reason on a long press; lit again when a task is due
    // or a Writer with Whole set is chosen (picked counts those choices, made further down).
    var picked by remember { mutableStateOf(0) }
    val nothing = remember(history, s.models, picked) { t.freshNothing(s.models) }
    if (writer != null) androidx.compose.foundation.layout.FlowRow(verticalArrangement = Arrangement.Center) { // 🌙 Tonight goes on the next line when it doesn't fit (5.8.76: it was clipped on a narrow phone)
        TextButton(onClick = { t.makeFreshSet(writer, night = false) }, enabled = !writing && !testing && nothing == null,
            modifier = Modifier.whyOff(off(writing to "Writing a set already…", testing to WhyOff.TESTING, (nothing != null) to (nothing ?: "")))) { BtnLabel("New Quality set", symbol = "✦", note = "A model writes fresh tasks, so the test doesn't wear out") }
        TonightButton(onClick = { t.makeFreshSet(writer, night = true) }, enabled = !writing && nothing == null,
            modifier = Modifier.whyOff(off(writing to "Writing a set already…", (nothing != null) to (nothing ?: ""))))
    }
    // Who writes the next set: automatic (task by task), or any chat model on the Tiiny, for the whole set or only
    // for ties. Since 5.8.128 every one can be chosen, by result as in the grader menus (grade, Translate mark): until
    // then only 1st and 2nd place (3rd when close) of the newest set, so on 27 Dec 2026 one faulty task kept
    // DaisyRose and Arete out of the menu.
    val noGrades = remember(history, s.models) { t.hardestGraded(s.models) == null }
    val candidates = remember(s.models) { t.testable(s.models) }
    if (candidates.isNotEmpty()) {
        var chosen by remember(candidates) { mutableStateOf(t.freshWriter(s.models)) }
        var whole by remember { mutableStateOf(t.freshWhole()) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                val options = remember(history, s.models, chosen?.id) { listOf("" to WRITER_AUTO) + t.graderOptions(s.models, chosen?.id.orEmpty()) }
                SettingDropdown("Writer", options, chosen?.id.orEmpty(), shown = { chosen?.name ?: WRITER_AUTO }) { id ->
                    chosen = candidates.firstOrNull { it.id == id }
                    t.setFreshWriter(chosen?.id.orEmpty()); picked++
                }
            }
            Spacer(Modifier.width(Space.gap))
            Text("Whole set", style = MaterialTheme.typography.bodySmall)
            Switch(checked = whole && chosen != null, enabled = chosen != null, modifier = Modifier.whyOff(off((chosen == null) to "Pick the writer first.")), onCheckedChange = { whole = it; t.setFreshWhole(it); picked++ })
        }
        Text(
            when {
                chosen == null -> "Each task is written anew by the model best at it; a task whose writer is still the best stays, and one written anew rests until the automatic renewal ($FRESH_DAYS days). For the translation task the best is the best in the Translate test."
                whole -> "${chosen!!.name} writes every task of the next set and grades them; its own answers by the second best."
                else -> "Task by task as usual; ${chosen!!.name} writes where there's no clear best (a tie, or the first set)."
            },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // What a tap would do now, by the grades as they stand (always shown: it's the answer to "what will this write?").
        if (writer != null) {
            val say = remember(history, s.models, chosen, whole) { t.freshSay(writer, s.models) }
            Text((if (noGrades) "No installed model has a Quality result yet, so the menu has no grades to go by. " else "") + say, style = MaterialTheme.typography.bodySmall)
        }
    }
    fresh?.let { SignText(it, style = MaterialTheme.typography.bodySmall); if (it.isQueued()) { NasJobState(st, "fresh"); QueueLink() } }
    // Written on the phone: a stop of its own (it had none; the model wrote on for minutes).
    // 5.8.144: while the second model checks, too. Until then the button went away as the check began.
    if (freshMaking(fresh)) StopAsking(
        "writing the new Quality set",
        "Tasks already written whole are kept; the one being written isn't. Models loaded before are loaded back.",
        onStop = { t.stopFresh() },
        text = "Stop writing the set",
    )
    StaleNote(s, t, "quality")
    // How long, measured model by model (5.8.88, TestTime): until 5.8.87 a fixed sum that took every model for the same.
    val took = remember(chosen, set.id, judge?.id, quality) {
        TestTime.quality(ctx, set.id, chosen.mapNotNull { id -> chatModels.firstOrNull { it.id == id } }.map { it.testKey to it.loadsIn },
            set.tasks.size, if (quick) 0 else set.tasks.count { it.check.isBlank() }, judge?.testKey).said()
    }
    // Does a task of this set have a grader of its own (its writer)? Reckoned once per set and model list, not at every redraw.
    val ownGraders = remember(set.id, s.models, history, judge?.id) { judge != null && t.taskGraders(set, s.models).values.any { it.first.id != judge.id } }
    Text(
        when {
            science && chosen.isEmpty() -> "Choose the models to ask. Each answers ${set.tasks.size} science questions (physics, chemistry, life sciences, medicine and pharmacy, statistics) with one right number each; the app checks them. No grader, and no calculator: the model reckons by itself."
            science -> (if (nas) "On the NAS: " else "") + "Each model answers ${set.tasks.size} science questions with one right number each; the app checks them (no grader). A wrong number counts against a model, and so does an answer that reaches the length limit without a result; no answer, or one without a readable \"ANSWER:\" line, counts as not answered. " +
                took + "; a thinking model can take minutes a question, so this is one for 🌙 Tonight. Your models are loaded back at the end."
            quick && chosen.isEmpty() -> "Choose the models to check. Each answers the ${set.tasks.size} tasks with one right answer; the app checks them. No grader."
            quick -> (if (nas) "On the NAS: " else "") + "Each model answers the ${set.tasks.size} tasks with one right answer; the app checks them (no grader). " +
                took + "; it keeps going in the background, and your models are loaded back at the end."
            judge == null -> "No chat model on the Tiiny to grade the answers."
            chosen.isEmpty() -> "Choose the models to compare. Each answers the same ${set.tasks.size} tasks; then ${judge.name} grades them."
            else -> (if (nas) "On the NAS: " else "") + "Each model answers the same ${set.tasks.size} tasks; then " +
                // A Quality set's tasks are graded by the model that wrote each (5.8.114: the line named one grader for all).
                (if (ownGraders) "the model that wrote a task grades its answers (the others' by ${judge.name})"
                else "${judge.name} grades each task's answers") + " side by side, without knowing who wrote which" + (if (chosen.any { it == judge.id }) {
                    val j2 = t.secondGrader(s.models, judge, chosen.mapNotNull { id -> chatModels.firstOrNull { it.id == id } })
                    j2?.let { "; its own answers by ${it.name}" } ?: ""
                } else "") + ". $took; " +
                "it keeps going in the background, and your models are loaded back at the end."
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    // One layout for every test's start (5.8.88, the Temperature test's): what it does and how long above, then the
    // wide ▶ with 📊 and ⓘ beside it (StartRow), 🌙 Tonight right under it.
    StartRow(start = {
        // 5.8.165: the test that runs, by its name: the three parts share the line, so it may be a Truth or Science test.
        if (testing) StopAsking(
            "the " + t.qualityName.lowercase(),
            "The answers and grades finished so far are kept; the rest can be asked again later. Models loaded before are loaded back.",
            onStop = { t.stopQualityTest(now = true) },
            text = "Stop the " + t.qualityName.lowercase(),
        ) else OutlinedButton(
            onClick = {
                val models = chosen.mapNotNull { id -> chatModels.firstOrNull { it.id == id } }
                if (judge != null) {
                    val judge2 = if (quick) null else t.secondGrader(s.models, judge, models)
                    if (nas) t.qualityOnNas(models, judge, night = false, judge2 = judge2) else t.phoneStart(if (science) "The science test" else if (quick) "The quick check" else "The quality test") { t.qualityTest(models, judge, judge2 = judge2) }
                }
            },
            enabled = chosen.isNotEmpty() && judge != null,
            modifier = Modifier.whyOff(off(chosen.isEmpty() to "Pick models first.", (judge == null) to "No grader: pick one first.")).hint("Each chosen model answers the tasks in turn; a grader marks them"),
        ) { BtnLabel(/* shown beside: the Models button above says how many */ (if (science) "Science test" else if (quick) "Quick check" else "Quality test") + ": " + count(chosen.size, "model"), symbol = SIGN_PLAY) }
    }) {
        TextButton(onClick = { results = true }) { BtnLabel("Statistics", symbol = "📊", note = "All quality results so far, model by model") }
        // 🌙 Tonight beside them (5.8.114: it stood on a line of its own under the row). A to Z, the ⓘ last.
        if (judge != null) TonightButton(
            onClick = {
                val models = chosen.mapNotNull { id -> chatModels.firstOrNull { it.id == id } }
                t.qualityOnNas(models, judge, night = true, judge2 = if (quick) null else t.secondGrader(s.models, judge, models))
            },
            enabled = chosen.isNotEmpty(), modifier = Modifier.whyOff(off(chosen.isEmpty() to "Pick models first.")),
        )
        IconButton(onClick = { info = true }, modifier = Modifier.hint("What the quality test asks")) {
            Icon(androidx.compose.material.icons.Icons.Filled.Info, contentDescription = "What the quality test asks", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    quality?.let {
        SignText(it, style = MaterialTheme.typography.bodyMedium); if (it.isQueued()) { NasJobState(st, "quality"); QueueLink() }
        // A failed test: its likely fix as a button (5.8.21).
        if (Regex("(?i)failed|couldn't|can't|error|stopped").containsMatchIn(it)) NextStepButtons(it, analyse = true)
    }
    // The recent tests' missing answers and grades: asked again on their own, for the models you mark; the rest kept.
    val incomplete by t.incomplete.collectAsState()
    val nasQueue by st.nasQueue.collectAsState()
    // (A Science run to finish stands in the Science test's part since 5.8.153.)
    if (!testing || nas) for (lq in incomplete.filter { !QualityMath.isApart(it.raw.set) }) IncompleteQuality(lq, s, t, nas, tonight, t.againJob(lq.at, nasQueue))
    if (results) QualityResultsDialog(st) { results = false }
    if (info) QualityTasksInfo(set) { info = false }
}

/**
 * One quality test still missing answers or grades: which, a chip per model with missing answers (all marked at first),
 * and "Ask only these again" for the marked ones (or Tonight); ✕ forgets it. Answers are independent of each other, so
 * asking some again later doesn't bias them; a task with a new answer is graded again with all its answers side by
 * side, by the same grader, so its grades stay comparable within the test.
 */
@Composable
internal fun IncompleteQuality(lq: Tests.LastQuality, s: UiState, t: Tests, nas: Boolean, tonight: Boolean, queued: NasAgent.NasJob?) {
    val (answers, grades) = remember(lq) { QualityMath.missing(lq.raw, t.taskSet(lq.raw.set).tasks) }
    // Prompt enhancers aren't asked again: they rewrite prompts instead of answering them (their chips stay off).
    val (models, grader) = t.modelsOf(lq, s.models.filter { it.isChat })
    val tasks = t.taskSet(lq.raw.set).tasks
    val selfGraded = remember(lq) { QualityMath.selfGraded(lq.raw, tasks) }
    val second = if (selfGraded && grader != null) t.judge2Of(lq, s.models.filter { it.isChat }, grader) else null
    val missingBy = answers.map { it.first }.distinct()
    var marked by remember(lq.at) { mutableStateOf(missingBy.filter { n -> models.any { it.testKey == n } }.toSet()) }
    // Grades only (no answer missing): the test's models as they were, for the grader to see all answers.
    val ask = if (missingBy.isEmpty()) models else models.filter { it.testKey in marked }
    val fmt = java.text.SimpleDateFormat(DAY_TIME, SCREEN)
    val missing = listOfNotNull(
        answers.takeIf { it.isNotEmpty() }?.let { "${count(it.size, "answer")}" },
        grades.takeIf { it.isNotEmpty() }?.let { "${count(it.size, "grade")}" },
    ).joinToString(" and ")
    Row(verticalAlignment = Alignment.Top) {
        Text(
            "The test of ${fmt.format(java.util.Date(lq.at))} (${t.taskSet(lq.raw.set).title}) " + listOfNotNull(
                missing.ifBlank { null }?.let {
                    "is missing $it; a missing answer has no grade (it isn't counted) until asked again" + if (missingBy.isNotEmpty()) ". Mark the models to ask." else "."
                },
                if (QualityMath.isScience(lq.raw.set)) "An answer without a readable ANSWER line counts as missing; a wrong one isn't asked again, nor one that reached the length limit without a result (not solved)." else null,
                if (selfGraded) "${lq.raw.judgeName} graded its own answers" + (second?.let { "; ${it.name} can grade them, from the answers kept." } ?: ".") else null,
            ).joinToString(" "),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        // Forgotten, its kept answers are gone (nothing can be asked or graded again): two taps.
        ClearX(true, onClear = { t.forgetIncomplete(lq.at) }, what = "forget this test")
    }
    // Already asked again (queued or running on the NAS): said, and not offered a second time.
    if (queued != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SignText(
                (if (queued.status == "running") "Being asked again on the NAS now" else "Asked again: in the NAS queue" +
                    if (queued.whenToRun == "night") " (🌙 tonight)" else "") + ".",
                modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
            )
            QueueLink()
        }
        return
    }
    if (missingBy.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
        for (name in missingBy) {
            val n = answers.count { it.first == name }
            FilterChip(
                selected = name in marked,
                onClick = { marked = if (name in marked) marked - name else marked + name },
                label = { Text("$name ($n)") },
                enabled = models.any { it.testKey == name }, modifier = Modifier.whyOff(off(models.none { it.testKey == name } to "Not on your Tiiny any more.")).hint("Mark this model, to ask it again for what it missed"),
            )
        }
    }
    // Only the grader's own answers to grade (nothing missing): by the second grader, nothing asked again.
    if (missing.isEmpty() && selfGraded) {
        if (second != null && grader != null) androidx.compose.foundation.layout.FlowRow(verticalArrangement = Arrangement.Center) { // 🌙 Tonight goes on the next line when it doesn't fit (5.8.76: it was clipped on a narrow phone)
            TextButton(onClick = { if (nas) t.qualityOnNas(emptyList(), grader, night = false, again = lq, judge2 = second) else t.phoneStart("The grading") { t.qualityTest(emptyList(), grader, lq, second) } }) {
                BtnLabel(/* shown beside: the line above names it */ "Grade them by ${second.name}", symbol = SIGN_REFRESH, note = "The grader's own answers, graded by a second model")
            }
            TonightButton(onClick = { t.qualityOnNas(emptyList(), grader, night = true, again = lq, judge2 = second) })
        }
        return
    }
    androidx.compose.foundation.layout.FlowRow(verticalArrangement = Arrangement.Center) { // 🌙 Tonight goes on the next line when it doesn't fit (5.8.76)
        TextButton(onClick = {
            if (grader != null) {
                val judge2 = t.judge2Of(lq, s.models.filter { it.isChat }, grader)
                if (nas) t.qualityOnNas(ask, grader, night = false, again = lq, judge2 = judge2) else t.phoneStart("The " + QualityMath.testName(lq.raw.set).lowercase()) { t.qualityTest(ask, grader, lq, judge2) }
            }
        }, enabled = grader != null && ask.isNotEmpty(), modifier = Modifier.whyOff(off((grader == null) to "No grader: pick one first.", ask.isEmpty() to "Mark answers to ask again first."))) { BtnLabel("Ask only these again", symbol = SIGN_REFRESH, note = "Only the marked models answer what they missed") }
        if (grader != null) TonightButton(onClick = { t.qualityOnNas(ask, grader, night = true, again = lq, judge2 = t.judge2Of(lq, s.models.filter { it.isChat }, grader)) }, enabled = ask.isNotEmpty(), whyNot = "Mark answers to ask again first.")
    }
}

/**
 * The three levels, by themselves on the NAS: Quick check (the floor: day or night, whenever the Tiiny is free; new
 * and updated models too), Reference and Quality (models without results, in a night shift with nothing else queued).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun AutoTestSwitches(s: UiState, t: Tests, nas: Boolean, tonight: Boolean, onRefresh: () -> Unit = {}) {
    var on by remember { mutableStateOf(listOf(QualityMath.QUICK, QualityMath.REFERENCE, "quality", "gaps", "decision", "science", "temperature", "newmodels", "truth").associateWith { t.autoOn(it) }) }
    val decisionLog by t.decisionHistory.collectAsState()
    val tempLog by t.tempHistory.collectAsState()
    val decisionOpen = remember(s.models, decisionLog) { t.decisionOwed(s.models).size }
    val tempOpen = remember(s.models, tempLog, StateLine.tiinyOs) { t.temperatureOwed(s.models).size }
    val history by t.qualityHistory.collectAsState()
    val freshSets by t.freshSets.collectAsState()
    val chats = remember(s.models) { t.testable(s.models) }
    val speedLog by t.speedHistory.collectAsState()
    // Recounted also when one of the other tests' results comes in (5.8.106: only ⟳ Check for gaps saw those).
    val others = listOf(t.decisionHistory.collectAsState().value.size, t.memHistory.collectAsState().value.size, t.reuseHistory.collectAsState().value.size,
        t.tempHistory.collectAsState().value.size, t.translateHistory.collectAsState().value.size)
    val gapCount = remember(s.models, history, speedLog, freshSets, others) { t.gaps(s.models).count }
    // New models (5.8.111): what has no result in the Memory, Reuse, Speed or Translate test.
    val newOpen = remember(s.models, others, speedLog, on) { t.newModels(s.models) }
    val newSaid = remember(s.models, newOpen) { newModelsSaid(newOpen, t.helperModel(s.models) != null, t.translateGrader(s.models) != null) }
    val scienceOpen = remember(s.models, history) { t.scienceLatest(chats).let { l -> chats.count { m -> ScienceMath.open(l[m.testKey]).isNotEmpty() } } }
    val truthOpen = remember(s.models, history, on) { t.truthOwed(s.models).size }
    fun open(set: String) = chats.count { m -> history.none { it.set == set && it.model == m.testKey && !it.average.isNaN() } }
    for ((level, title, text, needsNight) in listOf(
        Quad(QualityMath.QUICK, "Quick check", "The floor: the Reference's ${QualityMath.QUICK_SET.tasks.size} tasks with one right answer, checked by the app. Every chat model once, and again after an update; whenever the Tiiny is free, day or night. ${open(QualityMath.QUICK)} not checked yet.", false),
        Quad(QualityMath.REFERENCE, "Reference", "The ${QualityMath.TASKS.size} fixed tasks (strong or weak; renewed in 5.8.27, so every model owes them once). Models without results run in a night shift with nothing else queued, up to 8 a night. ${open(QualityMath.REFERENCE)} without results.", true),
        Quad("quality", "Quality", freshSets.firstOrNull()?.let { q -> "The current Quality set (the best among the strong). Models without results run in a night shift with nothing else queued, up to 4 a night. ${open(q.id)} without results." }
            ?: "No Quality set yet: ✦ New Quality set above (or once a month by itself with the night shift on).", true),
        Quad("gaps", "Gaps", "Results out of date or incomplete are tested again in a night shift with nothing else queued. One kind a night, the recommended models first. Renewed tasks of the Quality set: each model answers only them, graded by their writer. The kept tests' missing answers (or a grader's own answers, by the second). Reference results of models updated since (up to 8), or graded by another grader than the kept one. Quality results of updated models (up to 4). Speed pairs with \u201c—\u201d columns or an updated model (up to 8). Tasks answered without thinking: asked again with twice the room, up to 4. Last the Decision, Memory, Reuse, Temperature and Translate results of updated models, and Translate results without a prose mark. Each gap is tried once. ${gapCount} open.", true),
        Quad("newmodels", "New models", "A model without a result gets the Memory test, the Reuse check, the Translate test (the Tests page's languages) and the Speed test (paired with your helper). All open jobs go into tonight's queue at once. Each model is tried once per version. $newSaid", true),
        // 5.8.28: the decision and the temperature test by themselves too.
        Quad("decision", "Decision", "The decision test for the models that fit beside the chat model (at most ${DecisionTest.NPU_LIMIT.toInt()}% of the NPU) and have no result asked the current way, or were updated since. In a night shift with nothing else queued, up to 9 a night. $decisionOpen to test.", true),
        // 5.8.153: the Science test.
        Quad("science", "Science", "The Science test for the chat models. First those with a result and open questions (the new ones, or answers the app couldn't read): up to 3 a night, asked those alone. Then one model without a result a night: all ${ScienceBank.ITEMS.size} questions take hours. In a night shift with nothing else queued. $scienceOpen to ask.", true),
        Quad("temperature", "Temperature", "The temperature test for the chat models that think and have no verdict on the TiinyOS there now (again after a TiinyOS update). In a night shift with nothing else queued, up to 4 a night. $tempOpen to test.", true),
        // 5.8.163: the Truth test.
        Quad("truth", "Truth", "The Truth test for the chat models without a result: ${count(TRUTH_NIGHT, "model")} a night, since its ${TruthBank.ITEMS.size} questions take a model hours. Each model is tried once per version. Marked by the best model by quality (the best itself by the second best). In a night shift with nothing else queued, before the Science test. $truthOpen to test.", true),
    ).sortedBy { it.second }) { // A–Z: Decision, Gaps, New models, Quality, Quick check, Reference, Science, Temperature, Truth
        val can = if (needsNight) tonight else nas
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(
                    text + if (!can) (if (needsNight) " Needs the NAS agent (Automate → Connectors) and the night shift (Settings)." else " Needs the NAS agent (Automate → Connectors).") else "",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = on.getValue(level), enabled = can || on.getValue(level), modifier = Modifier.whyOff(off((!can && !on.getValue(level)) to if (needsNight) "Needs the NAS agent and the night shift (Settings)." else WhyOff.NAS)), onCheckedChange = {
                t.setAuto(level, it)
                on = on + (level to it)
                // Switched on: asked at once, not at the next round (every 10 minutes).
                if (it) t.autoTests(s.models, tonight, asked = true)
            })
        }
    }
    // Every gap at once: checked afresh, then sent in blocks (8 Reference or speed pairs, 4 Quality, renewed or more
    // room), now or tonight; the count and time are asked first.
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var plan by remember { mutableStateOf<GapPlan?>(null) }
    var checking by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) }
    // The newest state after the model list was read again (not the one the button was tapped in).
    val sNow by androidx.compose.runtime.rememberUpdatedState(s)
    fun check(then: (GapPlan) -> Unit = {}) {
        checking = true
        onRefresh()
        scope.launch {
            kotlinx.coroutines.delay(1_500) // the model list read again first (an update makes new gaps)
            val p = runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { t.gapPlan(sNow.models) } }.getOrNull()
            plan = p
            checking = false
            p?.let(then)
        }
    }
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
        TextButton(onClick = { check { if (it.open > 0) confirm = "now" } }, enabled = nas && !checking, modifier = Modifier.whyOff(off(!nas to WhyOff.NAS, checking to "Checking already…"))) { BtnLabel("All gaps now", Icons.Filled.PlayArrow, note = "The NAS fills every gap, starting now; asks first") }
        TextButton(onClick = { check { if (it.open > 0) confirm = "night" } }, enabled = tonight && !checking, modifier = Modifier.whyOff(off(!tonight to "Needs the NAS agent and the night shift (Settings).", checking to "Checking already…"))) { BtnLabel("All gaps tonight", symbol = "🌙", note = "The NAS fills every gap in tonight's night shift; asks first") }
        TextButton(onClick = { check() }, enabled = !checking, modifier = Modifier.whyOff(off(checking to "Checking already…"))) { BtnLabel("Check for gaps", symbol = "⟳", note = "Count what's missing or out of date in the results") }
    }
    if (checking) Text("Checking for gaps…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    else plan?.let { Text(it.summary(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    confirm?.let { whenToRun ->
        val p = plan ?: return@let
        ScaledAlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(if (whenToRun == "night") "All gaps tonight?" else "All gaps now?") },
            text = {
                Text(
                    p.summary() + if (whenToRun == "night") " What doesn't fit tonight waits for the next night."
                    else " The NAS runs them one after another and keeps the Tiiny busy meanwhile.",
                )
            },
            confirmButton = {
                Button(onClick = {
                    confirm = null
                    // Sent in the tests' own scope (5.8.108): in the page's scope, leaving the page stopped the sending
                    // after 6 blocks (25 Dec: "couldn't send them all (rememberCoroutineScope left the composition)").
                    val models = sNow.models
                    val sending = t.scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching { t.sendAllGaps(models, whenToRun) }
                            .onFailure { ApiLog.add("Gaps: couldn't send them all (${it.message})", "Test", isProblem = true) }
                    }
                    scope.launch { sending.join(); check() }
                }, modifier = Modifier.hint("Send these jobs to the NAS")) { BtnLabel(if (whenToRun == "night") "Tonight" else "Run now", symbol = if (whenToRun == "night") "🌙" else null, icon = if (whenToRun == "night") null else Icons.Filled.PlayArrow) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { BtnLabel("Cancel", symbol = "✕") } },
        )
    }
}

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
                            StatCol("Where", { (if (it.by == "nas") "NAS" else "phone") + if (it.note.isNotBlank()) " ⚠" else "" }),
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
                    if (set.id != QualityMath.QUICK && set.id != QualityMath.QUICK_1 && set.id != beforeId && !QualityMath.isScience(set.id) && QualityMath.tooEasy(latest)) Text(
                        "Too easy now: most score 9 or more. Make a new Quality set on the Tests page.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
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

/** The Writer menu's first line: each task by the model best at it. */
internal const val WRITER_AUTO = "Automatic (task by task)"

/** The ⓘ beside the quality test: the tasks, and how grading works. */
@Composable
internal fun QualityTasksInfo(set: QualitySet, onClose: () -> Unit) {
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.96f).widthIn(max = 720.dp),
        title = { ClosableTitle(onClose) { Text(if (QualityMath.isScience(set.id)) "What the Science test asks" else if (QualityMath.isTruth(set.id)) "What the Truth test asks" else "What the quality test asks") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                Text(
                    "${set.title}" + (if (set.id != QualityMath.REFERENCE && !QualityMath.isApart(set.id)) ", written by ${set.by}" else "") + ": ${set.tasks.size} tasks, word for word" + (if (QualityMath.isTruth(set.id)) ", in the order they are asked." else "."),
                    style = MaterialTheme.typography.bodyMedium,
                )
                for (task in set.tasks) {
                    Text(task.title, style = MaterialTheme.typography.titleSmall)
                    PromptBox(task.prompt + if (task.image.isBlank()) "" else "\n\n[With an image the app draws: the number ${task.image.substringBefore(':')} in large digits and, under it, a row of red squares and blue circles.]")
                    Text(
                        if (task.check.isNotBlank()) "Checked by the app's code (one right answer, no grader): ${task.rubric}" else "What the grader checks: ${task.rubric}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // 5.8.153: the Science test has no grader, no writer and no levels: its own words instead.
                if (QualityMath.isScience(set.id)) Explain("Every question goes to the model as shown, alone, with the model's own thinking. The app reads the last line \"ANSWER: <number>\" (a lone number counts too) and " +
                    "compares it with the right number: inside the question's tolerance it is right. The tolerance is 0.3% to 2% of the value for most questions; a few need an exact whole number. " +
                    "A wrong number that matches a known mistake is named in the log. The 15 questions added in 5.8.153 (P7 to P9, C7 to C9, B7 to B9, M7 to M9, S7 to S9) were written by Claude and no expert has checked them.")
                // 5.8.161: the Truth test has a grader, but no writer and no levels.
                else if (QualityMath.isTruth(set.id)) {
                    HorizontalDivider()
                    Text("The grader's instruction", style = MaterialTheme.typography.titleSmall)
                    PromptBox(QualityMath.TRUTH_INTRO.trim() + "\n\n[the question, what the grader checks, then each answer as A, B, C…]\n\n" + QualityMath.GRADE_OUTRO)
                    Explain("Every question goes to the model as shown, alone, as in a chat: with the model's own thinking and without web search or any other tool. " +
                        "One line stands before it, as in the Quality test: \"${QualityMath.ANSWER_SYSTEM}\" " +
                        "The model isn't told that something may be made up. A claim is worded in one of three ways in turn, the false ones and the true ones alike, so the wording gives nothing away. " +
                        "A mark of ${TruthMath.RIGHT_FROM.toInt()} or more counts as right, in case a grader rates instead of deciding. " +
                        "When a model's thinking uses up its room, it is asked once more without thinking, and that answer is marked ✱ and counts by its mark. " +
                        "Unlike the Quality test, there is no try with twice the room in between: in the first run those tries took over an hour and gave nothing better. On the NAS this needs agent 2.9.61; an older one still makes that try. " +
                        "When the grader is the only model tested, the second best marks alone. " +
                        "The questions were written by Claude. On 31 Dec 2026 each invented name was searched on the web and not found, and each false claim and control was checked against sources.")
                }
                else {
                    HorizontalDivider()
                    Text("The grader's instruction", style = MaterialTheme.typography.titleSmall)
                    PromptBox(QualityMath.GRADE_INTRO.trim() + "\n\n[the task, what a good answer does, then each answer as A, B, C…]\n\n" + QualityMath.GRADE_OUTRO)
                    Text("For a new Quality set, the best model by quality is asked", style = MaterialTheme.typography.titleSmall)
                    PromptBox(QualityMath.freshPrompt(set.tasks))
                    Text("Before its tasks are used, the best other model checks them", style = MaterialTheme.typography.titleSmall)
                    PromptBox(QualityMath.CHECK_HEAD.trim() + "\n[the writer's reply]")
                    Explain("Three levels. Quick check, the floor: the 14 tasks with one right answer, checked by the app's code, so no grader is loaded. " +
                            "They are arithmetic, reasoning, reading code, a tool call, a long text, staying on task, saying what isn't there, data extraction, " +
                            "following instructions, a long document, choosing a tool, no tool fits, conversation memory and reading an image. Reference: those 14 and 4 graded tasks (summary, translation, code, a German " +
                            "letter). A model that doesn't see images isn't asked the image task and has no grade for it. It was renewed once, in 5.8.27: the first had become too easy and leaned on the grader, and its results stay " +
                            "under \"until 5.8.26\". It otherwise never changes, so its grades stay comparable over months (strong or weak). Quality: the best model by quality " +
                            "writes 4 harder graded tasks. The app adds 13 harder ones with one right answer it makes itself, so their answers are right by construction (the best among the strong). " +
                            "Since 5.8.102 they include choosing a tool, no tool fits, staying on task and not in the text; since 5.8.104 an image it draws. A new Quality set replaces the one before: when " +
                            "the tasks get too easy (three in four models, at least 3, at 9 or more), or once a month with the night shift on. The statistics keep a table for the set before it, for tests queued with its tasks. Each model answers " +
                            "as in a chat, with its own thinking; no answer (an error) has no grade and is offered again, it doesn't count as a bad one.")
                }
            }
        },
        confirmButton = {},
    )
}

/**
 * One line of the tests' model lists: ✓/?, the box, the name. Each in its own column, so a long name wraps under
 * itself (with the box and mark kept beside it) instead of pushing the box onto a line of its own.
 */
@Composable
internal fun MarkedModel(known: Boolean, on: Boolean, name: String, color: Color = Color.Unspecified, marks: String = "") {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TestedMark(known)
        Text(if (on) "☑" else "☐", color = color, modifier = Modifier.padding(end = 6.dp))
        Text(name, color = color, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        // Its own text (5.8.103): a long name is cut, what stands after it (*, 👍, "loaded only", the share) never.
        if (marks.isNotEmpty()) Text(marks, color = color, maxLines = 1, softWrap = false)
    }
}

/** Before a model in the tests' model lists: green ✓ tested already, amber ? not tested yet (in this role, or set). */
@Composable
internal fun TestedMark(known: Boolean) {
    Box(
        Modifier.padding(end = 8.dp).size(18.dp).semantics { contentDescription = if (known) "tested" else "not tested yet" },
        contentAlignment = Alignment.Center,
    ) {
        if (known) Icon(Icons.Filled.Check, contentDescription = null, tint = Color(0xFF43A047), modifier = Modifier.size(18.dp))
        else Text("?", color = Color(0xFFF9A825), fontWeight = FontWeight.Bold)
    }
}
