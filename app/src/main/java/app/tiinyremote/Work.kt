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

    /** A request of this app the Tiiny is working on: for which model, what for, since when. */
    data class Running(val model: String, val what: String, val since: Long)

    private val label = ThreadLocal<String?>()
    private val running = ConcurrentHashMap<Long, Running>()
    private val ids = AtomicLong()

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
        val id = ids.incrementAndGet()
        running[id] = Running(model, label.get() ?: whatOf(path), System.currentTimeMillis())
        try {
            return block()
        } finally {
            running.remove(id)
        }
    }

    /** The app's requests at work now, for [modelId] (all of them when blank), oldest first. */
    fun now(modelId: String = ""): List<Running> =
        running.values.filter { modelId.isBlank() || it.model.isBlank() || it.model == modelId }.sortedBy { it.since }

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
