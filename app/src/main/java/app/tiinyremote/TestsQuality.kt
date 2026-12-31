package app.tiinyremote
import android.app.Application
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import app.tiinyremote.Tests.FailedPair
import app.tiinyremote.Tests.LastQuality
import app.tiinyremote.Tests.FreshPart
import app.tiinyremote.Tests.Renewal
import app.tiinyremote.Tests.Gaps

// Tests: the quality test's three levels, Quality sets and keeping results.

internal fun Tests.loadSets(): List<QualitySet> = try {
    val a = JSONArray(prefs.getString("quality_sets", "[]"))
    (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { o -> QualityMath.setFrom(o) } }
        .map { if (it.title.startsWith("Fresh, ")) it.copy(title = "Quality, " + it.title.removePrefix("Fresh, ")) else it }
} catch (e: Exception) {
    emptyList()
}

/** The sets to choose for a test, by rising complexity (5.8.78, a named exception to A–Z): Quick check, the Reference, the current Quality set. */
// (The Science questions were a fourth choice here from 5.8.142 to 5.8.152; since 5.8.153 they are a test of their own.)
fun Tests.taskSets(): List<QualitySet> = listOf(QualityMath.QUICK_SET, QualityMath.REFERENCE_SET) + _sets.value

/** The sets in the statistics, as the three levels: Quick check, Reference, Quality, and the Quality set before the current one (5.8.82). */
fun Tests.statSets(): List<QualitySet> = listOf(QualityMath.QUICK_SET, QualityMath.REFERENCE_SET) + _sets.value + listOfNotNull(setBefore()) +
    // The first Reference and its quick check (until 5.8.26), while results of theirs are kept.
    listOf(QualityMath.QUICK_1_SET, QualityMath.REFERENCE_1_SET, QualityMath.SCIENCE_SET).filter { old -> _qualityHistory.value.any { it.set == old.id } }

/** Any set by its id (the quick check's too; an old Quality set's title from History when it's gone). */
fun Tests.taskSet(id: String): QualitySet = statSets().firstOrNull { it.id == id }
    ?: QualityMath.REFERENCE_SET.takeIf { id == QualityMath.REFERENCE }
    ?: QualityMath.REFERENCE_1_SET.takeIf { id == QualityMath.REFERENCE_1 }
    ?: QualityMath.QUICK_1_SET.takeIf { id == QualityMath.QUICK_1 }
    ?: QualityMath.SCIENCE_SET.takeIf { id == QualityMath.SCIENCE }
    ?: QualityMath.TRUTH_SET.takeIf { id == QualityMath.TRUTH }
    ?: QualitySet(id, "an earlier Quality set", 0L, "", emptyList())

fun Tests.chosenTaskSet(): QualitySet = (prefs.getString("quality_set", QualityMath.REFERENCE) ?: QualityMath.REFERENCE)
    .let { id -> taskSets().firstOrNull { it.id == id } ?: QualityMath.REFERENCE_SET }

/**
 * The Quality set a renewal starts from: the one in the picker when that is a Quality set, else the newest one
 * (5.8.28: with Reference or Quick check in the picker, "New Quality set" took their tasks as the base, or none).
 */
/** Where no Quality set was written yet, a new one starts from the chosen tasks; never from the Science questions (5.8.142), which are no level of the Quality test. */
internal fun Tests.freshFallback(): QualitySet = chosenTaskSet().let { if (QualityMath.isScience(it.id)) QualityMath.REFERENCE_SET else it }

internal fun Tests.freshBase(): QualitySet? = chosenTaskSet().id.let { id -> _sets.value.firstOrNull { it.id == id } } ?: _sets.value.firstOrNull()

/**
 * The Quality set before the current one, while results of it are kept (5.8.82): a test queued with the old tasks
 * lands on it, and it showed in no table once a newer set came (20 Dec: two night tests of 13 models out of sight).
 * Kept when a newer set replaces it; for a set replaced before 5.8.82 its tasks come from its results, named as in
 * the current set where the id is the same. Its title says it is the one before (with the time when both share a day).
 */
internal fun Tests.setBefore(): QualitySet? = beforeSet(
    _sets.value.firstOrNull(),
    prefs.getString("quality_set_before", null)?.let { runCatching { QualityMath.setFrom(JSONObject(it)) }.getOrNull() },
    _qualityHistory.value,
)

/** [setBefore] without the phone's storage: [now] the current set, [stored] the one kept as before, [history] the results. */
internal fun beforeSet(now: QualitySet?, stored: QualitySet?, history: List<QualityRecord>): QualitySet? {
    val ids = setOf(QualityMath.QUICK, QualityMath.REFERENCE, QualityMath.QUICK_1, QualityMath.REFERENCE_1, now?.id)
    val set = stored?.takeIf { b -> b.id !in ids && history.any { it.set == b.id } } ?: run {
        // (The Science questions are no Quality set written before: 5.8.142.)
        val recs = history.filter { it.set !in ids && !QualityMath.isApart(it.set) } // nor the Truth test's (5.8.161)
        // The newest set by its own time (its id), not the set of the newest result (5.8.83): a late result of an
        // even older set would have shown that one.
        val id = recs.map { it.set }.distinct().maxWithOrNull(compareBy<String>({ it.removePrefix("fresh").toLongOrNull() ?: 0L }, { it })) ?: return null
        val names = (now?.tasks.orEmpty() + QualityGen.tasks(0L)).associate { it.id to it.title }
        val taskIds = recs.filter { it.set == id }.flatMap { it.perTask.keys }.distinct()
        QualitySet(id, "Quality", id.removePrefix("fresh").toLongOrNull() ?: 0L, "", taskIds.map { QualityTask(it, names[it] ?: it, "", "") })
    }
    val day = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.ENGLISH)
    val zone = java.time.ZoneId.systemDefault()
    // A set rebuilt from its results has no title of its own: its date from its id, as a set's title has it.
    val title = if (set.title == "Quality" && set.made > 0) "Quality, " + java.time.Instant.ofEpochMilli(set.made).atZone(zone).format(day) else set.title
    val time = if (set.made > 0 && now != null && title == now.title) " " + java.time.Instant.ofEpochMilli(set.made).atZone(zone)
        .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm", java.util.Locale.ENGLISH)) else ""
    return set.copy(title = "$title$time (the set before)")
}

/**
 * Before a new Quality set replaces the current one: the current one is kept as the set before (5.8.82). Not when it
 * is only a part of the same update under way ([part]: it has no results yet) while the one kept has results
 * (5.8.83): each part wrote over the set kept, and its tasks' texts were lost.
 */
internal fun Tests.keepSetBefore(newId: String, part: Boolean = false) {
    val old = _sets.value.firstOrNull() ?: return
    if (old.id == newId) return
    val kept = prefs.getString("quality_set_before", null)?.let { runCatching { QualityMath.setFrom(JSONObject(it))?.id }.getOrNull() }
    if (!keepsBefore(part, kept != null && _qualityHistory.value.any { it.set == kept })) return
    prefs.edit().putString("quality_set_before", QualityMath.setJson(old).toString()).apply()
}

/** Whether the current set takes the place of the one kept as "before": always, except an update's in-between part while the kept one has results. */
internal fun keepsBefore(part: Boolean, keptHasResults: Boolean) = !(part && keptHasResults)

fun Tests.chooseTaskSet(id: String) = prefs.edit().putString("quality_set", id).apply()

/**
 * Keeps a new Quality set and chooses it: [tasks] (the best model's graded ones) plus the app's harder tasks with
 * one right answer (QualityGen). It replaces the one before; that one's results stay in History.
 */
fun Tests.addFreshSet(tasks: List<QualityTask>, by: String): QualitySet {
    val made = System.currentTimeMillis()
    val day = java.time.Instant.ofEpochMilli(made).atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.ENGLISH))
    val set = QualitySet("fresh$made", "Quality, $day", made, by, tasks.filter { it.check.isBlank() } + QualityGen.tasks(made))
    keepSetBefore(set.id)
    rememberKinds(_sets.value.firstOrNull())
    rememberKinds(set)
    val list = listOf(set)
    prefs.edit().putString("quality_sets", JSONArray(list.map { QualityMath.setJson(it) }).toString())
        .putString("quality_set", set.id).remove("fresh_queued").apply()
    _sets.value = list
    return set
}

/**
 * The decision test on the phone: each of [models] answers the same 12 questions (DecisionTest), loaded in turn
 * (room made as needed); afterwards the models loaded before are loaded back. The results join the statistics.
 */
fun Tests.decisionBatch(models: List<ModelInfo>) {
    if (models.isEmpty() || _decision.value?.startsWith("Testing") == true) return
    if (!deviceBusy.compareAndSet(false, true)) {
        note("The Tiiny is busy with a job: run the test when it's done.")
        return
    }
    NpuGate.testing = true
    decisionStop = false
    _decision.value = "Testing…"
    Background.set(app, "decision", "Decision test · " + count(models.size, "model")) // kept running with the screen off (5.8.28)
    scope.launch {
        try {
            _decision.value = withContext(Dispatchers.IO) {
                val c = client().also { decisionClient = it }
                val before = Tools.runningIds(c)
                val unloaded = LinkedHashSet<String>()
                val p = Progress({ m, _ -> _decision.value = "Testing: $m…" }, { decisionStop })
                val done = ArrayList<DecisionRecord>()
                val missed = ArrayList<String>()  // models that failed (wouldn't load, say): named in the result too (5.8.31)
                try {
                    for ((i, m) in models.withIndex()) {
                        if (decisionStop) break
                        val at = if (models.size > 1) "model ${i + 1} of ${models.size}, " else ""
                        try {
                            val began = System.currentTimeMillis()
                            if (m.id !in Tools.runningIds(c, log = false)) {
                                _decision.value = "Testing: ${at}loading ${m.name}…"
                                unloaded += Tools.makeRoom(c, m.id, p)
                            }
                            done += Work.labelled("Decision test: ${m.name}") {
                                DecisionTest.measure(c, m, { decisionStop }) { _decision.value = "Testing: $at$it…" }
                            }.copy(took = (System.currentTimeMillis() - began) / 1000.0)
                            noteVersions(mapOf("decision:${m.testKey}" to m.versionLabel))
                        } catch (e: Exception) {
                            // Stopped: the model it was on isn't kept (it didn't see every question); not a problem.
                            if (!decisionStop) { missed += m.name; ApiLog.add("Decision test, ${m.name}: ${e.message}", "Test", isProblem = true) }
                        } finally {
                            if (m.id !in before) runCatching { Tools.stop(c, m.id) }
                        }
                    }
                } finally {
                    // What was loaded before comes back (best effort).
                    runCatching { Tools.loadBack(c, unloaded.filter { it in before }, "Decision test") }
                }
                keepDecision(done)
                if (decisionStop) ("Decision test: stopped by you." + if (done.isEmpty()) "" else " Kept: the ${count(done.size, "model")} already through.\n" + DecisionTest.summary(done)).also { ApiLog.add(it.lineSequence().first(), "Test") }
                else ((if (missed.isNotEmpty()) "Not tested (see the log): ${missed.joinToString(", ")}.\n" else "") + DecisionTest.summary(done)).also { ApiLog.add(it, "Test") }
            }
        } catch (e: Exception) {
            _decision.value = "Decision test failed: ${e.message}"
            ApiLog.add("Decision test failed: ${e.message}", "Test", isProblem = true)
        } finally {
            decisionStop = false
            decisionClient = null
            Background.set(app, "decision", null)
            NpuGate.testing = false
            deviceBusy.set(false)
        }
    }
}

/** ■ Stop: the phone's test breaks off its request and ends; one followed on the NAS is stopped there. */
fun Tests.stopDecisionTest() {
    decisionStop = true
    stopOnNas(now = true)
    // No log line here (5.8.31): the test's closing line says it was stopped, once.
    decisionClient?.abortAll()
}

/** The models chosen for the decision test (ids); empty: the ones that fit (at most 9% of the NPU). */
fun Tests.decisionSet(): List<String> = prefs.getString("set_decision.models", null).orEmpty().split('\n').filter { it.isNotBlank() }

fun Tests.setDecisionSet(ids: List<String>) = prefs.edit().putString("set_decision.models", ids.joinToString("\n")).apply()

/**
 * How the Quality set is renewed. Null: as a whole, by the best model (there's no set with grades yet). Else per
 * task: a task is written anew by the model best at it, unless the one that wrote it is still the best (or tied
 * for it); then it stays. Empty: every task stays. [tie]: the chosen writer, who writes a task where it's tied for the best.
 */
fun Tests.freshPlan(models: List<ModelInfo>, tie: ModelInfo? = null): List<FreshPart>? {
    val base = freshBase() ?: return null
    if (_qualityHistory.value.none { it.set == base.id && !it.average.isNaN() }) return null
    val rewrite = LinkedHashMap<String, Pair<ModelInfo, MutableList<QualityTask>>>()
    // A task written anew rests until the automatic renewal (5.8.47): not again at the next tap.
    val rest = resting(base).first
    for (t in base.tasks.filter { it.check.isBlank() && it.id !in rest }) {
        val ranked = scoresAtTask(models, base.id, t)
        val (top, topScore) = ranked.firstOrNull() ?: continue
        val author = t.by.ifBlank { models.firstOrNull { it.name == base.by }?.testKey ?: base.by }
        val tops = ranked.filter { it.second == topScore }.map { it.first }
        if (tops.any { m -> m.testKey == author || m.name == author }) continue
        val by = tie?.takeIf { w -> tops.any { it.id == w.id } } ?: top
        rewrite.getOrPut(by.id) { by to ArrayList() }.second.add(t)
    }
    return rewrite.values.map { (m, l) -> FreshPart(m, l) }
}

/**
 * What a tap on New Quality set would do right now (5.8.46), in a line: who would write which tasks, and how many
 * stay. The same reckoning as [makeFreshSet], so the line and the tap can't disagree.
 */
fun Tests.freshSay(judge: ModelInfo, models: List<ModelInfo> = knownModels): String {
    val pick = freshWriter(models)
    val all = (freshBase() ?: freshFallback()).tasks.count { it.check.isBlank() }
    if (!(pick != null && freshWhole())) freshUnrun()?.let { return it }
    val plan = if (pick != null && freshWhole()) null else freshPlan(models, pick)
    return freshLine(plan?.map { it.writer.name to it.tasks.map { t -> t.title } }, (pick ?: judge).name, all, restSay()) + QualityMath.lostSaid(lostKinds(), plan == null)
}

/** The graded kinds Quality sets on this phone have had (5.8.152), see [QualityMath.kinds]. */
internal fun Tests.knownKinds(): List<QualityTask> = runCatching {
    QualityMath.setFrom(JSONObject().put("id", "kinds").put("tasks", JSONArray(prefs.getString("quality_kinds", null) ?: "[]")))?.tasks
}.getOrNull().orEmpty()

/** [set]'s graded kinds join the ones remembered (before it is replaced, and when it is kept). */
internal fun Tests.rememberKinds(set: QualitySet?) {
    if (set == null || !set.id.startsWith("fresh")) return
    prefs.edit().putString("quality_kinds", QualityMath.tasksJson(QualityMath.kinds(knownKinds(), set.tasks)).toString()).apply()
}

/**
 * The kinds the current Quality set lacks (5.8.152): of those remembered, and of the set before while its tasks are
 * kept with their text (so a kind lost before this version is found too). Empty: none, or there is no Quality set yet.
 */
internal fun Tests.lostKinds(): List<QualityTask> {
    val now = freshBase() ?: return emptyList()
    val before = prefs.getString("quality_set_before", null)?.let { runCatching { QualityMath.setFrom(JSONObject(it)) }.getOrNull() }
    return QualityMath.lostKinds(QualityMath.kinds(QualityMath.kinds(emptyList(), before?.takeIf { it.id.startsWith("fresh") }?.tasks.orEmpty()), knownKinds()), now.tasks)
}

/**
 * Why a tap on New Quality set would write nothing right now, or null when it would write (5.8.55): the two buttons
 * are greyed out with this as their reason. Before, they stayed lit and a tap only brought the same sentence.
 */
fun Tests.freshNothing(models: List<ModelInfo> = knownModels): String? {
    // 5.8.102: a writer and a checker, both from results. Without two tested models there is neither.
    if (bestModels(models).size < 2) return QualityMath.NEEDS_TWO
    val pick = freshWriter(models)
    if (pick != null && freshWhole()) return null
    freshUnrun()?.let { return it }
    return freshIdle(freshPlan(models, pick)?.map { it.writer.name to it.tasks.map { t -> t.title } }, restSay())
}

/** "Summary rests until the automatic renewal (about 15 Jan)", or blank: no task rests. */
internal fun Tests.restSay(): String {
    val base = freshBase() ?: return ""
    val (ids, due) = resting(base)
    val names = base.tasks.filter { it.id in ids && it.check.isBlank() }.map { it.title.ifBlank { it.id } }
    if (names.isEmpty()) return ""
    val day = java.time.Instant.ofEpochMilli(due).atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.ENGLISH))
    return names.joinToString(", ") + (if (names.size == 1) " rests" else " rest") + " until the automatic renewal (about $day)"
}

/** [plan]: writer → its tasks' titles; null: the whole set by [whole]. [all]: the tasks a model can write. */
internal fun freshLine(plan: List<Pair<String, List<String>>>?, whole: String, all: Int, rest: String = ""): String = when {
    plan == null -> "A tap now: $whole would write the whole set anew."
    plan.isEmpty() -> freshIdle(plan, rest)!!
    else -> {
        val n = plan.sumOf { it.second.size }
        val stay = (all - n).coerceAtLeast(0)
        "A tap now: " + plan.joinToString("; ") { (w, t) -> "$w would rewrite ${t.joinToString(", ")}" } + "; " +
            (if (stay == 1) "1 task stays" else "$stay tasks stay") + "." + (if (rest.isBlank()) "" else " $rest.")
    }
}

/**
 * The Quality set a renewal would start from has no graded result yet (5.8.114): the reason the two buttons are greyed
 * with. A tap wrote a whole new set then and dropped the one no model had run (26 Dec 2026). Null: it has results,
 * or there is no set yet.
 */
internal fun Tests.freshUnrun(): String? {
    val base = freshBase() ?: return null
    if (_qualityHistory.value.any { it.set == base.id && !it.average.isNaN() }) return null
    return FRESH_UNRUN
}

/** How to get a whole new set while nothing is due. */
internal const val FRESH_WHOLE_HINT = "For a whole new set, pick a Writer and switch on Whole set."

/** The greyed buttons' reason while the newest set has no result (see [freshUnrun]). */
internal const val FRESH_UNRUN = "This Quality set has no result yet: run it first (▶ below). $FRESH_WHOLE_HINT"

/** The one sentence for "nothing to write" (the line under Writer, and the greyed buttons' reason); null: something would be written. */
internal fun freshIdle(plan: List<Pair<String, List<String>>>?, rest: String = ""): String? = when {
    plan == null || plan.isNotEmpty() -> null
    rest.isNotBlank() -> "Nothing to write now: $rest; the other tasks' writers are still the best at them. $FRESH_WHOLE_HINT"
    else -> "Nothing to write now: every task's writer is still the best at it. $FRESH_WHOLE_HINT"
}

/**
 * A new Quality set: as a whole by [judge] (the best model) when there's none with grades yet, else task by task
 * by the model best at each (freshPlan); now on the phone, or [night] on the NAS (one job per writer).
 */
fun Tests.makeFreshSet(judge: ModelInfo, night: Boolean, models: List<ModelInfo> = knownModels) {
    if (bestModels(models).size < 2) {
        _fresh.value = QualityMath.NEEDS_TWO
        return
    }
    // The writer chosen (1st or 2nd place by quality, installed): the whole set, or where the task-by-task way has no clear best.
    val pick = freshWriter(models)
    val whole = pick != null && freshWhole()
    // A set no model has run yet isn't written over (5.8.114), by a tap or by the monthly renewal; Whole set says so on purpose.
    if (!whole) freshUnrun()?.let { _fresh.value = it; return }
    val plan = if (whole) null else freshPlan(models, pick)
    if (plan != null && plan.isEmpty()) {
        // The buttons are greyed out for this since 5.8.55 (the reason is on them, and in the line under Writer); if it
        // is reached all the same, nothing is said twice.
        _fresh.value = null
        return
    }
    val parts = plan ?: listOf(FreshPart(pick ?: judge, emptyList()))
    // 5.8.152: a whole set is asked for the kinds an earlier set had and this one lacks as well.
    fun promptOf(p: FreshPart) = QualityMath.freshPrompt(p.tasks.ifEmpty { (freshBase() ?: freshFallback()).tasks }, taskResults(), if (p.tasks.isEmpty()) lostKinds() else emptyList())
    // 5.8.101: the best other model checks a writer's tasks before they are used (5.8.106: unchecked, they aren't used).
    // 5.8.102: for a task written by the model best at it, the second best at that task; else the second best overall.
    // 5.8.106: the next best stands by, for a checker that can't be loaded or gives no answer.
    fun checkersOf(p: FreshPart): List<ModelInfo> = QualityMath.checkers(
        p.writer.id, freshBase()?.let { b -> p.tasks.map { t -> bestAtTask(models, b.id, t).map { it.id } } }.orEmpty(), bestModels(models).map { it.id },
    ).mapNotNull { id -> models.firstOrNull { it.id == id } }
    fun checkerOf(p: FreshPart) = checkersOf(p).firstOrNull()
    // A part's job is remembered with the set it renews (NightShift.rememberFreshFor), so a reply that comes after
    // the set changed is dropped; its title names its tasks, and its writer by test name, which per-task grading
    // matches. (The set's own id stood in the title until 5.8.80: "… · for fresh1797767079709 · …".)
    val baseId = (freshBase() ?: freshFallback()).id
    fun titleOf(p: FreshPart) = FRESH_TITLE + (if (p.tasks.isEmpty()) "" else " · tasks ${p.tasks.joinToString(",") { it.id }}") +
        " · by ${p.writer.testKey}"
    if (night) {
        scope.launch {
            _fresh.value = try {
                var last: String? = null
                var sent = 0
                try {
                    for (p in parts) withContext(Dispatchers.IO) { NightShift.submit(app, "chat", "night", titleOf(p), NightShift.freshSpec(p.writer, promptOf(p), checkerOf(p), beforeOf(p))) }
                        .also { NightShift.rememberFreshFor(app, it.id, baseId); last = it.id; sent++ } // 5.8.146: for a whole set too (its tasks before were checked)
                } catch (e: Exception) {
                    if (sent == 0) throw e
                    throw MediaException("${e.message} (${sent} of ${parts.size} parts are queued; the rest stay as they are)")
                }
                last?.let { waitFor("fresh", it) }
                prefs.edit().putLong("fresh_queued", System.currentTimeMillis()).apply()
                // 5.8.156: the writer that was sent (the chosen one), not the grader: on 30 Dec 2026 the line named
                // Qwen3.8-27B-heretic-ara-Turbo while Arete-27B-Turbo, chosen under Writer, wrote the set.
                if (plan == null) NightShift.queuedText(app, "${parts.first().writer.name} writes a new Quality set", "It's chosen for the quality test in the morning.")
                else NightShift.queuedText(app, parts.joinToString("; ") { p -> "${p.writer.name} writes ${p.tasks.joinToString(", ") { it.title }} anew" },
                    "Each is the best at those tasks; the other tasks stay. The updated set is chosen for the quality test.")
            } catch (e: Exception) {
                "Couldn't send it to the NAS: ${e.message}"
            }
        }
        return
    }
    if (freshMaking(_fresh.value)) return
    if (!deviceBusy.compareAndSet(false, true)) {
        note("The Tiiny is busy with a job: make the set when it's done.")
        return
    }
    freshStop = false
    _fresh.value = "Writing: ${parts.first().writer.name} is loading…"
    Background.set(app, "fresh", "Writing a new Quality set") // kept running with the screen off (5.8.28)
    RoomHold.making = true // nothing loads by itself between the writer and the checker (5.8.106)
    // The part under way: since when, and whose answer it waits for (for a stop by hand, 5.8.144).
    var step = System.currentTimeMillis()
    var stepModel = parts.first().writer.id
    scope.launch {
        val said = ArrayList<String>()
        fun kept() = if (said.isEmpty()) "nothing changed" else "${said.size} of ${parts.size} parts were done and are kept"
        try {
            val c = withContext(Dispatchers.IO) { client() }
            val before = withContext(Dispatchers.IO) { Tools.runningIds(c) }
            try {
                for (p in parts) {
                    if (freshStop) break
                    step = System.currentTimeMillis(); stepModel = p.writer.id
                    val text = withContext(Dispatchers.IO) { writeTasks(c, p.writer, promptOf(p), p.tasks.size) }
                    if (freshStop) break // what it wrote so far isn't a whole set: not kept
                    // The checker twice, then the next best twice (5.8.106): a start that broke off once often works again.
                    var checker: ModelInfo? = null
                    var check: String? = null
                    // 5.8.144: not for a reply no tasks can be read from (keepFresh says why it is unusable).
                    val readable = QualityMath.parseFresh(text, if (p.tasks.isEmpty()) QualityMath.GRADED.size - 2 else 1) != null
                    if (readable) for (ch in checkersOf(p)) {
                        checker = ch
                        for (attempt in 1..2) {
                            check = withContext(Dispatchers.IO) { checkTasks(c, ch, text, again = attempt == 1, before = beforeOf(p)) }
                            if (check != null || freshStop) break
                        }
                        if (check != null || freshStop) break
                    }
                    if (freshStop) break
                    said += keepFresh(text, p.writer.testKey, p.tasks.map { it.id }.ifEmpty { null }, baseId, check, checker?.name.orEmpty())
                }
            } finally {
                // What was loaded before comes back, as after a test (best effort).
                withContext(Dispatchers.IO) {
                    try {
                        val now = Tools.runningIds(c, log = false)
                        for (id in now - before) Tools.stop(c, id)
                        Tools.loadBack(c, before - now, "New Quality set")
                    } catch (e: Exception) {
                        ApiLog.add("New Quality set: couldn't load the earlier models back: ${e.message}", "Test", isProblem = true)
                    }
                }
            }
            if (freshStop) {
                // A stop isn't a failure: one line, not marked as a problem.
                ApiLog.add("New Quality set stopped by you: ${kept()}", "Test")
                _fresh.value = (said + "Stopped: ${kept()}.").joinToString("\n")
            } else _fresh.value = said.joinToString("\n")
        } catch (e: Exception) {
            // 5.8.144: the writer's answer ended by your Interrupt or by unloading it is a stop too.
            if (freshStop || UserStop.since(step, stepModel)) {
                ApiLog.add("New Quality set stopped by you: ${kept()}", "Test")
                _fresh.value = (said + "Stopped: ${kept()}.").joinToString("\n")
                return@launch
            }
            ApiLog.add("New Quality set: none (${e.message})", "Test", isProblem = true)
            _fresh.value = "No new Quality set: ${e.message}"
        } finally {
            RoomHold.making = false
            Background.set(app, "fresh", null)
            deviceBusy.set(false)
        }
    }
}

/** The renewed tasks of [setId] still open (gaps), by task id. */
fun Tests.renewals(setId: String): Map<String, Renewal> {
    val all = json("quality_renewed")
    // 5.6.13–5.6.17 kept a plain list of task ids: owed then by every model with a result in the set.
    all.optJSONArray(setId)?.let { a ->
        val owed = _qualityHistory.value.filter { it.set == setId }.map { it.model }.toSet()
        return (0 until a.length()).associate { a.optString(it) to Renewal(0L, owed) }
    }
    val o = all.optJSONObject(setId) ?: return emptyMap()
    return o.keys().asSequence().associateWith { t ->
        val r = o.optJSONObject(t) ?: JSONObject()
        Renewal(r.optLong("at"), r.optJSONArray("owed")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() }.orEmpty())
    }
}

/** Days between automatic renewals of the Quality set; a task written anew rests that long too (5.8.47). */
internal const val FRESH_DAYS = 30
private const val FRESH_MS = FRESH_DAYS * 86_400_000L

/**
 * When each task of [setId] was last written anew (5.8.47). Kept for good: the gap's own time goes once every model
 * has answered, and without it a task whose new writer didn't come top was written again at the next tap (Summary,
 * twice on 16 Dec, each time a round of answers by every model).
 */
internal fun Tests.taskTimes(setId: String): Map<String, Long> {
    val o = json("quality_task_at").optJSONObject(setId)
    val kept = if (o == null) emptyMap() else o.keys().asSequence().associateWith { t -> o.optLong(t) }
    // Renewed before this version and still a gap: its time is in the gap.
    val open = renewals(setId).filterValues { it.at > 0 }.mapValues { it.value.at }
    return (open + kept).filterValues { it > 0 }
}

private fun Tests.keepTaskTimes(setId: String, times: Map<String, Long>) {
    if (times.isEmpty()) return
    val all = json("quality_task_at")
    val o = all.optJSONObject(setId) ?: JSONObject()
    times.forEach { (t, at) -> if (at > o.optLong(t)) o.put(t, at) }
    // Only the current sets' times are kept.
    val ids = _sets.value.map { it.id }.toSet() + setId
    all.keys().asSequence().toList().filter { it !in ids }.forEach { all.remove(it) }
    prefs.edit().putString("quality_task_at", all.put(setId, o).toString()).apply()
}

/** The last time [set] was renewed, whole or by a task: the automatic renewal comes [FRESH_DAYS] days after it. */
internal fun Tests.lastRenewal(set: QualitySet): Long = maxOf(set.made, taskTimes(set.id).values.maxOrNull() ?: 0L)

/** The tasks of [set] that rest (written anew since the last automatic renewal was due), and when that ends. */
internal fun Tests.resting(set: QualitySet, now: Long = System.currentTimeMillis()): Pair<Set<String>, Long> {
    val due = lastRenewal(set) + FRESH_MS
    return taskTimes(set.id).filterValues { QualityMath.rests(it, now, FRESH_DAYS) }.keys to due
}

internal fun Tests.saveRenewals(setId: String, map: Map<String, Renewal>) {
    keepTaskTimes(setId, map.filterValues { it.at > 0 }.mapValues { it.value.at })
    val all = json("quality_renewed")
    if (map.isEmpty()) all.remove(setId) else all.put(setId, JSONObject().apply {
        map.forEach { (t, r) -> put(t, JSONObject().put("at", r.at).put("owed", JSONArray(r.owed.toList()))) }
    })
    prefs.edit().putString("quality_renewed", all.toString()).apply()
}

/** The tasks of [setId] renewed and not yet answered by every model again (gaps). */
fun Tests.renewed(setId: String): Set<String> = renewals(setId).keys

/**
 * Renewed tasks become gaps: their old grades leave every result of the set (each model's average then counts the
 * other tasks), until each installed model that had a result has a graded answer to the new version.
 */
internal fun Tests.markRenewed(setId: String, ids: Set<String>) {
    if (ids.isEmpty()) return
    val now = System.currentTimeMillis()
    val chats = knownModels.map { it.testKey }.toSet()
    val owed = _qualityHistory.value.filter { it.set == setId && !it.average.isNaN() }.map { it.model }
        .filter { chats.isEmpty() || it in chats }.toSet()
    saveRenewals(setId, renewals(setId) + ids.associateWith { Renewal(now, owed) })
    // Kept tests of this set lose their answers to the old versions: asked again, they'd be graded by the new task.
    setIncomplete(_incomplete.value.map { lq ->
        if (lq.raw.set != setId) lq else lq.copy(raw = lq.raw.copy(
            answers = lq.raw.answers.filter { it.task !in ids },
            verdicts = lq.raw.verdicts.filterKeys { it !in ids }, verdicts2 = lq.raw.verdicts2.filterKeys { it !in ids },
        ))
    })
    val list = _qualityHistory.value.map { r ->
        if (r.set != setId || r.perTask.keys.none { it in ids }) r else {
            val per = r.perTask.filterKeys { it !in ids }
            val valid = per.values.filter { !it.isNaN() }
            r.copy(perTask = per, average = if (valid.isEmpty()) Double.NaN else valid.average(), whys = r.whys.filterKeys { it !in ids })
        }
    }
    prefs.edit().putString("quality_history", JSONArray(list.map { it.json() }).toString()).apply()
    _qualityHistory.value = list
    ApiLog.add("Quality set: ${ids.size} renewed task(s) are gaps until each model has answered them again", "Test")
}

/**
 * After a test of [setId]: the models that now have a graded answer to a renewed task leave its owed list; a task
 * nobody installed owes any more is closed. Answers from a test that started before a renewal don't count.
 */
internal fun Tests.settleRenewals(setId: String, graded: Map<String, Map<String, Double>>, started: Long) {
    val open = renewals(setId)
    if (open.isEmpty()) return
    val chats = knownModels.map { it.testKey }.toSet()
    val left = open.mapValues { (t, r) ->
        if (started in 1 until r.at) r
        else r.copy(owed = r.owed.filter { m -> graded[m]?.get(t)?.isNaN() != false }.filter { chats.isEmpty() || it in chats }.toSet())
    }.filterValues { it.owed.isNotEmpty() }
    val closed = open.keys - left.keys
    saveRenewals(setId, left)
    if (closed.isNotEmpty()) ApiLog.add("Quality set: renewed task(s) ${closed.joinToString(", ")} answered and graded by every model again", "Test")
}

/** The renewed tasks of [setId] alone, as a set with the same id: what a gap test asks. */
fun Tests.renewedSet(setId: String): QualitySet? {
    val ids = renewed(setId)
    val set = _sets.value.firstOrNull { it.id == setId } ?: return null
    return set.copy(tasks = set.tasks.filter { it.id in ids }).takeIf { it.tasks.isNotEmpty() }
}

/** [writer] writes tasks for a Quality set ([count] of them; 0: a whole set): its reply. */
internal fun Tests.writeTasks(c: DeviceClient, writer: ModelInfo, prompt: String, count: Int): String {
    Tools.makeRoom(c, writer.id, Progress({ m, _ -> _fresh.value = "Writing: $m" }, { freshStop }))
    _fresh.value = "Writing: ${writer.name} writes ${if (count > 0) count else QualityMath.GRADED.size} new tasks (a few minutes)…"
    // Streamed: thinking it over takes longer than the Tiiny's gateway waits for a silent request
    // (about 10 minutes, then "Upstream model server timed out"); the pieces keep it going.
    val body = JSONObject().put("model", writer.id).put("stream", true).put("max_tokens", NightShift.FRESH_TOKENS)
        .put("messages", JSONArray()
            .put(JSONObject().put("role", "system").put("content", QualityMath.FRESH_SYSTEM))
            .put(JSONObject().put("role", "user").put("content", prompt)))
    // Thinking off: with it, Qwen3.8 thought for 50,000 characters and never got to the tasks.
    Tools.thinking(body, Tools.thinkingMode(c, writer.id), on = false)
    var written = 0
    var shown = 0L
    val done = Work.labelled("Writing a new Quality set") { c.streamChat(body, { content, reasoning ->
        written += content.length + reasoning.length
        val now = System.currentTimeMillis()
        if (now - shown > 1500) {
            shown = now
            _fresh.value = "Writing: ${writer.name} is writing the tasks (${written / 1000}k characters)…"
        }
    }, { freshStop }) }
    if (!done.ended) throw MediaException("the answer stopped before its end; try again")
    return done.content
}

/**
 * The models' newest grades per task in the set a new one renews (5.8.101): the average, and over how many models.
 * For the writer's prompt, so it sees which kinds have become too easy.
 */
internal fun Tests.taskResults(): Map<String, Pair<Double, Int>> {
    val base = freshBase() ?: freshFallback()
    val seen = json("result_versions")
    val newest = _qualityHistory.value.filter { it.set == base.id && !it.average.isNaN() }.groupBy { it.model }.values.map { l -> l.maxBy { it.at } }
        .filter { r -> knownModels.firstOrNull { it.testKey == r.model }?.let { oldVersion(seen, "${base.id}:${r.model}", it) } != true }
    return base.tasks.filter { it.check.isBlank() }.mapNotNull { t ->
        val grades = newest.mapNotNull { it.perTask[t.id]?.takeIf { g -> !g.isNaN() } }
        if (grades.isEmpty()) null else t.id to (grades.average() to grades.size)
    }.toMap()
}

/**
 * [checker] checks the tasks [reply] holds (5.8.101): it works each one and says whether it is answerable and its
 * rubric right. Its reply; null when it couldn't be asked or its answer holds no verdicts (the log says so).
 */
internal fun Tests.checkTasks(c: DeviceClient, checker: ModelInfo, reply: String, again: Boolean = false, before: List<QualityTask> = emptyList()): String? = System.currentTimeMillis().let { began -> try {
    Tools.makeRoom(c, checker.id, Progress({ m, _ -> _fresh.value = "Checking: $m" }, { freshStop }))
    _fresh.value = "Checking: ${checker.name} works the new tasks through" + (if (before.isEmpty()) "" else ", and the ones before") + " (a few minutes)…"
    val body = JSONObject().put("model", checker.id).put("stream", true).put("max_tokens", NightShift.checkRoom(before)).put("seed", QUALITY_SEED)
        .put("messages", JSONArray()
            .put(JSONObject().put("role", "system").put("content", QualityMath.CHECK_SYSTEM))
            .put(JSONObject().put("role", "user").put("content", QualityMath.checkPrompt(reply, before))))
    Tools.sampling(body, checker.id, thinking = true)
    val done = Work.labelled("Checking a new Quality set") { c.streamChat(body, { _, _ -> }, { freshStop }) }
    // An answer that holds no verdicts is no check either (5.8.106: such tasks were "used unchecked").
    done.content.takeIf { done.ended && QualityMath.parseCheck(it).isNotEmpty() }
        ?: null.also { if (!userStopped(began, checker.id)) ApiLog.add("New Quality set: ${checker.name} gave no usable answer to the check" + QualityMath.checkNext(again), "Test", isProblem = true) }
} catch (e: Exception) {
    if (!userStopped(began, checker.id)) ApiLog.add("New Quality set: ${checker.name} couldn't check the tasks (${e.message})" + QualityMath.checkNext(again), "Test", isProblem = true)
    null
} }

/**
 * The check ended because you stopped it (5.8.144): by "Stop writing the set", or since [began] by Interrupt or by
 * unloading a model yourself. Then the making of the set ends: until now only the first counted, and the other two
 * were taken for a failed check, asked once more and then put to the next model (28 Dec 2026, twice).
 * Unloading another model than [model] is no stop of this.
 */
private fun Tests.userStopped(began: Long, model: String): Boolean {
    if (!freshStop && UserStop.since(began, model)) freshStop = true
    return freshStop
}

/** The tasks in use before that [p]'s new ones would give way to: the checker looks at them too (5.8.146). */
internal fun Tests.beforeOf(p: Tests.FreshPart): List<QualityTask> =
    p.tasks.ifEmpty { (freshBase() ?: freshFallback()).tasks.filter { it.check.isBlank() } }

/** A new Quality set is being written or checked on the phone ([text]: the page's line). */
internal fun freshMaking(text: String?): Boolean = text?.startsWith("Writing") == true || text?.startsWith("Checking") == true

/**
 * The tasks of [tasks] the second model found a real fault in ([check], its reply; null or unreadable: none), with
 * its reason. One line for the log says what the check did.
 */
internal fun Tests.checkedOut(tasks: List<QualityTask>, by: String, check: String?, checker: String): Map<String, String> {
    if (check == null) {
        ApiLog.add("Quality set: $by's tasks weren't checked by a second model" + (if (checker.isBlank()) " (none with Quality results beside it, or a NAS agent before 2.9.40)" else " ($checker gave no answer)"), "Test")
        return emptyMap()
    }
    val verdicts = QualityMath.parseCheck(check)
    if (verdicts.isEmpty()) {
        ApiLog.add("Quality set: $checker's check of $by's tasks couldn't be read (it should be a JSON list); the tasks are used unchecked", "Test")
        return emptyMap()
    }
    val bad = tasks.mapNotNull { t -> verdicts[t.id]?.takeIf { !it.first }?.let { t.id to it.second } }.toMap()
    ApiLog.add("Quality set: $checker checked $by's ${count(tasks.size, "task")}: ${tasks.size - bad.size} fine" +
        (if (bad.isEmpty()) "" else ", ${bad.size} not used (" + bad.entries.joinToString("; ") { (id, why) -> "$id: ${why.ifBlank { "no reason given" }}" } + ")"), "Test")
    return bad
}

/**
 * A fresh set from a model's reply (phone or NAS): kept and chosen; the text to show. [ids]: the tasks it wrote
 * anew (an update task by task); null: a whole set. [check]: the second model's reply about these tasks (5.8.101);
 * a task it found a real fault in isn't used: the one before stays.
 */
fun Tests.keepFresh(reply: String, by: String, ids: List<String>? = null, base: String? = null, check: String? = null, checker: String = ""): String {
    // 5.8.106: tasks no second model worked through aren't used (until then they were, "unchecked": on 24 Dec 2026 a
    // set went into a 12-model test that way). And the log says what became of every reply, also when nothing was kept
    // (22:35 that day the page said why, the log nothing).
    // 5.8.144: a reply no tasks can be read from is said as that, with the reason, whether or not it was checked
    // (it isn't checked any more: nothing in it to check).
    val unusable = QualityMath.parseFresh(reply, if (ids != null) 1 else QualityMath.GRADED.size - 2) == null
    val said = if (unusable) QualityMath.freshUnusable(by, reply, whole = ids == null)
        else if (check == null || QualityMath.parseCheck(check).isEmpty()) QualityMath.unchecked(by, checker) else keepChecked(reply, by, ids, base, check, checker)
    if (!QualityMath.freshKept(said)) ApiLog.add("Quality set: nothing new kept. $said", "Test", isProblem = true)
    // 5.8.152: of a reply no task could be read from, the log keeps how it began and ended (it holds test tasks, nothing of yours).
    if (unusable && reply.withoutThinking().isNotBlank()) ApiLog.add("Quality set: $by's unusable reply " + QualityMath.excerpt(reply), "Test")
    return said
}

private fun Tests.keepChecked(reply: String, by: String, ids: List<String>?, base: String?, check: String?, checker: String): String {
    val key = knownModels.firstOrNull { it.name == by || it.testKey == by }?.testKey ?: by
    if (ids != null) {
        val now = (freshBase() ?: freshFallback()).id
        if (base != null && base != now && prefs.getString("fresh_parent_$now", null) != base) {
            ApiLog.add("Quality test: $by's tasks were written for a set that has since been replaced: not used", "Test")
            return "$by's renewed tasks came for an earlier Quality set: not used."
        }
        val all = QualityMath.parseFresh(reply, min = 1)
            ?: return QualityMath.freshUnusable(by, reply, whole = false)
        val bad = checkedOut(all, by, check, checker)
        val tasks = all.filter { it.id !in bad }
        // 5.8.146: the checker looked at the tasks before as well. One with a fault of its own stays here all the same
        // (this set's results hold its grades); it is said, and a whole new set leaves it out.
        val alsoBad = QualityMath.afterFault(bad.keys, bad.keys, QualityMath.parseCheck(check.orEmpty())).second
        if (alsoBad.isNotEmpty()) ApiLog.add("Quality set: $checker found a fault in the task before as well (" + alsoBad.entries.joinToString("; ") { (id, why) -> "$id: $why" } + "): it stays in this set; a whole new set leaves it out", "Test", isProblem = true)
        val also = if (alsoBad.isEmpty()) "" else " The task before has a fault too (${alsoBad.keys.joinToString(", ")}): it stays in this set; a whole new Quality set leaves it out."
        if (tasks.isEmpty()) return "$checker found a fault in each of $by's new tasks (${bad.keys.joinToString(", ")}): they stay as they are. The log has the reasons.$also"
        val (set, n) = addFreshPart(tasks.map { it.copy(by = key) }, by, ids.filter { it !in bad })
        ApiLog.add("Quality test: $by wrote $n of ${ids.size} task(s) of the Quality set anew (${set.title})", "Test")
        if (n == 0) return "$by's reply matched none of its tasks: they stay as they are."
        return "$by (the best at ${if (n != 1) "these $n tasks" else "this task"}) wrote ${if (n != 1) "them" else "it"} anew and grades ${if (n != 1) "them" else "it"} from now on" +
            (if (n < ids.size) "; ${ids.size - n} stay as they were" + (if (bad.isEmpty()) "." else " ($checker found a fault in ${bad.keys.joinToString(", ")}).") else ".") + also
    }
    val written = QualityMath.parseFresh(reply)
        ?: return QualityMath.freshUnusable(by, reply, whole = true)
    // A task the second model found a fault in gives way to the one of the same kind in the set before (same id).
    val bad = checkedOut(written, by, check, checker)
    // It keeps its own writer: a task without one named was its set's author's, not the new writer's.
    val baseSet = freshBase() ?: freshFallback()
    val baseBy = knownModels.firstOrNull { it.name == baseSet.by || it.testKey == baseSet.by }?.testKey.orEmpty()
    val before = baseSet.tasks.filter { it.check.isBlank() }.associateBy { it.id }.mapValues { (_, o) -> if (o.by.isBlank()) o.copy(by = baseBy) else o }
    // 5.8.146: the task before was checked too. With a fault of its own it doesn't stay: the set goes without that kind.
    // Only while the set is still the one whose tasks the checker was given ([base]; unknown: a job of before 5.8.146,
    // which sent none): a verdict on another set's task of the same kind says nothing of this one.
    val (stays, gone) = QualityMath.afterFault(bad.keys, before.keys, if (base == null || base == baseSet.id) QualityMath.parseCheck(check.orEmpty()) else emptyMap())
    gone.filterValues { it.isNotEmpty() }.takeIf { it.isNotEmpty() }?.let { g ->
        ApiLog.add("Quality set: $checker found a fault in the task before as well (" + g.entries.joinToString("; ") { (id, why) -> "$id: $why" } + "): the set goes without " + (if (g.size == 1) "that kind" else "those kinds"), "Test", isProblem = true)
    }
    val tasks = written.mapNotNull { t -> if (t.id in bad) before[t.id]?.takeIf { t.id in stays } else t.copy(by = key) }
    if (tasks.none { it.id !in bad }) return "$checker found a fault in each of $by's new tasks: no new set. The log has the reasons."
    val set = addFreshSet(tasks, by)
    val mine = tasks.count { it.id !in bad }
    ApiLog.add("Quality test: a new Quality set by $by (${set.title}): ${tasks.size} graded tasks" + (if (mine < tasks.size) " ($mine new, ${tasks.size - mine} kept from the set before)" else "") + " + ${set.tasks.size - tasks.size} checked by the app", "Test")
    return "A new Quality set: $mine ${if (mine == 1) "task" else "tasks"} by $by and ${set.tasks.size - tasks.size} harder ones the app checks. Chosen for the next quality tests; the Reference stays for comparing over time." +
        QualityMath.faultSaid(checker, stays, gone)
}

/**
 * Tasks written anew into the chosen Quality set: in place while it has no grades yet and is under a day old (the
 * other writers of the same update come in a little later), else as a new set with the rest of its tasks kept.
 */
internal fun Tests.addFreshPart(tasks: List<QualityTask>, by: String, ids: List<String>): Pair<QualitySet, Int> {
    val base = freshBase() ?: return addFreshSet(tasks, by) to tasks.size
    val byId = tasks.associateBy { it.id }
    val spare = ArrayDeque(tasks.filter { it.id !in ids })
    var n = 0
    val replaced = base.tasks.map { t ->
        if (t.id !in ids) t else ((byId[t.id] ?: spare.removeFirstOrNull()?.copy(id = t.id))?.let { new ->
            n++
            new.copy(title = new.title.ifBlank { t.title })
        } ?: t)
    }
    if (n == 0) return base to 0
    val now = System.currentTimeMillis()
    // A set with grades keeps its id and its other results: the renewed tasks become gaps, which each model then
    // answers alone (Gaps, tonight), graded by the task's writer; the other tasks' grades stay.
    if (_qualityHistory.value.any { it.set == base.id && !it.average.isNaN() }) {
        val ids2 = base.tasks.filter { it.id in ids && replaced.first { r -> r.id == it.id } != it }.map { it.id }.toSet()
        val set = base.copy(tasks = replaced)
        rememberKinds(base)
        markRenewed(set.id, ids2)
        prefs.edit().putString("quality_sets", JSONArray(listOf(QualityMath.setJson(set))).toString())
            .putString("quality_set", set.id).remove("fresh_queued").apply()
        _sets.value = listOf(set)
        return set to n
    }
    // Always a new id (a test queued meanwhile with the old tasks lands on the old set, not a mixed one); while the
    // set before had no grades yet and is under a day old, it's the same update's next part: its date stays.
    val fresh = _qualityHistory.value.none { it.set == base.id } && now - base.made < 86_400_000L
    val day = java.time.Instant.ofEpochMilli(if (fresh) base.made else now).atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.ENGLISH))
    val set = QualitySet("fresh$now", "Quality, $day", if (fresh) base.made else now, "the best per task",
        if (fresh) replaced else replaced.filter { it.check.isBlank() } + QualityGen.tasks(now))
    // The parts of one update name the set they renew: the newer set counts as that one too.
    val root = prefs.getString("fresh_parent_${base.id}", null)?.takeIf { fresh } ?: base.id
    keepSetBefore(set.id, part = fresh)
    rememberKinds(base)
    prefs.edit().putString("quality_sets", JSONArray(listOf(QualityMath.setJson(set))).toString())
        .putString("quality_set", set.id).putString("fresh_parent_${set.id}", root).remove("fresh_queued").apply()
    _sets.value = listOf(set)
    return set to n
}

/**
 * Once a month by itself: with the night shift on, a fresh set is put in tonight's queue when the newest one is
 * older than 30 days (or there is none yet but the reference set has become too easy). Asked at most every two days.
 */
fun Tests.autoFresh(models: List<ModelInfo>, nightOn: Boolean) {
    if (!nightOn) return
    val now = System.currentTimeMillis()
    if (now - prefs.getLong("fresh_queued", 0L) < 2 * 86_400_000L) return
    // Counted from the last renewal, whole or by a task (5.8.47): a set renewed task by task keeps its date, so it
    // counted as due again right after each automatic renewal.
    val newest = _sets.value.maxOfOrNull { lastRenewal(it) }
    val ref = _qualityHistory.value.filter { it.set == QualityMath.REFERENCE }.groupBy { it.model }.mapValues { (_, l) -> l.maxBy { it.at } }.values.toList()
    val due = if (newest == null) QualityMath.tooEasy(ref) else now - newest > FRESH_MS
    if (!due) return
    val judge = bestModel(models) ?: return
    prefs.edit().putLong("fresh_queued", now).apply()
    makeFreshSet(judge, night = true, models = models)
}

/**
 * The best model by quality (not the fastest): the best grade in the current Quality set, else in the Reference,
 * among the chat models on the Tiiny; without results, the recommended reviewer. It writes the Quality set.
 */
fun Tests.bestModel(models: List<ModelInfo>): ModelInfo? = bestModels(models).firstOrNull() ?: Recs.reviewer(models)

/**
 * The Reference's grader, kept (not the best model of the day): its grades compare over months only with one
 * grader. The first time it's the one that graded most Reference results so far (else the best model); after that
 * it changes only when you choose another, or when it's no longer on the Tiiny (then the best model, not kept).
 */
fun Tests.referenceGrader(models: List<ModelInfo>): ModelInfo? {
    val chats = testable(models)
    val kept = prefs.getString("reference_grader", "").orEmpty()
    if (kept.isNotBlank()) return chats.firstOrNull { it.testKey == kept } ?: bestModel(models)
    val most = _qualityHistory.value.filter { it.set == QualityMath.REFERENCE && it.judge != CHECKED_BY && !it.average.isNaN() }
        .groupingBy { it.judge }.eachCount().entries.sortedByDescending { it.value }
        .firstNotNullOfOrNull { (j, _) -> chats.firstOrNull { it.testKey == j } }
    return (most ?: bestModel(models))?.also { setReferenceGrader(it) }
}

fun Tests.setReferenceGrader(m: ModelInfo) = prefs.edit().putString("reference_grader", m.testKey).apply()

/** Who grades [setId]: the kept Reference grader for the Reference, the best model by quality for a Quality set. */
fun Tests.graderFor(setId: String, models: List<ModelInfo>): ModelInfo? =
    if (setId == QualityMath.REFERENCE) referenceGrader(models) else bestModel(models)

/**
 * The grader for the grader's own answers, when the grader is among the tested ones: the best model by quality
 * after it (null: none known, then it grades itself, said in the result).
 */
fun Tests.secondGrader(models: List<ModelInfo>, judge: ModelInfo, tested: List<ModelInfo>): ModelInfo? =
    if (tested.none { it.id == judge.id }) null else bestModels(models).firstOrNull { it.id != judge.id }

/**
 * True: the result kept under [key] ("<set>:<testKey>", "translate:<testKey>") was measured with an older version of
 * [m] than the one on the Tiiny now (5.8.102). Such a result is still shown, and said to be out of date, but it
 * decides nothing: no place in a ranking, no grader, no writer, no "Translates". [seen]: the versions kept with results.
 */
internal fun oldVersion(seen: JSONObject, key: String, m: ModelInfo): Boolean =
    m.versionLabel.isNotBlank() && seen.has(key) && seen.optString(key) != m.versionLabel

/**
 * The hardest test with results, and its models with their grades, best first (5.8.102): the newest Quality set
 * that has results for at least two installed chat models, else the one before, else the Reference. Before, the
 * newest set with any result decided, so a new set tested with one model hid every other model (23 Dec 2026: a new
 * set went unchecked because DaisyRose stood alone in it). A result from an older version of its model doesn't count.
 */
internal fun Tests.hardestGraded(models: List<ModelInfo>): Pair<String, List<Pair<ModelInfo, Double>>>? {
    val chats = testable(models)
    val seen = json("result_versions")
    // The set before the newest counts too (5.8.115): only one set is ever kept in _sets, and the one before is kept
    // apart (setBefore). Without it a new set no model had run yet sent everything straight to the Reference (26 Dec
    // 2026: "Chat, fast" changed its pick the moment a new set arrived), though this comment and the Guide said otherwise.
    return QualityMath.hardest((_sets.value.map { it.id } + listOfNotNull(setBefore()?.id) + QualityMath.REFERENCE).distinct()) { set ->
        _qualityHistory.value.filter { it.set == set && !it.average.isNaN() }.groupBy { it.model }
            .mapValues { (_, l) -> l.maxBy { it.at }.average }
            .mapNotNull { (name, avg) -> chats.firstOrNull { it.testKey == name }?.takeIf { !oldVersion(seen, "$set:$name", it) }?.let { it to avg } }
            .sortedWith(compareByDescending<Pair<ModelInfo, Double>> { it.second }.thenBy { it.first.testKey })
    }
}

/** The models with grades, best first, by the hardest test with results ([hardestGraded]); empty: fewer than two anywhere. */
internal fun Tests.bestModels(models: List<ModelInfo>): List<ModelInfo> = hardestGraded(models)?.second?.map { it.first }.orEmpty()

/**
 * Who grades a job of [set], in words for the log (5.8.44: it named the set's grader alone, also where each task is
 * graded by the model best at it).
 */
internal fun Tests.gradedBy(set: QualitySet, grader: ModelInfo): String {
    val own = taskGraders(set, knownModels)
    val open = set.tasks.count { it.check.isBlank() }
    return when {
        own.isEmpty() -> "by ${grader.name}"
        own.size >= open -> "per task by the model best at it"
        else -> "per task by the model best at it; the other tasks by ${grader.name}"
    }
}

/** For the log: a job for the night starts at once while the night shift's hours are on (5.8.44: it said "tonight"). */
internal fun Tests.queuedSaid(): String =
    if (NightShift.openNow(Store(app).load())) "queued for the night shift (its hours are on now: it starts when the Tiiny is free)" else "queued for tonight"

/** A quality job for the NAS, with each task's own grader where the set names one (taskGraders). */
internal fun Tests.qSpec(
    models: List<ModelInfo>, judge: ModelInfo, set: QualitySet = QualityMath.REFERENCE_SET, again: QualityRaw? = null,
    judge2: ModelInfo? = null,
) = NightShift.qualitySpec(models, judge, set, again, judge2, taskGraders(set, knownModels))

/**
 * The models best at one task of a set, best first: by their newest grade in that task, ties by their overall
 * grade in the set; the translation task by the Translate test (5.8.129). Only chat models on the Tiiny.
 */
internal fun Tests.bestAtTask(models: List<ModelInfo>, setId: String, task: QualityTask): List<ModelInfo> = scoresAtTask(models, setId, task).map { it.first }

/**
 * The chat models on the Tiiny by their mark in the Translate test, best first (the grader menu's figures: a result
 * measured before its model was updated doesn't count). Empty: none has a mark that counts.
 */
internal fun Tests.translateRanked(models: List<ModelInfo>): List<Pair<ModelInfo, Double>> {
    val chats = testable(models)
    val old = translateOld(models)
    return TranslateTest.table(TranslateTest.counting(_translateHistory.value) { ModelFresh.updated(it) })
        .filter { !it.mark.isNaN() && it.id !in old }
        .mapNotNull { m -> chats.firstOrNull { it.id == m.id }?.let { it to m.mark } }
}

/** [bestAtTask] with each model's grade in that task (the same records the ranking used). */
internal fun Tests.scoresAtTask(models: List<ModelInfo>, setId: String, task: QualityTask): List<Pair<ModelInfo, Double>> {
    val translation = QualityMath.isTranslation(task.id, task.title)
    return QualityMath.bestBy(translation, ownScoresAtTask(models, setId, task.id), if (translation) translateRanked(models) else emptyList())
}

/** Each model's newest grade in one task of a set, best first. */
internal fun Tests.ownScoresAtTask(models: List<ModelInfo>, setId: String, taskId: String): List<Pair<ModelInfo, Double>> {
    val chats = testable(models)
    val seen = json("result_versions")
    return _qualityHistory.value.filter { it.set == setId && !it.average.isNaN() }.groupBy { it.model }
        .mapValues { (_, l) -> l.maxBy { it.at } }.values
        .filter { r -> r.perTask[taskId]?.isNaN() == false }
        .sortedWith(compareByDescending<QualityRecord> { it.perTask.getValue(taskId) }.thenByDescending { it.average })
        .mapNotNull { r -> chats.firstOrNull { it.testKey == r.model }?.takeIf { !oldVersion(seen, "$setId:${r.model}", it) }?.let { it to r.perTask.getValue(taskId) } }
}

/**
 * Who grades each task of a Quality set: the model that wrote it (the best at it), when it's on the Tiiny; its own
 * answer by the second best at that task (else the best model after it). Tasks not in the map: the set's grader.
 */
fun Tests.taskGraders(set: QualitySet, models: List<ModelInfo>): Map<String, Pair<ModelInfo, ModelInfo?>> {
    if (set.id == QualityMath.REFERENCE || set.id == QualityMath.QUICK || QualityMath.isApart(set.id)) return emptyMap()
    val chats = testable(models)
    return set.tasks.filter { it.check.isBlank() && it.by.isNotBlank() }.mapNotNull { t ->
        val author = chats.firstOrNull { it.testKey == t.by } ?: return@mapNotNull null
        val second = bestAtTask(models, set.id, t).firstOrNull { it.id != author.id }
            ?: bestModels(models).firstOrNull { it.id != author.id }
        t.id to (author to second)
    }.toMap()
}

// ---------- the switches: tests that run by themselves on the NAS ----------

/**
 * The chosen writer of the next Quality set; null: automatic (task by task). Any chat model on the Tiiny (5.8.128;
 * before, only 1st and 2nd place of the hardest test with results, 3rd when close).
 */
fun Tests.freshWriter(models: List<ModelInfo>): ModelInfo? =
    prefs.getString("fresh_writer", "").orEmpty().takeIf { it.isNotBlank() }?.let { id -> testable(models).firstOrNull { it.id == id } }

fun Tests.setFreshWriter(id: String) = prefs.edit().putString("fresh_writer", id).apply()

/** True: the chosen writer writes the whole set; false: only where there's no clear best (ties, the first set). */
fun Tests.freshWhole(): Boolean = prefs.getBoolean("fresh_whole", false)

fun Tests.setFreshWhole(on: Boolean) = prefs.edit().putBoolean("fresh_whole", on).apply()
