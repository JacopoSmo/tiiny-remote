package app.tiinyremote

import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * What this app has the Tiiny working on, so a tap on ⏳ can say it ("Quality test: grading Summary").
 *
 * The app's chat requests carry app_id = [APP_ID]: the Tiiny lists each task under the name its request carried (in
 * /api/v1/npu/status → occupants) and counts tokens per name (/api/v1/statistics/), so the app's work shows apart from
 * Tiiny's own apps and other programs. The NAS agent sends [NAS_APP_ID].
 */
object Work {
    const val APP_ID = "Tiiny Remote"
    const val NAS_APP_ID = "Tiiny Remote NAS"
    /** The name the live image preview's requests carry (kept as it always was; the token count lists it apart). */
    const val IMAGE_APP_ID = "tiinyremote"

    /**
     * A request of this app the Tiiny is working on: for which model, what for, since when. [step]: how far a long job
     * is ("rendering, 50%"), as the job itself last said. [who]: whose line it is ("This app", or "Agent" / "Process"
     * for an automation); [go]: the page it runs on, for "Go to job".
     */
    data class Running(val model: String, val what: String, val since: Long, val step: String = "", val who: String = "This app", val go: String = "")

    private val label = ThreadLocal<String?>()
    private val running = ConcurrentHashMap<Long, Running>()
    private val ids = AtomicLong()
    /** The long job this thread runs ([job]): its requests belong to it and aren't listed on their own. */
    private val held = ThreadLocal<Long?>()
    /** How many [job]s run now. */
    private val jobs = java.util.concurrent.atomic.AtomicInteger()
    /** Counts up whenever the app's work starts, ends or moves to another model: what shows ⏳ follows it. */
    val changes = kotlinx.coroutines.flow.MutableStateFlow(0)

    /**
     * Runs [block] as one job of the app, listed for its whole run with what it's for (5.8.52). Before, only single
     * requests were listed: a video or 3D model showed for the seconds of its start and not while it rendered, and an
     * image with preview not at all, so ⏳ said "a program without a name". [model] may be blank until [model] says it.
     * A job inside a job counts as the outer one. [block] must stay on this thread (no suspending inside).
     */
    fun <T> job(model: String, what: String, go: String = "", block: () -> T): T {
        if (held.get() != null) return block()
        val id = ids.incrementAndGet()
        running[id] = Running(model, what, System.currentTimeMillis(), go = go)
        held.set(id)
        jobs.incrementAndGet()
        changes.value++
        try {
            return labelled(what, block)
        } finally {
            jobs.decrementAndGet()
            held.set(null)
            running.remove(id)
            changes.value++
        }
    }

    /** Jobs that aren't tied to one thread ([hold]): an automation on the phone, which changes threads as it runs. */
    private val ambient = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()

    /**
     * Lists a job that changes threads until [release] (5.8.53: an agent or process running on the phone). While one
     * is held, the app's requests that say nothing of their own belong to it and aren't listed beside it.
     */
    fun hold(who: String, what: String, go: String = ""): Long {
        val id = ids.incrementAndGet()
        running[id] = Running("", what, System.currentTimeMillis(), who = who, go = go)
        ambient.add(id)
        changes.value++
        return id
    }

    fun release(id: Long) {
        ambient.remove(id)
        running.remove(id)
        changes.value++
    }

    /** What the NAS is working on now, as its running job says it (title, progress, models): names the models in use. */
    val nasNow = kotlinx.coroutines.flow.MutableStateFlow("")

    /** True when the NAS's running job names this model (5.8.54: a model the NAS tested showed no ⏳, its grader did). */
    fun nasUses(modelId: String, text: String = nasNow.value): Boolean {
        val short = modelId.substringAfterLast('/')
        return short.length >= 4 && text.contains(short, ignoreCase = true)
    }

    /**
     * Lists work the app started elsewhere (an automation on the NAS) until [release]: said by kind and name, with
     * its model marked. Unlike [hold] it claims none of the app's own requests.
     */
    fun note(who: String, what: String, go: String, model: String): Long {
        val id = ids.incrementAndGet()
        running[id] = Running(model, what, System.currentTimeMillis(), who = who, go = go)
        changes.value++
        return id
    }

    /** How far a held job is. */
    fun stepOf(id: Long, text: String) {
        running.computeIfPresent(id) { _, r -> r.copy(step = text) }
    }

    /** How far this thread's job is, in the job's own words. */
    fun step(text: String) {
        val id = held.get() ?: return
        running.computeIfPresent(id) { _, r -> r.copy(step = text) }
    }

    /** The model this thread's job works with (known once it's chosen or loaded). */
    fun model(modelId: String) {
        val id = held.get() ?: return
        if (modelId.isBlank() || running[id]?.model == modelId) return
        running.computeIfPresent(id) { _, r -> r.copy(model = modelId) }
        changes.value++
    }

    /**
     * True while a job of the app runs ([job]) or one is held ([hold]): a Translate or Create step, an automation on
     * the phone. Work started elsewhere ([note]) and single requests don't count.
     */
    fun jobRunning(): Boolean = jobs.get() > 0 || ambient.isNotEmpty()

    /** True while the app itself has work on [modelId]: ⏳ shows at once, before the Tiiny reports it. */
    fun busy(modelId: String): Boolean = running.values.any { it.model.isNotBlank() && same(it.model, modelId) }

    private fun same(a: String, b: String) = a == b || a.substringAfterLast('/') == b.substringAfterLast('/')

    /** Runs [block] with the app's requests in it labelled [what] (they run on this thread, as all requests here do). */
    fun <T> labelled(what: String, block: () -> T): T {
        val before = label.get()
        label.set(what)
        try {
            return block()
        } finally {
            label.set(before)
        }
    }

    /** Names a chat request's body with the app (if it carries no name yet). */
    fun name(body: JSONObject?) {
        if (body != null && !body.has("app_id")) body.put("app_id", APP_ID)
    }

    /** Notes a request to [path] for the model in [body] while [block] runs. */
    fun <T> track(path: String, body: JSONObject?, block: () -> T): T {
        val model = body?.optString("model").orEmpty()
        LoadStream.noteBeside(model) // beside a load still under way: said (5.8.86)
        // Inside a job: the request is part of it (and tells it its model, if the job didn't know yet).
        if (held.get() != null) {
            this.model(model)
            return block()
        }
        // A request that says nothing of its own while an automation runs is that automation's.
        val of = if (label.get() == null) ambient.firstOrNull() else null
        if (of != null) {
            if (model.isNotBlank() && running[of]?.model != model) {
                running.computeIfPresent(of) { _, r -> r.copy(model = model) }
                changes.value++
            }
            return block()
        }
        val id = ids.incrementAndGet()
        running[id] = Running(model, label.get() ?: whatOf(path), System.currentTimeMillis())
        changes.value++
        try {
            return block()
        } finally {
            running.remove(id)
            changes.value++
        }
    }

    /** The app's requests at work now, for [modelId] (all of them when blank), oldest first. */
    fun now(modelId: String = ""): List<Running> =
        running.values.filter { modelId.isBlank() || it.model.isBlank() || same(it.model, modelId) }.sortedBy { it.since }

    internal fun whatOf(path: String): String = when {
        "chat/completions" in path -> "a chat request (a helper job, or a tool)"
        "images" in path -> "an image"
        "audio/speech" in path -> "speech"
        "audio/transcriptions" in path -> "a transcription"
        "embeddings" in path -> "the projects' search"
        "rerank" in path -> "the projects' search (ranking)"
        "video" in path -> "a video"
        "3d" in path -> "a 3D model"
        "music" in path -> "music"
        else -> path
    }

    /** One task the Tiiny lists for a model: who asked (app), the kind of work, since when, how many more wait. */
    data class Task(val app: String, val kind: String, val since: Long?, val waiting: Int)

    /**
     * The tasks the Tiiny lists for [modelId] in /api/v1/npu/status (its "occupants": per app the models it uses, each
     * with its active tasks). Unnamed requests show as "API".
     */
    fun tasksOf(npu: JSONObject, modelId: String): List<Task> {
        val out = ArrayList<Task>()
        val occ = npu.optJSONArray("occupants") ?: return out
        for (i in 0 until occ.length()) {
            val app = occ.optJSONObject(i) ?: continue
            val models = app.optJSONArray("activate_model") ?: continue
            for (j in 0 until models.length()) {
                val m = models.optJSONObject(j) ?: continue
                val name = m.optString("model_name")
                if (name != modelId && name.substringAfterLast('/') != modelId.substringAfterLast('/')) continue
                val active = m.optJSONArray("active_tasks")
                val n = active?.length() ?: 0
                for (k in 0 until n) {
                    val t = active!!.optJSONObject(k) ?: continue
                    val who = t.optString("app_id").ifBlank { app.optString("app_id") }.ifBlank { "API" }
                    val kind = t.optString("display_type").ifBlank { t.optString("modality") }.ifBlank { "work" }
                    val at = t.optDouble("started_at").takeIf { !it.isNaN() && it > 0 }?.let { if (it < 1e11) (it * 1000).toLong() else it.toLong() }
                    out.add(Task(who, kind, at, 0))
                }
                val extra = m.optInt("active_request_count", 0) - n
                if (extra > 0) {
                    if (out.isNotEmpty() && n > 0) out[out.lastIndex] = out.last().copy(waiting = extra)
                    else out.add(Task(app.optString("app_id").ifBlank { "API" }, "work", null, extra - 1))
                }
            }
        }
        return out
    }
}
