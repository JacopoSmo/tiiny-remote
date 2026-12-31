package app.tiinyremote

// The Truth test (5.8.161): its models, each one's newest result, and its start. It runs through the Quality test's
// machinery, so only one of the two (or the Science test) runs at a time.

/** The models chosen for the Truth test (ids). */
fun Tests.truthSet(): List<String> = prefs.getString("set_truth.models", null).orEmpty().split('\n').filter { it.isNotBlank() }

fun Tests.setTruthSet(ids: List<String>) = prefs.edit().putString("set_truth.models", ids.joinToString("\n")).apply()

/** Each model's newest Truth result that still counts (not one of an older version of the model), by test name. */
internal fun Tests.truthLatest(models: List<ModelInfo>): Map<String, QualityRecord> {
    val seen = json("result_versions")
    val byName = models.associateBy { it.testKey }
    return _qualityHistory.value.filter { it.set == QualityMath.TRUTH && !it.average.isNaN() }.groupBy { it.model }
        .filter { (name, _) -> byName[name]?.let { m -> !oldVersion(seen, "${QualityMath.TRUTH}:$name", m) } == true }
        .mapValues { (_, l) -> l.maxBy { it.at } }
}

/** Who marks a Truth test of [tested]: the grader and, for its own answers, the second ([TruthMath.graders]). Null: no chat model to mark. */
internal fun Tests.truthGraders(tested: List<ModelInfo>, all: List<ModelInfo>): Pair<ModelInfo, ModelInfo?>? {
    val grader = graderFor(QualityMath.TRUTH, all) ?: return null
    return TruthMath.graders(grader, secondGrader(all, grader, tested), tested.isNotEmpty() && tested.all { it.id == grader.id })
}

/**
 * Starts the Truth test: each of [models] answers every question, then [judge] marks each question's answers right
 * or wrong, side by side and blind; where [judge] is among the tested, [judge2] marks its answers. [nas]: on the NAS
 * agent ([night]: tonight), else on the phone.
 */
fun Tests.truthStart(models: List<ModelInfo>, judge: ModelInfo, judge2: ModelInfo?, nas: Boolean, night: Boolean) {
    if (models.isEmpty()) return
    val set = QualityMath.TRUTH_SET
    if (nas || night) qualityOnNas(models, judge, night, judge2 = judge2, only = set)
    else phoneStart("The truth test") { qualityTest(models, judge, judge2 = judge2, only = set) }
}

/**
 * How many models the Truth test takes in one night by itself (5.8.163). One: on 31 Dec 2026 its 40 questions took
 * DaisyRose-27B-Turbo 5 hours 4 minutes (4 h 10 answering, 54 minutes of marking), under the three tries of then.
 * Set from that run's log, as he asked; to be looked at again once runs with one try are measured.
 */
internal const val TRUTH_NIGHT = 1

/** Under this name a model counts as tried by the Truth test's automation: once per version of the model. */
internal fun truthTriedKey(testKey: String, version: String) = "truth:$testKey:$version"

/**
 * The chat models the Truth test's switch still owes a run: without a Truth result, not sent in the last 6 hours,
 * and not tried by the switch with this version before (a model that fails every time isn't sent again every night:
 * a run takes hours). A result's open questions are asked again by hand, from the kept test in the Truth test's part.
 */
internal fun Tests.truthOwed(models: List<ModelInfo>): List<ModelInfo> {
    val tried = json("auto_tried")
    return untested(models, QualityMath.TRUTH).filter { !tried.has(truthTriedKey(it.testKey, it.versionLabel)) }
}

/** A Truth run kept: said in the log once per model, what it got wrong and the grader's reason for each. */
internal fun Tests.truthDetails(records: List<QualityRecord>) {
    for (r in TruthMath.rows(records)) {
        val wrong = TruthMath.wrongSaid(r)
        ApiLog.add("Truth test (bank ${TruthBank.VERSION}), ${r.model}: ${TruthMath.said(r)}" + (if (r.open.isEmpty()) "" else "; open: " + r.open.joinToString(", ")) +
            "; marks: ${TruthMath.marksSaid(r)}" + if (wrong.isBlank()) "" else "; wrong: $wrong", "Test")
    }
}
