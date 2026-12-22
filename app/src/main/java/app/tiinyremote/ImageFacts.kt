package app.tiinyremote

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * What the Tiiny itself says about an image model (5.8.94; its developer pages, read 22 Dec 2026): the sizes it
 * accepts (GET /v1/image/resolutions), its default number of steps and how many reference images a request may carry
 * (GET /v1/image/status). Until now the app read sizes and the reference limit out of the model's description text
 * ("1024x1024", "up to N reference images") and knew the default steps only after a first image. Kept per model, also
 * across starts of the app; the description stands in where the Tiiny hasn't answered (a model never loaded here).
 */
object ImageFacts {
    data class Facts(val sizes: List<Pair<Int, Int>>, val steps: Int?, val refs: Int?)

    private val known = java.util.concurrent.ConcurrentHashMap<String, Facts>()
    private val asked = java.util.concurrent.ConcurrentHashMap<String, Long>()
    @Volatile private var store: android.content.SharedPreferences? = null
    /** Counts up when something new was learnt: the Create page follows it. */
    val changes = kotlinx.coroutines.flow.MutableStateFlow(0)

    /** Asked again for a model at most this often. */
    private const val EVERY_MS = 10 * 60_000L

    fun load(ctx: Context) {
        val p = ctx.getSharedPreferences("image_facts", Context.MODE_PRIVATE)
        store = p
        known.clear()
        for ((k, v) in p.all) if (v is String) runCatching { from(JSONObject(v)) }.getOrNull()?.let { known[k] = it }
    }

    fun of(model: String?): Facts? = model?.let { known[it] }

    /** The sizes the Tiiny lists for [model]; null: it hasn't said (or fewer than one). */
    fun sizes(model: String?): List<Pair<Int, Int>>? = of(model)?.sizes?.takeIf { it.isNotEmpty() }
    fun steps(model: String?): Int? = of(model)?.steps
    fun refs(model: String?): Int? = of(model)?.refs

    /** The two answers read: sizes of at least 64 px a side, steps and reference limit above 0; null: nothing in them. */
    internal fun parse(resolutions: JSONObject?, status: JSONObject?): Facts? {
        val list = resolutions?.optJSONArray("resolutions") ?: resolutions?.optJSONObject("data")?.optJSONArray("resolutions")
        val sizes = LinkedHashSet<Pair<Int, Int>>()
        if (list != null) for (i in 0 until list.length()) list.optJSONObject(i)?.let { o ->
            val w = o.optInt("width"); val h = o.optInt("height")
            if (w >= 64 && h >= 64) sizes.add(w to h)
        }
        val st = status?.optJSONObject("data") ?: status
        val steps = st?.optJSONObject("defaults")?.optInt("steps", 0)?.takeIf { it > 0 }
        val refs = st?.optInt("max_input_images", 0)?.takeIf { it > 0 }
        return if (sizes.isEmpty() && steps == null && refs == null) null else Facts(sizes.toList(), steps, refs)
    }

    private fun json(f: Facts) = JSONObject().put("sizes", JSONArray(f.sizes.map { JSONArray().put(it.first).put(it.second) }))
        .apply { f.steps?.let { put("steps", it) }; f.refs?.let { put("refs", it) } }

    private fun from(o: JSONObject): Facts {
        val a = o.optJSONArray("sizes") ?: JSONArray()
        return Facts((0 until a.length()).mapNotNull { a.optJSONArray(it) }.map { it.optInt(0) to it.optInt(1) },
            o.optInt("steps", 0).takeIf { it > 0 }, o.optInt("refs", 0).takeIf { it > 0 })
    }

    /**
     * Asks the Tiiny about [model] (quietly: a model that isn't loaded may get no answer, which is no fault). What comes
     * replaces what was kept, part by part: an answer without sizes leaves the kept sizes. Said in the log when it
     * differs from what was known. Runs on a background thread.
     */
    fun ask(c: DeviceClient, model: String) {
        if (model.isBlank()) return
        val now = System.currentTimeMillis()
        if (now - (asked[model] ?: 0L) < EVERY_MS) return
        asked[model] = now
        fun get(path: String) = runCatching { c.request("GET", "$path?model=${c.quote(model)}", null, 15, log = false, quiet = true).takeIf { it.ok }?.json() }.getOrNull()
        // No answer (the model isn't loaded, say): asked again after half a minute, not after ten.
        val got = parse(get("/v1/image/resolutions"), get("/v1/image/status")) ?: run { asked[model] = now - EVERY_MS + 30_000L; return }
        val old = known[model]
        val merged = Facts(got.sizes.ifEmpty { old?.sizes.orEmpty() }, got.steps ?: old?.steps, got.refs ?: old?.refs)
        if (merged == old) return
        known[model] = merged
        store?.edit()?.putString(model, json(merged).toString())?.apply()
        ApiLog.add("${model.substringAfterLast('/')}: the Tiiny lists ${count(merged.sizes.size, "size")}" +
            (merged.steps?.let { ", $it steps by default" } ?: "") + (merged.refs?.let { ", up to ${count(it, "reference image")}" } ?: "") +
            " (asked from its image service; the model's description said this until now)", "Create", isProblem = false)
        changes.value++
    }
}
