package app.tiinyremote

/**
 * What this Tiiny measured for each installed chat model, for [RecRank] (5.8.113): the hardest test's marks, the Speed
 * tests' rates as the main model and the helper's job, the Translate table and the Decision test. Only results that
 * still count: a result from an older version of its model is left out, here as everywhere (rule 4).
 */
internal fun Tests.testedForRecs(models: List<ModelInfo>): Pair<List<RecRank.Tested>, String> {
    val hard = hardestGraded(models)
    val set = hard?.first
    val overall = hard?.second.orEmpty().associate { it.first.id to it.second }
    val where = when (set) {
        null -> "your tests"
        QualityMath.REFERENCE -> "the Reference test"
        _sets.value.firstOrNull()?.id -> "the newest Quality set"
        else -> "the Quality set before the newest"
    }
    // Each model's newest result in that set, task by task.
    val perTask = if (set == null) emptyMap() else _qualityHistory.value.filter { it.set == set && !it.average.isNaN() }.groupBy { it.model }.mapValues { (_, l) -> RecRank.fold(l.maxBy { it.at }.perTask) }
    val byName = models.associateBy { it.testKey }
    // The other tests with results, for the fast functions' quality line (5.8.151, RecRank.closeElsewhere): each
    // model's newest result there, with the same rule for a result from an older version of the model.
    val seenQ = json("result_versions")
    val elsewhere = (_sets.value.map { it.id } + listOfNotNull(setBefore()?.id) + QualityMath.REFERENCE).distinct().filter { it != set }.associateWith { other ->
        _qualityHistory.value.filter { it.set == other && !it.average.isNaN() }.groupBy { it.model }
            .filter { (name, _) -> byName[name]?.let { m -> !oldVersion(seenQ, "$other:$name", m) } == true }
            .mapValues { (_, l) -> l.maxBy { it.at }.let { it.average to RecRank.fold(it.perTask) } }
    }
    // Speed tests since the model's last update: as the main model, and as the helper of a pair.
    val speed = _speedHistory.value.filter { r -> byName[r.big]?.let { r.at >= ModelFresh.updated(it.id) } == true }
    val asSmall = _speedHistory.value.filter { r -> byName[r.small]?.let { r.at >= ModelFresh.updated(it.id) } == true }
    val oldT = translateOld(models)
    val translate = TranslateTest.table(TranslateTest.counting(_translateHistory.value) { ModelFresh.updated(it) }).filter { !it.mark.isNaN() && it.id !in oldT }.associate { it.id to it.mark }
    val seen = json("result_versions")
    val decide = _decisionHistory.value.groupBy { it.id }.mapValues { (_, l) -> l.maxBy { it.at } }
    // The Science test (5.8.153): each model's newest result that still counts and holds a question added in 5.8.153.
    val science = scienceLatest(models).mapValues { ScienceMath.row(it.value) }.filterValues { it.current }
    // The Truth test (5.8.164): each model's newest result that still counts, for the tie in "Chat, careful".
    val truth = truthLatest(models).mapValues { TruthMath.row(it.value) }
    val out = models.filter { it.isChat || it.isClassifier }.map { m ->
        val d = decide[m.id]?.takeIf { !oldVersion(seen, "decision:${m.testKey}", m) && it.asked > 0 }
        RecRank.Tested(
            m.id, m.name, overall[m.id] ?: Double.NaN, if (m.id in overall) perTask[m.testKey].orEmpty() else emptyMap(),
            chatRate = RecRank.middle(speed.filter { it.big == m.testKey }.map { it.bigRate }),
            codeRate = RecRank.middle(speed.filter { it.big == m.testKey }.map { it.bigCodeRate }),
            translate = translate[m.id] ?: Double.NaN,
            decideRight = d?.let { it.right.toDouble() / it.asked } ?: Double.NaN, decideSec = d?.medianSec ?: Double.NaN,
            decideFits = d != null && DecisionTest.fits(d.npu.takeIf { n -> !n.isNaN() }),
            helperJob = RecRank.middle(asSmall.filter { it.small == m.testKey }.map { it.smallJob }), npu = m.npuUsage ?: Double.NaN,
            others = elsewhere.mapNotNull { (other, by) -> by[m.testKey]?.let { other to it } }.toMap(),
            scienceRight = science[m.testKey]?.right ?: -1, scienceSec = science[m.testKey]?.secs ?: Double.NaN,
            truthRight = truth[m.testKey]?.right ?: -1, truthCounted = truth[m.testKey]?.counted ?: 0,
        )
    }
    return out to where
}

/**
 * Results were cleared: the picks follow what is left, at once (5.9.4: after most of the Clear buttons 🏆 stood on the
 * deleted figures until the next round of the tests by themselves, up to 10 minutes). With every model of the Tests
 * page, not the chat models alone: the decision models (like d3) have results too.
 */
internal fun Tests.recsAfterClear() = recsNow(installedModels.ifEmpty { knownModels })

/** The picks follow the tests: reckoned again with the model list in hand and when results come in. Said in the log when a pick changes. */
internal fun Tests.recsNow(models: List<ModelInfo>) {
    if (models.isEmpty()) return
    // [picks]: where the tests put another model first (said in the log). [kept]: the set's picks they measured and
    // left first (5.8.127): marked and worded by the tests too, with today's figures.
    var kept = emptyMap<String, Rec>()
    val picks = runCatching {
        val (tested, where) = testedForRecs(models)
        RecRank.picks(tested, Recs.basePicks(), where).also { kept = RecRank.confirmed(tested, Recs.basePicks(), where, it.keys) }
    }.getOrElse { ApiLog.add("Recommendations by your tests: not reckoned (${it.message ?: it.javaClass.simpleName})", "Models", isProblem = true); return }
    val said = picks.values.joinToString("; ") { "${Recs.TASKS.firstOrNull { t -> t.key == it.task }?.label ?: it.task}: ${it.id.substringAfterLast('/')}" }
    if (said != recsSaid) {
        recsSaid = said
        ApiLog.add(if (said.isEmpty()) "Recommendations by your tests: none differs from the set's picks" else "Recommendations by your tests put first: $said", "Models")
    }
    Recs.applyTests(picks + kept)
}
