package app.tiinyremote

import org.json.JSONObject

// The Science test as a part of its own (5.8.153): its models, what each still owes, and its start.

/** The models chosen for the Science test (ids). */
fun Tests.scienceSet(): List<String> = prefs.getString("set_science.models", null).orEmpty().split('\n').filter { it.isNotBlank() }

fun Tests.setScienceSet(ids: List<String>) = prefs.edit().putString("set_science.models", ids.joinToString("\n")).apply()

/** Each model's newest Science result that still counts (not one of an older version of the model), by test name. */
internal fun Tests.scienceLatest(models: List<ModelInfo>): Map<String, QualityRecord> {
    val seen = json("result_versions")
    val byName = models.associateBy { it.testKey }
    return _qualityHistory.value.filter { it.set == QualityMath.SCIENCE && !it.average.isNaN() }.groupBy { it.model }
        .filter { (name, _) -> byName[name]?.let { m -> !oldVersion(seen, "${QualityMath.SCIENCE}:$name", m) } == true }
        .mapValues { (_, l) -> l.maxBy { it.at } }
}

/** The models of [models] sent to the NAS for the Science test and still without a newer result (see [ScienceMath.SENT_MS]). */
internal fun Tests.scienceWaiting(models: List<ModelInfo>, now: Long = System.currentTimeMillis()): Set<String> {
    val sent = json("science_sent")
    val newest = _qualityHistory.value.filter { it.set == QualityMath.SCIENCE }.groupBy { it.model }.mapValues { (_, l) -> l.maxOf { it.at } }
    return models.filter { m -> sent.optLong(m.testKey, 0L).let { at -> at > 0 && now - at < ScienceMath.SENT_MS && at > (newest[m.testKey] ?: 0L) } }.map { it.id }.toSet()
}

/** [models] are at the NAS with the job [jobId]: left out of the next one. Called once the job is sent, never before. */
internal fun Tests.scienceSent(jobId: String, models: List<ModelInfo>) {
    val marks = ScienceMath.marked(json("science_sent"), json("science_jobs"), jobId, models.map { it.testKey }, System.currentTimeMillis())
    prefs.edit().putString("science_sent", marks.first.toString()).putString("science_jobs", marks.second.toString()).apply()
}

/** A job taken out of the queue (✕, 5.9.1): if it was a Science job, its models can be asked again at once, not only a day later. */
internal fun Tests.scienceUntry(jobId: String) {
    val marks = ScienceMath.unmarked(json("science_sent"), json("science_jobs"), jobId) ?: return
    prefs.edit().putString("science_sent", marks.first.toString()).putString("science_jobs", marks.second.toString()).apply()
}

/** What a tap would ask of [models] (those waiting at the NAS left out). */
internal fun Tests.sciencePlan(models: List<ModelInfo>): ScienceMath.Plan {
    val latest = scienceLatest(models)
    val waiting = scienceWaiting(models)
    return ScienceMath.plan(models.filter { it.id !in waiting }.map { it.id to latest[it.testKey] })
}

/**
 * Starts the Science test for [models]: one job a tap ([ScienceMath.Plan]). The models with open questions first,
 * asked those alone; else the others, asked all. [nas]: on the NAS agent ([night]: tonight), else on the phone.
 * No grader: the app checks every answer; the first model stands in where the request names one.
 */
fun Tests.scienceStart(models: List<ModelInfo>, nas: Boolean, night: Boolean) {
    val p = sciencePlan(models)
    val set = QualityMath.SCIENCE_SET
    val partial = p.part.isNotEmpty()
    val ask = models.filter { it.id in (if (partial) p.part else p.full) }
    if (ask.isEmpty()) return
    val only = if (partial) set.copy(tasks = set.tasks.filter { it.id in p.partTasks }) else set
    val redo = if (partial) p.partTasks.toSet() else emptySet()
    if (nas || night) qualityOnNas(ask, ask.first(), night, only = only, redo = redo, sent = { scienceSent(it, ask) })
    else phoneStart("The science test") { qualityTest(ask, ask.first(), only = only, redo = redo) }
}

/**
 * The Science test by itself (Test automations → Science), in a night with nothing else queued: first up to
 * [most] models with open questions (those alone), else one model without a result (all questions take hours).
 * Null: nothing to send. The caller marks [ScienceJob.ask] once the job is sent ([scienceSent]): marked here, a job the
 * NAS didn't take left its models out for a day (until 5.9.0).
 */
internal fun Tests.scienceAuto(models: List<ModelInfo>, most: Int = 3): ScienceJob? {
    val chats = testable(models)
    val latest = scienceLatest(chats)
    val waiting = scienceWaiting(chats)
    val free = chats.filter { it.id !in waiting }
    val p = ScienceMath.plan(free.filter { latest[it.testKey] != null }.map { it.id to latest[it.testKey] })
    val set = QualityMath.SCIENCE_SET
    val part = free.filter { it.id in p.part }.take(most)
    val ask = part.ifEmpty { free.filter { latest[it.testKey] == null }.take(1) }
    if (ask.isEmpty()) return null
    val tasks = if (part.isEmpty()) set.tasks else ScienceMath.plan(part.map { it.id to latest[it.testKey] }).partTasks.let { open -> set.tasks.filter { it.id in open } }
    val title = setShort(set.id) + " · " + count(ask.size, "model") + if (part.isEmpty()) "" else ", " + count(tasks.size, "open question")
    return ScienceJob(title, qSpec(ask, ask.first(), set.copy(tasks = tasks)), if (part.isEmpty()) emptySet() else tasks.map { it.id }.toSet(), ask)
}

/** A Science job to send by itself: [redo], the questions asked again (empty: all), and the models in it. */
internal class ScienceJob(val title: String, val spec: JSONObject, val redo: Set<String>, val ask: List<ModelInfo>)
