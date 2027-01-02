package app.tiinyremote

// Tests: the reuse check, run and kept.

internal fun Tests.keepReuse(list: List<ReuseRecord>) {
    if (list.isEmpty()) return
    reuseKept.add(list)
    for (r in list) TestTime.note(app, "reuse", r.id, r.took)
}

fun Tests.clearReuseHistory() {
    reuseKept.clear()
    ApiLog.add("Reuse statistics: cleared by you (Clear history)", "Test")
}

/** The reuse check of [models] on the NAS: now ([night] false) or tonight; without the NAS, on the phone. */
fun Tests.reuseOnNas(models: List<ModelInfo>, night: Boolean) {
    if (models.isEmpty()) return
    onNas(_reuse, "reuse", titleOf("Reuse check", models), ReuseTest.spec(models), night) { reuseBatch(models) }
}

/** The reuse check of [models] on the phone: each loaded in turn (others make room and come back at the end). */
fun Tests.reuseBatch(models: List<ModelInfo>) = phoneTest("reuse", "Reuse check", models, _reuse, reuseRun) { c ->
    val run = reuseRun
    val done = ArrayList<ReuseRecord>()
    val missed = eachModel(c, models, "Reuse check", _reuse, run) { m, at, _ ->
        val r = Work.labelled("Reuse check: ${m.name}") { ReuseTest.measure(c, m, { run.stop }) { _reuse.value = "Testing: $at${m.name}: $it…" } }
        if (!run.stop) done += r
    }
    keepReuse(done)
    for (r in done) ApiLog.add("Reuse check, ${r.line()}", "Test", isProblem = false)
    closing("Reuse check", run.stop, done.size, "model" to "already through", missed, "Not checked", ReuseTest.summary(done))
}

fun Tests.stopReuseTest() = stopPhone("Reuse check", reuseRun)
