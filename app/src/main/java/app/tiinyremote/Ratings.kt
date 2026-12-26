package app.tiinyremote

import android.content.Context
import org.json.JSONObject

/**
 * Your own mark on something the Tiiny made (5.8.113, decided 23 Dec 2026): 👍 Good or 👎 Not good under a result.
 * Kept per result and counted per model, as a figure of your own for the functions no test can rank (images, speech,
 * music, video, 3D). Only on the phone, with the app's other settings (so in the backup too); never sent anywhere.
 */
object Ratings {
    /** How many marks are kept: the newest. */
    const val KEEP = 5000

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("ratings", Context.MODE_PRIVATE)
    private val lock = Any()
    /** Counts up with every mark, so what shows them is drawn again. */
    val changes = kotlinx.coroutines.flow.MutableStateFlow(0)

    /** Read once and kept (a Gallery of results asks for each card's mark at every redraw). */
    @Volatile private var kept: JSONObject? = null

    private fun all(ctx: Context): JSONObject = kept ?: synchronized(lock) {
        kept ?: runCatching { JSONObject(prefs(ctx).getString("marks", "{}") ?: "{}") }.getOrDefault(JSONObject()).also { kept = it }
    }

    /** 1: good, -1: not good, 0: no mark. */
    fun of(ctx: Context, entryId: String): Int = all(ctx).optJSONObject(entryId)?.optInt("v", 0) ?: 0

    /** Sets the mark of a result; the same mark again takes it back. */
    fun mark(ctx: Context, entryId: String, model: String, kind: String, value: Int) = synchronized(lock) {
        val o = JSONObject(all(ctx).toString())
        if (o.optJSONObject(entryId)?.optInt("v", 0) == value) o.remove(entryId)
        else o.put(entryId, JSONObject().put("v", value).put("m", model).put("k", kind).put("at", System.currentTimeMillis()))
        // A copy is kept, so a reader that holds the old one never sees it change under its hands.
        val next = JSONObject(trim(o).toString())
        prefs(ctx).edit().putString("marks", next.toString()).apply()
        kept = next
        changes.value++
    }

    /** The newest [KEEP] marks. */
    internal fun trim(o: JSONObject, keep: Int = KEEP): JSONObject {
        if (o.length() <= keep) return o
        val old = o.keys().asSequence().toList().sortedBy { o.optJSONObject(it)?.optLong("at", 0L) ?: 0L }.take(o.length() - keep)
        old.forEach { o.remove(it) }
        return o
    }

    /** A model's marks: good and not good. */
    fun forModel(ctx: Context, model: String): Pair<Int, Int> = count(all(ctx), model)

    /** How many results carry a mark (5.8.115): the review looks at Create's functions again when this changed. */
    fun total(ctx: Context): Int = all(ctx).length()

    /** Your marks per model as lines for the review ("org/name: 5 good, 1 not good"); blank: none yet. */
    fun lines(ctx: Context): String {
        val o = all(ctx)
        val models = o.keys().asSequence().mapNotNull { o.optJSONObject(it)?.optString("m")?.takeIf { m -> m.isNotBlank() } }.distinct().sorted().toList()
        if (models.isEmpty()) return ""
        return "The user's own marks on finished results from this Tiiny (measured here; they outrank benchmarks):\n" +
            models.joinToString("\n") { m -> count(o, m).let { (up, down) -> "$m: $up good, $down not good" } }
    }

    internal fun count(o: JSONObject, model: String): Pair<Int, Int> {
        var up = 0
        var down = 0
        for (k in o.keys()) {
            val e = o.optJSONObject(k) ?: continue
            if (e.optString("m") != model) continue
            if (e.optInt("v") > 0) up++ else if (e.optInt("v") < 0) down++
        }
        return up to down
    }

    /** "5 good · 1 not good", or null without a mark. */
    fun said(ctx: Context, model: String): String? = forModel(ctx, model).let { (up, down) -> if (up + down == 0) null else "$up good · $down not good" }
}
