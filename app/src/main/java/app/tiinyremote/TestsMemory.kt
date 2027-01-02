package app.tiinyremote

// Tests: the memory test, run and kept.

/** Keeps the readings, and hands them on: what each model took (MemLearn) and how long its test took (TestTime). */
internal fun Tests.keepMem(list: List<MemRecord>) {
    if (list.isEmpty()) return
    memKept.add(list)
    feedMem(list)
}

/**
 * Once (5.8.100): the Memory results kept before such results counted are taken now, the newest of each model, when
 * it was measured after the model's figures last started afresh. The night of 22 Dec 2026 measured 49 models.
 */
internal fun Tests.countKeptMem() {
    if (prefs.getBoolean("mem_nobase_counted", false)) return
    prefs.edit().putBoolean("mem_nobase_counted", true).apply()
    val l = memKept.list.filter { it.noBase && it.worked && it.at >= ModelFresh.since(it.id) }.groupBy { it.id }.values.map { d -> d.maxBy { it.at } }
    for (r in l) MemLearn.tested(r.id, r.realPct, r.at, whole = true)
    if (l.isNotEmpty()) ApiLog.add("Memory test: the kept results of ${count(l.size, "model")} measured at work now count for the room reckoning.", "Test")
}

private fun Tests.feedMem(list: List<MemRecord>) {
    for (r in list) {
        // A model that was at work has shown its whole take; one measured loaded only, what loading took (it may
        // take more once it works, and what is seen in use then counts on top).
        // Not from a result without the empty NPU's reading (5.8.91): whatever the NPU holds beside the model would
        // be counted for every model tested. 21 Dec 2026: d3-lite alone 5.1 GB, all six small models together 6.2 GB.
        // 5.8.100 (decided 23 Dec 2026): such a result counts when the model was at work. Each model is measured alone,
        // so the figure is its own; 49 models measured so agree with their registered share within a point, and
        // HiDream-O1-Image-Dev takes 34% where it registers 23%. Loaded only, it doesn't count: several read 0.0 GB.
        if (MemoryTest.counts(r)) MemLearn.tested(r.id, r.realPct, r.at, whole = r.worked)
        TestTime.note(app, "memory", r.id, r.took)
    }
}

fun Tests.clearMemHistory() {
    memKept.clear()
    ApiLog.add("Memory statistics: cleared by you (Clear history); what was learnt of the models' memory stays", "Test")
}

/** The memory test of [models] on the NAS: now ([night] false) or tonight; without the NAS, on the phone. */
fun Tests.memoryOnNas(models: List<ModelInfo>, night: Boolean) {
    if (models.isEmpty()) return
    onNas(_memory, "memory", titleOf("Memory test", models), MemoryTest.spec(models), night) { memoryBatch(models) }
}

/** The memory test of [models] on the phone: each alone on the NPU, unloaded after it; what was loaded before comes back. */
fun Tests.memoryBatch(models: List<ModelInfo>) = phoneTest("memory", "Memory test", models, _memory, memoryRun) { c ->
    val run = memoryRun
    val done = ArrayList<MemRecord>()
    val missed = eachModel(c, models, "Memory test", _memory, run, alone = true) { m, at, _ ->
        val r = Work.labelled("Memory test: ${m.name}") { MemoryTest.measure(c, m, { run.stop }) { _memory.value = "Testing: $at${m.name}: $it…" } }
        if (!run.stop) done += r
    }
    keepMem(done)
    for (r in done) ApiLog.add("Memory test, ${r.line()}", "Test", isProblem = false)
    closing("Memory test", run.stop, done.size, "model" to "already through", missed, "Not measured", MemoryTest.summary(done))
}

fun Tests.stopMemoryTest() = stopPhone("Memory test", memoryRun)
