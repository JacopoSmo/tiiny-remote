package app.tiinyremote

import android.content.Context

/**
 * A model's kept measurements start afresh when the model was updated (5.8.96). 22 Dec 2026: the updated
 * Qwen-Image-2.1 made an image in 133 s where the version before took 205 s, and registers 63% of the NPU, before
 * 52%. Figures of the old version say nothing about the new one, and mixed with new ones they spoil every estimate.
 *
 * The Tiiny lists a version for every installed model; the one each model's figures belong to is kept here. When the
 * list shows another, only that model's figures go: its timings (loading, chat, image, OCR), its test durations, its
 * learnt memory share, its learnt step count and its NAS job time. Test results aren't touched: they carry their
 * model's version themselves and are marked out of date (Gaps).
 *
 * Once, at the first start with this: everything kept starts afresh, because no figure so far has a version with it.
 */
object ModelFresh {
    @Volatile private var store: android.content.SharedPreferences? = null
    @Volatile private var app: Context? = null

    fun init(ctx: Context) {
        app = ctx.applicationContext
        store = ctx.applicationContext.getSharedPreferences("model_versions", Context.MODE_PRIVATE)
        // The stores the figures live in, read before anything is taken out of them (Tests reads them again later).
        Timings.load(ctx.applicationContext)
        MemLearn.load(ctx.applicationContext)
    }

    /** The models whose version isn't the one kept for them (a model seen for the first time is none of them). */
    internal fun changed(kept: Map<String, String>, now: Map<String, String>): List<String> =
        now.filter { (id, v) -> v.isNotBlank() && !kept[id].isNullOrBlank() && kept[id] != v }.keys.sorted()

    /** When [id]'s figures last started afresh (ms; 0: never): what the NAS agent measured before doesn't come back. */
    fun since(id: String): Long = store?.let { maxOf(it.getLong("at|$id", 0L), it.getLong("at|*", 0L)) } ?: 0L

    /** When [id] itself was last seen updated (ms; 0: not since 5.8.96): a result from before is out of date (Gaps). */
    fun updated(id: String): Long = store?.getLong("at|$id", 0L) ?: 0L

    /** The installed models as the Tiiny lists them now (every reading of the list comes through here). */
    @Synchronized
    fun seen(models: List<ModelInfo>) {
        val p = store ?: return
        val ctx = app ?: return
        val now = models.filter { it.versionLabel.isNotBlank() }.associate { it.id to it.versionLabel }
        if (now.isEmpty()) return
        if (!p.getBoolean("begun", false)) {
            Timings.clear()
            MemLearn.forgetAll()
            Learnt.forgetSteps(null)
            TestTime.forget(ctx, null)
            JobTime.forget(ctx, null)
            p.edit().putBoolean("begun", true).putLong("at|*", System.currentTimeMillis()).apply { for ((id, v) in now) putString("v|$id", v) }.apply()
            ApiLog.add("Kept measurements start afresh once (5.8.96): timings, test durations, learnt memory shares, learnt steps and job times. " +
                "None of them had its model's version with it. From now on a model's figures start afresh when the model was updated; test results stay.", "Models")
            return
        }
        val kept = now.keys.associateWith { p.getString("v|$it", "").orEmpty() }
        val fresh = changed(kept, now)
        for (id in fresh) {
            val m = models.first { it.id == id }
            Timings.forget(id)
            MemLearn.forgetOne(id)
            Learnt.forgetSteps(id)
            TestTime.forget(ctx, m)
            JobTime.forget(ctx, m)
            ApiLog.add("${m.name} was updated (version ${kept[id]} → ${now[id]}): its timings, memory figures and estimates start afresh.", "Models")
        }
        if (fresh.isNotEmpty() || now.any { (id, v) -> kept[id] != v }) {
            p.edit().apply {
                for ((id, v) in now) putString("v|$id", v)
                for (id in fresh) putLong("at|$id", System.currentTimeMillis())
            }.apply()
        }
    }
}
