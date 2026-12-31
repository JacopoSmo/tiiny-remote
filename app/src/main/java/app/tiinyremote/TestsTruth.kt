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

/** A Truth run kept: said in the log once per model, what it got wrong and the grader's reason for each. */
internal fun Tests.truthDetails(records: List<QualityRecord>) {
    for (r in TruthMath.rows(records)) {
        val wrong = TruthMath.wrongSaid(r)
        ApiLog.add("Truth test (bank ${TruthBank.VERSION}), ${r.model}: ${TruthMath.said(r)}" + (if (r.open.isEmpty()) "" else "; open: " + r.open.joinToString(", ")) +
            if (wrong.isBlank()) "" else "; wrong: $wrong", "Test")
    }
}
