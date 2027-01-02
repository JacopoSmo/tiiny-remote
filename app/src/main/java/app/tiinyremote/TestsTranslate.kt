package app.tiinyremote

// Tests: the Translate test, run and kept.

internal fun Tests.keepTranslate(list: List<TranslateRecord>) {
    if (list.isEmpty()) return
    translateKept.add(list)
    translateTopNow()
    // What one translation took the model, and what one direction's grading took the grader: for the estimates.
    for (r in list) {
        if (r.marks.isNotEmpty()) TestTime.note(app, "translate", r.id, r.took / r.marks.size)
        if (r.judgeId.isNotBlank()) TestTime.note(app, "tgrade", r.judgeId, r.gradedS)
    }
    noteMeasured("translate", list.map { it.id })
}

/**
 * The models whose Translate results were measured with an older version of them (5.8.102): shown, but out of the
 * table's places, of "Translates" and of the choice of a second grader. Empty while the model list isn't in.
 */
internal fun Tests.translateOld(models: List<ModelInfo> = installedModels + knownModels): Set<String> {
    val seen = json("result_versions")
    return models.filter { oldVersion(seen, "translate:${it.testKey}", it) }.map { it.id }.toSet()
}

/** "Translates" from the results that count: reckoned again when results come in and when the model list does. */
internal fun Tests.translateTopNow(models: List<ModelInfo> = installedModels + knownModels) {
    val old = translateOld(models)
    TranslateTop.ids = TranslateTest.top(TranslateTest.counting(_translateHistory.value) { ModelFresh.updated(it) }.filter { it.id !in old })
}

fun Tests.clearTranslateHistory() {
    translateKept.clear()
    TranslateTop.ids = null
    ApiLog.add("Translate statistics: cleared by you (Clear history)", "Test")
    recsAfterClear()
}

/** The Translate test on the NAS: now ([night] false) or tonight; without the NAS, on the phone. */
fun Tests.translateOnNas(models: List<ModelInfo>, langs: List<String>, judge: ModelInfo, judge2: ModelInfo?, night: Boolean) {
    if (models.isEmpty() || langs.size < 2) return
    val title = titleOf("Translate test", models) + " · " + count(langs.size, "language")
    onNas(_translate, "translate", title, TranslateTest.spec(models, judge, judge2, langs), night) { translateBatch(models, langs, judge, judge2) }
}

/**
 * The Translate test of [models] on the phone: each loaded in turn for its translations, then the grader ([judge];
 * [judge2] for the grader's own translations) marks them. Your models are loaded back at the end.
 */
fun Tests.translateBatch(models: List<ModelInfo>, langs: List<String>, judge: ModelInfo, judge2: ModelInfo?) {
    val pairs = TranslateTest.pairs(langs)
    if (pairs.isEmpty()) return
    val run = translateRun
    phoneTest("translate", "Translate test", models, _translate, run) { c ->
        val before = Tools.runningIds(c)
        val unloaded = LinkedHashSet<String>()
        val p = Progress({ m, _ -> _translate.value = "Testing: $m…" }, { run.stop })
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
                if (run.stop) break
                val at = if (models.size > 1) "model ${i + 1} of ${models.size}, " else ""
                try {
                    load(m, at)
                    Work.labelled("Translate test: ${m.name}") {
                        for ((k, pair) in pairs.withIndex()) {
                            if (run.stop) break
                            val (a, b) = pair
                            _translate.value = "Testing: $at${m.name}: $a to $b (${k + 1} of ${pairs.size})…"
                            val began = System.currentTimeMillis()
                            var why = ""
                            val got = TranslateTexts.TEXTS.getValue(a).map { t ->
                                if (run.stop) "" else try {
                                    Tools.chatOnce(c, m.id, translateSystem(b), t.text, TranslateTest.ROOM, timeoutSec = 300, seed = QUALITY_SEED, temperature = 0.0)
                                } catch (e: Exception) { why = e.message.orEmpty(); "" }
                            }
                            if (run.stop) break
                            if (got.all { it.isBlank() }) throw MediaException("$a to $b: ${why.ifBlank { "no answer" }}")
                            answers[Triple(m.id, a, b)] = got to (System.currentTimeMillis() - began) / 1000.0
                        }
                    }
                } catch (e: Exception) {
                    if (!run.stop) { missed += m.name; ApiLog.add("Translate test, ${m.name}: ${e.message}", "Test", isProblem = true) }
                }
            }
            for (g in listOfNotNull(judge, judge2)) {
                val mine = answers.keys.filter { (id, _, _) -> (if (id == judge.id && judge2 != null) judge2 else judge).id == g.id }
                if (mine.isEmpty() || run.stop) continue
                try {
                    load(g, "${g.name} grades: ")
                    Work.labelled("Translate test: ${g.name} grades") {
                        for ((k, key) in mine.withIndex()) {
                            if (run.stop) break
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
                                if (run.stop) break
                                marks = try {
                                    TranslateTest.parseMarks(Tools.chatOnce(c, g.id, TranslateTest.GRADE_SYSTEM, prompt, TranslateTest.ROOM, timeoutSec = 300, seed = QUALITY_SEED, temperature = 0.0), asked.size)
                                } catch (e: Exception) { why = e.message.orEmpty(); emptyList() }
                                if (marks.any { it.first != null }) break
                            }
                            if (run.stop) break
                            // An item the answer held no mark for is asked again by itself, once (5.8.100).
                            if (marks.any { it.first != null }) marks = asked.indices.map { k2 ->
                                marks.getOrNull(k2)?.takeIf { it.first != null } ?: if (run.stop) (null to "") else try {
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
                    if (!run.stop) { missed += "${g.name} (couldn't grade)"; ApiLog.add("Translate test, the grader ${g.name}: ${e.message}", "Test", isProblem = true) }
                }
            }
        } finally {
            // What the test loaded goes; what was loaded before comes back (best effort).
            runCatching { for (id in Tools.runningIds(c, log = false)) if (id !in before) runCatching { Tools.stop(c, id) } }
            runCatching { Tools.loadBack(c, before.toList(), "Translate test") }
        }
        keepTranslate(done)
        for (r in done) ApiLog.add("Translate test, ${r.logLine()}", "Test", isProblem = false)
        closing("Translate test", run.stop, done.size, "direction" to "already graded", missed, "Not through", TranslateTest.summary(done))
    }
}

fun Tests.stopTranslateTest() = stopPhone("Translate test", translateRun)
