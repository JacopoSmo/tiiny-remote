package app.tiinyremote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Tests → Translate test (5.8.96): which models really translate well, measured on your own Tiiny. Each ticked model
 * translates the app's fixed texts (TranslateTexts: one to three sentences, four rising levels and literary prose) in every direction
 * between the languages you pick (up to five: 20 directions), with the Translate page's own prompt. Then a grader
 * marks each direction's translations against the app's key (what must be right), 0 to 10 each. The grader's own
 * translations go to a second grader where one is known. The three best by the table carry "Translates" in Models.
 */
object TranslateTest {
    /** How many languages one test takes: every direction runs, so five are 20 directions and up to 100 translations a model (five texts where the language has a prose passage). */
    const val MOST = 5

    /** Tokens for one translation of one to three sentences, and for one direction's marks. */
    const val ROOM = 600

    /** How many models carry "Translates" in Models: the best by the table. */
    const val TOP = 3

    const val GRADE_SYSTEM = "You grade translations strictly and fairly. Reply with JSON only."

    /** The grader's instruction; {language} is the target language. Sent to the NAS agent too, so both ask the same. */
    const val GRADE_SCALE = "Give each translation a mark from 0 to 10. 10: everything under \"Must get right\" is right, and it reads " +
        "naturally in {language}. 7: the meaning is right, the wording is clumsy. 4: part of the meaning is lost or wrong. " +
        "0: the meaning is lost, or it is not in {language}. Reply with JSON only, one entry per number, like " +
        "{\"1\": {\"mark\": 8, \"why\": \"a few words\"}}."

    /** Every direction between [langs]: 2 languages are 2 directions, 5 are 20. */
    fun pairs(langs: List<String>): List<Pair<String, String>> = langs.flatMap { a -> langs.filter { it != a }.map { a to it } }

    /** The grader's prompt for one direction. [items]: (the source text, what must be right, the translation). */
    fun gradePrompt(src: String, dst: String, items: List<Triple<String, String, String>>): String =
        (listOf("Source language: $src. Target language: $dst.", "") +
            items.flatMapIndexed { n, (text, key, got) -> listOf("${n + 1}. Source: $text", "   Must get right: $key", "   Translation: $got", "") } +
            GRADE_SCALE.replace("{language}", dst)).joinToString("\n")

    /** The marks for items 1..[n] from the grader's answer: (0 to 10 or null, a few words why) each. */
    fun parseMarks(reply: String, n: Int): List<Pair<Double?, String>> {
        fun mark(v: Any?): Double? = (when (v) {
            is Number -> v.toDouble()
            is String -> v.trim().toDoubleOrNull()
            else -> null
        })?.takeIf { it in 0.0..10.0 }
        val a = reply.indexOf('{')
        val b = reply.lastIndexOf('}')
        val o = if (a in 0 until b) runCatching { JSONObject(reply.substring(a, b + 1)) }.getOrNull() else null
        return (1..n).map { k ->
            when (val v = o?.opt(k.toString())) {
                is JSONObject -> mark(v.opt("mark")) to v.optString("why").take(200)
                null -> (Regex("\"?$k\"?\\s*:\\s*\\{[^{}]*?\"mark\"\\s*:\\s*\"?(\\d+(?:\\.\\d+)?)").find(reply)?.let { mark(it.groupValues[1]) }) to ""
                else -> mark(v) to ""
            }
        }
    }

    /** What the NAS agent needs to ask exactly as the app does (agent 2.9.37): texts, prompts and the scale. */
    fun spec(models: List<ModelInfo>, judge: ModelInfo, judge2: ModelInfo?, langs: List<String>): JSONObject = JSONObject()
        .put("models", JSONArray(models.map { JSONObject().put("id", it.id).put("name", it.name) }))
        .put("judge", JSONObject().put("id", judge.id).put("name", judge.name))
        .apply { if (judge2 != null) put("judge2", JSONObject().put("id", judge2.id).put("name", judge2.name)) }
        .put("langs", JSONArray(langs))
        .put("texts", JSONObject().apply { for (l in langs) put(l, JSONArray(TranslateTexts.TEXTS.getValue(l).map { JSONObject().put("text", it.text).put("key", it.key) })) })
        .put("systems", JSONObject().apply { for (l in langs) put(l, translateSystem(l)) })
        .put("grade_system", GRADE_SYSTEM).put("grade_scale", GRADE_SCALE).put("seed", QUALITY_SEED)

    fun fromNas(res: JSONObject, at: Long): List<TranslateRecord> {
        val a = res.optJSONArray("results") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { o ->
            val m = o.optJSONArray("marks") ?: JSONArray()
            val t = o.optJSONArray("texts") ?: JSONArray()
            val w = o.optJSONArray("whys") ?: JSONArray()
            TranslateRecord(at, o.optString("id"), o.optString("name"), OsSeen.of(res, at), "nas", o.optString("from"), o.optString("to"),
                (0 until m.length()).map { m.optDouble(it) }, o.optString("judge"), o.optString("judge_id"), o.optDouble("took"), o.optDouble("graded_s"),
                (0 until t.length()).map { t.optString(it) }, (0 until w.length()).map { w.optString(it) })
        }
    }

    fun failedOnNas(res: JSONObject): String = res.optJSONArray("errors")?.let { a -> (0 until a.length()).joinToString("; ") { a.optString(it) } }.orEmpty()

    /**
     * A model as the table ranks it: [mark] is the mean of its marks in the first four levels (prose stays out), over
     * the newest result of each direction it didn't grade itself ([counted] of [directions]). NaN: nothing counts.
     */
    data class ModelMark(
        val id: String, val name: String, val mark: Double, val levels: List<Double>, val directions: Int,
        val langs: List<String>, val judges: List<String>, val at: Long, val took: Double, val os: String, val counted: Int = directions,
    )

    private fun mean(l: List<Double>) = l.filter { !it.isNaN() }.let { if (it.isEmpty()) Double.NaN else it.average() }

    /**
     * The results measured since the model was last updated ([updatedAt], ms; 0: never seen updated). 5.8.106: after an
     * update, running only some directions again made the model's older directions count once more.
     */
    fun counting(history: List<TranslateRecord>, updatedAt: (String) -> Long): List<TranslateRecord> = history.filter { it.at >= updatedAt(it.id) }

    /**
     * The table, best first: per model the newest result of each direction. A direction the model graded itself
     * doesn't count (5.8.97: DaisyRose led the table with 9.9 on two directions it had marked itself); a model with
     * nothing that counts comes last, without a mark.
     */
    fun table(history: List<TranslateRecord>): List<ModelMark> = history.groupBy { it.id }.map { (id, all) ->
        val l = all.groupBy { it.from to it.to }.values.map { d -> d.maxBy { it.at } }
        val fair = l.filter { !it.own }
        ModelMark(
            id, l.maxBy { it.at }.name, mean(fair.flatMap { it.marks.take(TranslateTexts.MARKED) }),
            TranslateTexts.LEVELS.indices.map { n -> mean(fair.mapNotNull { it.marks.getOrNull(n) }) },
            l.size, l.flatMap { listOf(it.from, it.to) }.distinct().sorted(), l.map { it.judge }.distinct().sorted(), l.maxOf { it.at },
            l.sumOf { r -> listOf(r.took, r.gradedS).filter { it.isFinite() }.sum() }, l.maxBy { it.at }.os, fair.size,
        )
    }.sortedWith(compareBy<ModelMark> { it.mark.isNaN() }.thenByDescending { it.mark }.thenBy { it.name.lowercase() })

    /** The ids of the [TOP] best models; null: no model has a mark that counts (then every chat model counts as before). */
    fun top(history: List<TranslateRecord>): Set<String>? = table(history).filter { !it.mark.isNaN() }.takeIf { it.isNotEmpty() }?.take(TOP)?.map { it.id }?.toSet()

    fun f(v: Double): String = n1(v)

    fun summary(list: List<TranslateRecord>): String = if (list.isEmpty()) "Translate test: nothing was graded." else
        "Translate test, ${count(list.map { it.id }.distinct().size, "model")}, ${count(list.map { it.from to it.to }.distinct().size, "direction")}:\n" +
            table(list).joinToString("\n") {
                "${it.name}: " + (if (it.mark.isNaN()) "graded only by itself, so not ranked" else "${f(it.mark)}/10 (" +
                    TranslateTexts.LEVELS.indices.filter { n -> !it.levels[n].isNaN() }.joinToString(", ") { n -> "${TranslateTexts.LEVELS[n]} ${f(it.levels[n])}" } + ")")
            }
}

/**
 * Which models carry "Translates" (Models, the Store): the best three of the Translate test, kept here so a model's
 * labels can be asked without the test's history at hand. Until a result exists every chat model carries it, as before.
 */
object TranslateTop {
    @Volatile var ids: Set<String>? = null

    fun has(id: String): Boolean = ids?.contains(id) ?: true
}

/** One direction of one model: the marks of its texts, one per level (NaN: not graded), and what it wrote. */
data class TranslateRecord(
    val at: Long, val id: String, val name: String, val os: String, val by: String, val from: String, val to: String,
    val marks: List<Double>, val judge: String, val judgeId: String = "", val took: Double = Double.NaN, val gradedS: Double = Double.NaN,
    val texts: List<String> = emptyList(), val whys: List<String> = emptyList(),
) {
    /** The direction's mark: the first four levels (prose stays out). */
    val mark: Double get() = marks.take(TranslateTexts.MARKED).filter { !it.isNaN() }.let { if (it.isEmpty()) Double.NaN else it.average() }

    /** Graded by the model itself (no second grader was known): shown, but it doesn't count in the table. */
    val own: Boolean get() = if (judgeId.isNotBlank()) judgeId == id else judge == name

    /** The idiom or hard-case text of this source language isn't confirmed by a speaker or a second source. */
    val unreviewed: Boolean get() = TranslateTexts.TEXTS[from]?.any { !it.reviewed } == true

    fun line(): String = "$name, $from → $to: ${TranslateTest.f(mark)}/10 (" + marks.joinToString(", ") { TranslateTest.f(it) } + "), graded by " + if (own) "itself (doesn't count in the table)" else judge

    /** The log's line: the marks, and what the model wrote where a mark is 4 or less (to see what went wrong). */
    fun logLine(): String = line() + marks.indices.filter { marks[it] <= 4.0 }.joinToString("") { n ->
        "\n  ${TranslateTexts.LEVELS.getOrElse(n) { "Level ${n + 1}" }} ${TranslateTest.f(marks[n])}: " +
            listOfNotNull(whys.getOrNull(n)?.ifBlank { null }, texts.getOrNull(n)?.ifBlank { null }?.let { "wrote \"${it.take(200)}\"" }).joinToString("; ")
    }

    fun json(): JSONObject = JSONObject().put("at", at).put("id", id).put("name", name).put("os", os).put("by", by).put("from", from).put("to", to)
        .put("marks", JSONArray(marks.map { if (it.isNaN()) JSONObject.NULL else it })).put("judge", judge).put("judge_id", judgeId)
        .putNum("took", took).putNum("graded_s", gradedS)

    companion object {
        fun from(o: JSONObject): TranslateRecord {
            val m = o.optJSONArray("marks") ?: JSONArray()
            return TranslateRecord(
                o.optLong("at"), o.optString("id"), o.optString("name"), o.optString("os"), o.optString("by", "phone").ifBlank { "phone" },
                o.optString("from"), o.optString("to"), (0 until m.length()).map { m.optDouble(it) }, o.optString("judge"), o.optString("judge_id"),
                o.optDouble("took"), o.optDouble("graded_s"),
            )
        }
    }
}

/**
 * The Translate test of [models] on the phone: each loaded in turn for its translations, then the grader ([judge];
 * [judge2] for the grader's own translations) marks them. Your models are loaded back at the end.
 */
fun Tests.translateBatch(models: List<ModelInfo>, langs: List<String>, judge: ModelInfo, judge2: ModelInfo?) {
    val pairs = TranslateTest.pairs(langs)
    if (models.isEmpty() || pairs.isEmpty() || _translate.value?.startsWith("Testing") == true) return
    if (!deviceBusy.compareAndSet(false, true)) { note("The Tiiny is busy with a job: run the test when it's done."); return }
    NpuGate.testing = true
    translateStop = false
    _translate.value = "Testing…"
    Background.set(app, "translate", "Translate test · " + count(models.size, "model"))
    scope.launch {
        try {
            _translate.value = withContext(Dispatchers.IO) {
                val c = client().also { translateClient = it }
                val before = Tools.runningIds(c)
                val unloaded = LinkedHashSet<String>()
                val p = Progress({ m, _ -> _translate.value = "Testing: $m…" }, { translateStop })
                val answers = LinkedHashMap<Triple<String, String, String>, Pair<List<String>, Double>>() // (model, from, to) → what it wrote, seconds
                val done = ArrayList<TranslateRecord>()
                val missed = ArrayList<String>()
                // Each model alone on the Tiiny, as on the NAS (5.8.97): until then only as much was unloaded as the model
                // needed, so a phone run had eight other models beside it (89% and 97% of the NPU, 22 Dec 2026).
                fun load(m: ModelInfo, said: String) {
                    for (id in Tools.runningIds(c, log = false)) if (id != m.id) {
                        _translate.value = "Testing: ${said}unloading ${id.substringAfterLast('/')}…"
                        Tools.stop(c, id)
                        unloaded += id
                    }
                    if (m.id !in Tools.runningIds(c, log = false)) {
                        _translate.value = "Testing: ${said}loading ${m.name}…"
                        unloaded += Tools.makeRoom(c, m.id, p)
                        if (m.id !in Tools.runningIds(c, log = false)) throw MediaException("it didn't load")
                    }
                }
                try {
                    for ((i, m) in models.withIndex()) {
                        if (translateStop) break
                        val at = if (models.size > 1) "model ${i + 1} of ${models.size}, " else ""
                        try {
                            load(m, at)
                            Work.labelled("Translate test: ${m.name}") {
                                for ((k, pair) in pairs.withIndex()) {
                                    if (translateStop) break
                                    val (a, b) = pair
                                    _translate.value = "Testing: $at${m.name}: $a to $b (${k + 1} of ${pairs.size})…"
                                    val began = System.currentTimeMillis()
                                    var why = ""
                                    val got = TranslateTexts.TEXTS.getValue(a).map { t ->
                                        if (translateStop) "" else try {
                                            Tools.chatOnce(c, m.id, translateSystem(b), t.text, TranslateTest.ROOM, timeoutSec = 300, seed = QUALITY_SEED, temperature = 0.0)
                                        } catch (e: Exception) { why = e.message.orEmpty(); "" }
                                    }
                                    if (translateStop) break
                                    if (got.all { it.isBlank() }) throw MediaException("$a to $b: ${why.ifBlank { "no answer" }}")
                                    answers[Triple(m.id, a, b)] = got to (System.currentTimeMillis() - began) / 1000.0
                                }
                            }
                        } catch (e: Exception) {
                            if (!translateStop) { missed += m.name; ApiLog.add("Translate test, ${m.name}: ${e.message}", "Test", isProblem = true) }
                        }
                    }
                    for (g in listOfNotNull(judge, judge2)) {
                        val mine = answers.keys.filter { (id, _, _) -> (if (id == judge.id && judge2 != null) judge2 else judge).id == g.id }
                        if (mine.isEmpty() || translateStop) continue
                        try {
                            load(g, "${g.name} grades: ")
                            Work.labelled("Translate test: ${g.name} grades") {
                                for ((k, key) in mine.withIndex()) {
                                    if (translateStop) break
                                    val (id, a, b) = key
                                    val m = models.first { it.id == id }
                                    _translate.value = "Testing: ${g.name} grades ${m.name}, $a to $b (${k + 1} of ${mine.size})…"
                                    val (got, took) = answers.getValue(key)
                                    val src = TranslateTexts.TEXTS.getValue(a)
                                    val asked = got.indices.filter { got[it].isNotBlank() }
                                    val prompt = TranslateTest.gradePrompt(a, b, asked.map { Triple(src[it].text, src[it].key, got[it]) })
                                    val began = System.currentTimeMillis()
                                    var marks = emptyList<Pair<Double?, String>>()
                                    var why = ""
                                    // An answer without one readable mark is asked for once more.
                                    for (again in 0..1) {
                                        if (translateStop) break
                                        marks = try {
                                            TranslateTest.parseMarks(Tools.chatOnce(c, g.id, TranslateTest.GRADE_SYSTEM, prompt, TranslateTest.ROOM, timeoutSec = 300, seed = QUALITY_SEED, temperature = 0.0), asked.size)
                                        } catch (e: Exception) { why = e.message.orEmpty(); emptyList() }
                                        if (marks.any { it.first != null }) break
                                    }
                                    if (translateStop) break
                                    // An item the answer held no mark for is asked again by itself, once (5.8.100).
                                    if (marks.any { it.first != null }) marks = asked.indices.map { k2 ->
                                        marks.getOrNull(k2)?.takeIf { it.first != null } ?: if (translateStop) (null to "") else try {
                                            val n = asked[k2]
                                            TranslateTest.parseMarks(Tools.chatOnce(c, g.id, TranslateTest.GRADE_SYSTEM, TranslateTest.gradePrompt(a, b, listOf(Triple(src[n].text, src[n].key, got[n]))),
                                                TranslateTest.ROOM, timeoutSec = 300, seed = QUALITY_SEED, temperature = 0.0), 1)[0]
                                        } catch (e: Exception) { null to "" }
                                    }
                                    if (marks.none { it.first != null }) {
                                        missed += "${m.name}, $a to $b (not graded)"
                                        ApiLog.add("Translate test, ${m.name}, $a to $b: not graded (${why.ifBlank { "no mark in the answer of ${g.name}" }})", "Test", isProblem = true)
                                        continue
                                    }
                                    val by = asked.zip(marks).toMap()
                                    done += TranslateRecord(
                                        System.currentTimeMillis(), m.id, m.name, StateLine.tiinyOs.orEmpty(), "phone", a, b,
                                        // A text the model gave no translation for is a 0, without asking the grader.
                                        got.indices.map { n -> by[n]?.let { it.first ?: Double.NaN } ?: 0.0 }, g.name, g.id, took,
                                        (System.currentTimeMillis() - began) / 1000.0, got.map { it.take(400) }, got.indices.map { n -> by[n]?.second ?: "no translation" },
                                    )
                                }
                            }
                        } catch (e: Exception) {
                            if (!translateStop) { missed += "${g.name} (couldn't grade)"; ApiLog.add("Translate test, the grader ${g.name}: ${e.message}", "Test", isProblem = true) }
                        }
                    }
                } finally {
                    // What the test loaded goes; what was loaded before comes back (best effort).
                    runCatching { for (id in Tools.runningIds(c, log = false)) if (id !in before) runCatching { Tools.stop(c, id) } }
                    runCatching { Tools.loadBack(c, before.toList(), "Translate test") }
                }
                keepTranslate(done)
                for (r in done) ApiLog.add("Translate test, ${r.logLine()}", "Test", isProblem = false)
                (if (translateStop) "Translate test: stopped by you. Kept: the ${count(done.size, "direction")} already graded.\n" else "") +
                    (if (missed.isNotEmpty()) "Not through (see the log): ${missed.joinToString(", ")}.\n" else "") + TranslateTest.summary(done)
            }
            phoneDone("Translate test", _translate.value, translateStop)
        } catch (e: Exception) {
            _translate.value = "Translate test failed: ${e.message}"
            ApiLog.add("Translate test failed: ${e.message}", "Test", isProblem = true)
        } finally {
            translateStop = false
            translateClient = null
            NpuGate.testing = false
            deviceBusy.value = false
            Background.set(app, "translate", null)
        }
    }
}

/** ■ Stop: the phone's test breaks off its request and ends; one followed on the NAS is stopped there. */
fun Tests.stopTranslateTest() {
    translateStop = true
    stopOnNas(now = true)
    ApiLog.add("Translate test: stopped by you", "Test")
    translateClient?.abortAll()
}

fun Tests.translateSet(): List<String> = prefs.getString("set_translate.models", null).orEmpty().split('\n').filter { it.isNotBlank() }

fun Tests.setTranslateSet(ids: List<String>) = prefs.edit().putString("set_translate.models", ids.joinToString("\n")).apply()

/** The languages last chosen (two at least, [TranslateTest.MOST] at most); English and German to begin with. */
fun Tests.translateLangs(): List<String> = prefs.getString("set_translate.langs", null).orEmpty().split('\n')
    .filter { it in TranslateTexts.TEXTS }.take(TranslateTest.MOST).ifEmpty { listOf("English", "German") }

fun Tests.setTranslateLangs(l: List<String>) = prefs.edit().putString("set_translate.langs", l.joinToString("\n")).apply()

/** The grader: the one chosen here and kept, else the best model by quality so far. */
fun Tests.translateGrader(models: List<ModelInfo>): ModelInfo? {
    val kept = prefs.getString("translate_grader", "").orEmpty()
    return testable(models).firstOrNull { kept.isNotBlank() && it.testKey == kept } ?: bestModel(models) ?: testable(models).firstOrNull()
}

/**
 * Who marks the grader's own translations when the Quality test names no second grader (5.8.100): the best other
 * model of the Translate table that is on the Tiiny. 23 Dec 2026: DaisyRose graded 12 models and then itself, so the
 * likely best translator stood outside the table.
 */
fun Tests.translateSecond(models: List<ModelInfo>, judge: ModelInfo, tested: List<ModelInfo>): ModelInfo? {
    if (tested.none { it.id == judge.id }) return null
    val chats = testable(models)
    val old = translateOld(models)
    return TranslateTest.table(TranslateTest.counting(_translateHistory.value) { ModelFresh.updated(it) }).filter { !it.mark.isNaN() && it.id != judge.id && it.id !in old }.firstNotNullOfOrNull { m -> chats.firstOrNull { it.id == m.id } }
}

fun Tests.setTranslateGrader(m: ModelInfo) = prefs.edit().putString("translate_grader", m.testKey).apply()

@Composable
internal fun TranslateTestSection(s: UiState, st: StudioViewModel) {
    val ctx = LocalContext.current
    val t = st.tests
    val nasReady = remember(s.settings) { NightShift.ready(ctx) }
    val nas = TestWhere.nas("translate", nasReady)
    val running by t.translate.collectAsState()
    val history by t.translateHistory.collectAsState()
    val testing = running?.startsWith("Testing") == true
    val candidates = s.models.filter { it.isChat }.sortedBy { it.name.lowercase() }
    val tested = remember(history) { history.map { it.id }.toSet() }
    Explain("Which models really translate well, measured on your Tiiny. Each ticked model translates short fixed texts of four " +
        "rising levels, and a passage of literary prose, in every direction between the languages you pick.")
    Explain("A grader marks each translation from 0 to 10. Each model runs alone on the Tiiny; your models are loaded back at the end.")
    StaleNote(s, t, "translate")
    Explain("The best three by the table carry \"Translates\" in Models. Until a model has a result here, every chat model carries it.")
    var picked by remember(candidates.map { it.id }) {
        mutableStateOf(t.translateSet().filter { id -> candidates.any { it.id == id } }.ifEmpty { candidates.filter { it.running }.take(1).map { it.id } })
    }
    var langs by remember { mutableStateOf(t.translateLangs()) }
    var graderTick by remember { mutableStateOf(0) }
    val judge = remember(s.models, graderTick) { t.translateGrader(s.models) }
    val chosen = candidates.filter { it.id in picked }
    val judge2 = judge?.let { t.secondGrader(s.models, it, chosen) ?: t.translateSecond(s.models, it, chosen) }
    val pairs = TranslateTest.pairs(langs)
    val each = pairs.sumOf { TranslateTexts.TEXTS.getValue(it.first).size } // a language with a prose passage has five texts
    RunsOnChoice("translate", "Translate test", nasReady)
    Box {
        var open by remember { mutableStateOf(false) }
        OutlinedButton(onClick = { open = true }, enabled = !testing || nas,
            modifier = Modifier.whyOff(off((testing && !nas) to WhyOff.TESTING)).fillMaxWidth().hint("Choose which models are tested")) {
            Text("Models: ${chosen.size} of ${candidates.size}  ▾", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        ScaledDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            MenuTop("Models to test") { open = false }
            if (candidates.isEmpty()) DropdownMenuItem(text = { Text("No chat model is on the Tiiny") }, onClick = { open = false })
            DropdownMenuItem(text = { Text("Clear the list") }, onClick = { picked = emptyList(); t.setTranslateSet(picked) })
            DropdownMenuItem(text = { Text("Not tested yet") }, onClick = {
                picked = candidates.filter { it.id !in tested }.map { it.id }; t.setTranslateSet(picked)
            })
            for (m in candidates) {
                val on = m.id in picked
                WideMenuItem(
                    text = { MarkedModel(m.id in tested, on, (if (m.running) "● " else "") + m.name) },
                    onClick = { picked = if (on) picked - m.id else picked + m.id; t.setTranslateSet(picked) },
                )
            }
            Box(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) { MarksKey("✓" to "tested", "?" to "not yet", "☑" to "chosen", "●" to "loaded") }
        }
    }
    Box {
        var open by remember { mutableStateOf(false) }
        OutlinedButton(onClick = { open = true }, enabled = !testing || nas,
            modifier = Modifier.whyOff(off((testing && !nas) to WhyOff.TESTING)).fillMaxWidth().hint("Choose the languages: every direction between them is tested")) {
            Text("Languages: ${langs.joinToString(", ")}  ▾", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        ScaledDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            MenuTop("Languages (two to ${TranslateTest.MOST})") { open = false }
            for (l in TranslateTexts.LANGUAGES) {
                val on = l in langs
                val full = !on && langs.size >= TranslateTest.MOST
                WideMenuItem(
                    text = { Text((if (on) "☑ " else "☐ ") + l + if (TranslateTexts.TEXTS.getValue(l).any { !it.reviewed }) "  ~" else "") },
                    enabled = !full,
                    onClick = { langs = (if (on) langs - l else langs + l).sorted(); t.setTranslateLangs(langs) },
                )
            }
            Box(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) { MarksKey("☑" to "chosen", "~" to "idiom, hard-case or prose texts unreviewed") }
        }
    }
    if (judge != null) {
        // By result, best first (5.8.116: every chat model stood here in the Tiiny's order, without a word on which grades well).
        GraderMenu("Graded by", t, s.models, judge, graderTick) { t.setTranslateGrader(it); graderTick++ }
    }
    val est = remember(chosen, langs, judge?.id, history) { TestTime.translate(ctx, chosen.map { it.id }, pairs.size, judge?.id, each) }
    Text(
        when {
            judge == null -> "No chat model on the Tiiny to grade the translations."
            langs.size < 2 -> "Pick two languages at least: every direction between them is tested."
            chosen.isEmpty() -> "Pick the models to test. ${count(langs.size, "language")}: ${count(pairs.size, "direction")}, $each translations a model."
            else -> (if (nas) "On the NAS: " else "") + "${count(pairs.size, "direction")}, $each translations a model; then ${judge.name} grades them" +
                (if (chosen.any { it.id == judge.id }) (judge2?.let { ", and ${it.name} grades ${judge.name}'s own" } ?: " (its own too, which then don't count: no second grader is known)") else "") +
                ". " + est.said() + "."
        },
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    var stats by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    val ready = chosen.isNotEmpty() && langs.size >= 2 && judge != null
    val whyNot = off(chosen.isEmpty() to "Pick models first.", (langs.size < 2) to "Pick two languages at least.", (judge == null) to "No grader: a chat model is needed.")
    StartRow(start = {
        if (testing) StopAsking(
            "the Translate test",
            "Directions already graded stay in 📊 Statistics; translations not graded yet are lost. Models loaded before are loaded back.",
            onStop = { t.stopTranslateTest() },
            text = "Stop the Translate test",
        ) else OutlinedButton(
            onClick = { if (judge != null) { if (nas) t.translateOnNas(chosen, langs, judge, judge2, night = false) else t.phoneStart("The Translate test") { t.translateBatch(chosen, langs, judge, judge2) } } },
            enabled = ready && (nas || s.device == DeviceState.ONLINE),
            modifier = Modifier.whyOff(whyNot ?: off((!nas && s.device != DeviceState.ONLINE) to WhyOff.TIINY))
                .hint("Each model translates the fixed texts in every direction; then the grader marks them"),
        ) { BtnLabel(/* shown beside: the Models button above says how many */ "Translate test: " + count(chosen.size, "model"), symbol = SIGN_PLAY) }
    }) {
        TextButton(onClick = { stats = true }) { BtnLabel("Statistics", symbol = "📊", note = "All translation marks so far, by model and by direction") }
        // 🌙 Tonight beside them (5.8.114: it stood on a line of its own under the row). A to Z, the ⓘ last.
        if (judge != null) TonightButton(onClick = { t.translateOnNas(chosen, langs, judge, judge2, night = true) }, enabled = ready, whyNot = if (chosen.isEmpty()) "Pick models first." else "Pick two languages at least.")
        IconButton(onClick = { info = true }, modifier = Modifier.hint("What the Translate test does, and its texts")) {
            Icon(androidx.compose.material.icons.Icons.Filled.Info, contentDescription = "What the Translate test does, and its texts", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (testing) LinearProgressIndicator(Modifier.fillMaxWidth())
    running?.let {
        SignText(it, style = MaterialTheme.typography.bodyMedium); if (it.isQueued()) { NasJobState(st, "translate"); QueueLink() }
        if (Regex("(?i)failed|couldn't|can't|error").containsMatchIn(it)) NextStepButtons(it, analyse = true)
    }
    if (stats) TranslateStatsDialog(st) { stats = false }
    if (info) TranslateInfo(langs) { info = false }
}

/** 📊 Translate statistics: the table by model (what "Translates" goes by), and each direction's marks. */
@Composable
internal fun TranslateStatsDialog(st: StudioViewModel, onClose: () -> Unit) {
    val all0 by st.tests.translateHistory.collectAsState()
    val installedOnly = remember { mutableStateOf(st.tests.statsInstalledOnly()) }
    val on = st.tests.installedMatcher(installedOnly.value)
    val ids = st.tests.knownIds()
    val all = all0.filter { !installedOnly.value || it.id in ids || on(it.name) }
    val table = TranslateTest.table(all)
    // Measured with an older version of the model (5.8.102): shown and said so, but without a place among the best.
    val old = st.tests.translateOld()
    val top = TranslateTest.table(TranslateTest.counting(all) { ModelFresh.updated(it) }).filter { !it.mark.isNaN() && it.id !in old }.take(TranslateTest.TOP).map { it.id }.toSet()
    val rows = all.groupBy { Triple(it.id, it.from, it.to) }.values.map { l -> l.maxBy { it.at } }
        .sortedWith(compareBy<TranslateRecord> { it.name.lowercase() }.thenBy { it.from }.thenBy { it.to })
    val fmt = java.time.format.DateTimeFormatter.ofPattern(DAY_TIME, SCREEN)
    fun whenAt(at: Long) = java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).format(fmt)
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.96f).widthIn(max = 720.dp),
        title = { StatsTitle("Translate statistics", st, installedOnly, onClose) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                if (all.isEmpty()) Text("No Translate test yet: pick models and languages above and tap Translate test.", style = MaterialTheme.typography.bodyMedium)
                else {
                    StatsTable(
                        "By model", table,
                        listOf(
                            StatCol<TranslateTest.ModelMark>("Model", { (if (it.id in top) "$SIGN_TRANSLATE " else "") + it.name + (if (it.id in old) " (older version)" else "") }, cap = NAME_CAP),
                            StatCol("Mark", { TranslateTest.f(it.mark) }, { it.mark.real() }),
                        ) + TranslateTexts.LEVELS.indices.map { n -> StatCol<TranslateTest.ModelMark>(TranslateTexts.LEVELS[n], { TranslateTest.f(it.levels[n]) }, { it.levels[n].real() }) } + listOf(
                            StatCol<TranslateTest.ModelMark>("Directions", { if (it.counted == it.directions) it.directions.toString() else "${it.directions} (${it.counted} count)" }),
                            StatCol("Languages", { it.langs.joinToString(", ") }),
                            StatCol("Graded by", { it.judges.joinToString(", ") }),
                            StatCol("Took", { TestTime.took(it.took) }),
                            StatCol("Service", { it.os.ifBlank { "?" } }),
                            StatCol("When", { whenAt(it.at) }),
                        ),
                        listOf(
                            StatSort("Best", compareByDescending<TranslateTest.ModelMark> { it.mark }.thenBy { it.name.lowercase() }),
                            StatSort("Model", compareBy<TranslateTest.ModelMark> { it.name.lowercase() }),
                        ),
                    )
                    StatsTable(
                        "By model and direction", rows,
                        listOf(
                            StatCol<TranslateRecord>("Model", { it.name }, cap = NAME_CAP),
                            StatCol("From", { it.from + if (it.unreviewed) " ~" else "" }),
                            StatCol("To", { it.to }),
                            StatCol("Mark", { TranslateTest.f(it.mark) }, { it.mark.real() }),
                        ) + TranslateTexts.LEVELS.indices.map { n -> StatCol<TranslateRecord>(TranslateTexts.LEVELS[n], { TranslateTest.f(it.marks.getOrElse(n) { Double.NaN }) }, { it.marks.getOrNull(n).real() }) } + listOf(
                            StatCol<TranslateRecord>("Graded by", { if (it.own) "itself" else it.judge }),
                            StatCol("When", { whenAt(it.at) }),
                            StatCol("Where", { if (it.by == "nas") "NAS" else "Phone" }),
                        ),
                        listOf(
                            StatSort("Direction", compareBy<TranslateRecord> { it.from }.thenBy { it.to }.thenByDescending { it.mark.real() ?: -1.0 }),
                            StatSort("Model", compareBy<TranslateRecord> { it.name.lowercase() }.thenBy { it.from }.thenBy { it.to }),
                            StatSort("Newest", compareByDescending<TranslateRecord> { it.at }),
                        ),
                        start = 1, // by model, as before
                    )
                }
                MarksKey(SIGN_TRANSLATE to "carries \"Translates\" in Models: the best three", "🏆" to "the best of a column", "—" to "not graded",
                    "~" to "idiom, hard-case or prose texts of this source language are unreviewed", "?" to "TiinyOS service version not known")
                Explain("Mark: the mean of the first four levels, 0 to 10, over each direction's newest result. Prose has its own column and " +
                    "stays out of it. A direction a model graded itself doesn't count.")
                Explain("Models tested with other languages aren't strictly comparable: a table is fairest when all models ran the same languages.")
                Explain("The log holds each direction's marks, and what the model wrote where a mark is 4 or less.")
            }
        },
        confirmButton = {
            StatsActions("Translate statistics", { rows.joinToString("\n") { it.line() } }, all.isNotEmpty(), { st.tests.clearTranslateHistory() })
        },
    )
}

/** ⓘ What the Translate test does, with the texts of the chosen languages. */
@Composable
internal fun TranslateInfo(langs: List<String>, onClose: () -> Unit) {
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.92f).widthIn(max = 640.dp),
        title = { ClosableTitle(onClose) { Text("What the Translate test does") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                Text("Why", style = MaterialTheme.typography.titleSmall)
                Text("Every chat model translates somehow. This finds the ones that do it well on your Tiiny, in the languages you " +
                    "use, so \"Translates\" in Models means something.", style = MaterialTheme.typography.bodyMedium)
                Text("The levels", style = MaterialTheme.typography.titleSmall)
                for ((n, note) in TranslateTexts.LEVEL_NOTES.withIndex()) Text("${n + 1}. $note", style = MaterialTheme.typography.bodyMedium)
                Text("How it runs", style = MaterialTheme.typography.titleSmall)
                Text("Each model is loaded in turn and translates every text of a language into each other chosen language, with the " +
                    "Translate page's own prompt, without thinking. Then the grader is loaded and marks each direction's " +
                    "translations against the key: what must be right. Each model runs alone on the Tiiny, with a fixed seed, so a second run gives the same translations.", style = MaterialTheme.typography.bodyMedium)
                Text("The grader's own translations go to the best other model by quality, or else to the best other model of this test's table; graded by itself, " +
                    "they don't count in the table. A text a model gave no translation for counts 0.", style = MaterialTheme.typography.bodyMedium)
                Text("Literary prose has a passage in ${TranslateTexts.PROSE.size} of the ${TranslateTexts.LANGUAGES.size} languages so far: " +
                    TranslateTexts.PROSE.keys.sorted().joinToString(", ") + ". Each is taken letter for letter from the edition named with it; one marked unreviewed was typed from a page or has no named edition.", style = MaterialTheme.typography.bodyMedium)
                Text("Limits", style = MaterialTheme.typography.titleSmall)
                Text("The texts are short and fixed, written for the app; a model that learnt them by heart isn't likely, but the marks " +
                    "are a model's opinion of another model, not a translator's verdict.", style = MaterialTheme.typography.bodyMedium)
                Text("Unreviewed (~): the idiom and hard-case texts of that language weren't confirmed by a speaker or a second " +
                    "source. Their marks count, and the table says which directions they are.", style = MaterialTheme.typography.bodyMedium)
                Text("The texts of your languages", style = MaterialTheme.typography.titleSmall)
                for (l in langs) {
                    Text(l, style = MaterialTheme.typography.labelLarge)
                    for ((n, x) in TranslateTexts.TEXTS.getValue(l).withIndex()) {
                        Text("${TranslateTexts.LEVELS[n]}${if (x.reviewed) "" else " (unreviewed)"}: ${x.text}", style = MaterialTheme.typography.bodyMedium)
                        Text("Must get right: ${x.key}" + if (x.source.isBlank()) "" else " Source: ${x.source}.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = {},
    )
}
