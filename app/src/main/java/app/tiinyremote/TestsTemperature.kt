package app.tiinyremote

// Tests: the temperature test, run and kept.

internal fun Tests.keepTemp(list: List<TempRecord>) {
    if (list.isEmpty()) return
    for (r in list) TestTime.note(app, "temperature", r.id, r.took)
    tempKept.add(list)
    noteMeasured("temperature", list.map { it.id })
}

fun Tests.clearTempHistory() {
    tempKept.clear()
    ApiLog.add("Temperature statistics: cleared by you (Clear history)", "Test")
}

/** The temperature test of [models] on the NAS: now ([night] false) or tonight; without the NAS, on the phone. */
fun Tests.temperatureOnNas(models: List<ModelInfo>, night: Boolean) {
    if (models.isEmpty()) return
    onNas(_temperature, "temperature", titleOf("Temperature test", models), TempTest.spec(models), night) { temperatureBatch(models) }
}

/** The temperature test of [models] on the phone: each loaded in turn (others make room and come back at the end). */
fun Tests.temperatureBatch(models: List<ModelInfo>) = phoneTest("temperature", "Temperature test", models, _temperature, temperatureRun) { c ->
    val run = temperatureRun
    val done = ArrayList<TempRecord>()
    val missed = eachModel(c, models, "Temperature test", _temperature, run) { m, at, began ->
        val own = Sampling.own(m.id) ?: Sampling.LONG
        val phases = Work.labelled("Temperature test: ${m.name}") {
            TempTest.measure(c, m, own.think, own.answer, { run.stop }) { _temperature.value = "Testing: $at${m.name}: $it" }
        }
        // The model a stop cut off has no verdict: not kept in the statistics (5.8.31, as on the NAS).
        if (!run.stop) {
            done += TempTest.build(m.id, m.name, own.think, own.answer, phases, false).copy(took = (System.currentTimeMillis() - began) / 1000.0)
            noteVersions(mapOf("temperature:${m.testKey}" to m.versionLabel))
        }
    }
    keepTemp(done)
    for (r in done) ApiLog.add(r.report, "Test", isProblem = false)
    closing("Temperature test", run.stop, done.size, "model" to "already through", missed, "Not tested", TempTest.summary(done))
}

fun Tests.stopTemperatureTest() = stopPhone("Temperature test", temperatureRun)
