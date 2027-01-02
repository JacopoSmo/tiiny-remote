package app.tiinyremote

// Tests: the decision test, run and kept.

/** A test's results, kept with one time (the test's), so "the last three tests" find them together. */
internal fun Tests.keepDecision(list: List<DecisionRecord>, at: Long = System.currentTimeMillis(), by: String = "phone") {
    if (list.isEmpty()) return
    noteOs("decision")
    DecisionTest.missed(list).takeIf { it.isNotBlank() }?.let { ApiLog.add("Decision test, missed questions:\n$it", "Test", isProblem = false) }
    // The versions they were measured with (a NAS result: as the phone sees the models now).
    noteMeasured("decision", list.map { it.id })
    for (r in list) TestTime.note(app, "decision", r.id, r.took)
    decisionKept.add(list.map { it.copy(at = at, by = by) })
}

fun Tests.clearDecisionHistory() {
    decisionKept.clear()
    ApiLog.add("Decision statistics: cleared by you (Clear history)", "Test")
    recsAfterClear()
}

/** The decision test of [models] on the NAS: now ([night] false) or tonight; without the NAS, on the phone. */
fun Tests.decisionOnNas(models: List<ModelInfo>, night: Boolean) {
    if (models.isEmpty()) return
    onNas(_decision, "decision", titleOf("Decision test", models), DecisionTest.spec(models), night) { decisionBatch(models) }
}

/**
 * The decision test on the phone: each of [models] answers the same questions (DecisionTest), loaded in turn
 * (room made as needed); afterwards the models loaded before are loaded back. The results join the statistics.
 */
fun Tests.decisionBatch(models: List<ModelInfo>) = phoneTest("decision", "Decision test", models, _decision, decisionRun) { c ->
    val run = decisionRun
    val done = ArrayList<DecisionRecord>()
    val missed = eachModel(c, models, "Decision test", _decision, run) { m, at, began ->
        done += Work.labelled("Decision test: ${m.name}") {
            DecisionTest.measure(c, m, { run.stop }) { _decision.value = "Testing: $at$it…" }
        }.copy(took = (System.currentTimeMillis() - began) / 1000.0)
        noteVersions(mapOf("decision:${m.testKey}" to m.versionLabel))
    }
    keepDecision(done)
    closing("Decision test", run.stop, done.size, "model" to "already through", missed, "Not tested", DecisionTest.summary(done))
        .also { ApiLog.add(if (run.stop) it.lineSequence().first() else it, "Test") }
}
    else closing("Decision test", run.stop, "${count(done.size, "model")} already through", if (run.stop) emptyList() else missed, "Not tested", DecisionTest.summary(done)).also { ApiLog.add(if (run.stop) it.replace("\n", " ") else it, "Test") }
}

/** ■ Stop. No log line of its own (5.8.31): the test's closing line says it was stopped, once. */
fun Tests.stopDecisionTest() = stopPhone("Decision test", decisionRun, say = false)
