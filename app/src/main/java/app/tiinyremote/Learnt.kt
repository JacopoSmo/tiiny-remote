package app.tiinyremote

import android.content.Context
import java.util.concurrent.ConcurrentHashMap

/**
 * What the Tiiny told the app about a model, kept across starts (5.8.57). Until now both were learnt anew after
 * every start, each time by a refused request:
 * - an image model's step count, which the live preview needs: the first image after a start was asked with a guess,
 *   refused ("stream_return_steps must be between 1 and steps (16)") and asked again;
 * - that a Read text model answers through the chat route: every photo was first sent to /v1/ocr, which GLM-OCR
 *   refuses ("does not support /v1/ocr. Use /v1/chat/completions with an image"), four times on 17 Dec.
 * - that a voice model refuses a cloned voice although it says it clones (5.8.62: MOSS-TTS-Nano answers "voice_clone
 *   requires only reference audio…"): it then speaks in its own voice, without being asked for the clone first.
 * A fact that no longer holds (a model updated) is corrected the same way it was learnt.
 */
object Learnt {
    private var prefs: android.content.SharedPreferences? = null
    private val steps = ConcurrentHashMap<String, Int>()
    private val chatOcr = ConcurrentHashMap<String, Boolean>()
    private val cloneRefused = ConcurrentHashMap<String, Boolean>()

    fun init(ctx: Context) {
        prefs = ctx.applicationContext.getSharedPreferences("learnt", Context.MODE_PRIVATE)
    }

    /** The image model's own step count, or null: not learnt yet. */
    fun steps(model: String): Int? = steps[model] ?: prefs?.getInt("steps|$model", 0)?.takeIf { it > 0 }?.also { steps[model] = it }

    /** [model] was updated (5.8.96): its step count is learnt again; null: every model's. */
    fun forgetSteps(model: String?) {
        val p = prefs ?: return
        val keys = p.all.keys.filter { it.startsWith("steps|") && (model == null || it == "steps|$model") }
        if (model == null) steps.clear() else steps.remove(model)
        if (keys.isNotEmpty()) p.edit().apply { keys.forEach { remove(it) } }.apply()
    }

    fun setSteps(model: String, n: Int) {
        if (model.isBlank() || n <= 0 || steps(model) == n) return
        steps[model] = n
        prefs?.edit()?.putInt("steps|$model", n)?.apply()
    }

    /** True once this Read text model sent the app to the chat route. */
    fun ocrByChat(model: String): Boolean = chatOcr[model] ?: (prefs?.getBoolean("ocrchat|$model", false) ?: false).also { chatOcr[model] = it }

    /** True once this voice model refused the saved (cloned) voice. */
    fun noClone(model: String): Boolean = cloneRefused[model] ?: (prefs?.getBoolean("noclone|$model", false) ?: false).also { cloneRefused[model] = it }

    fun setNoClone(model: String, yes: Boolean) {
        if (model.isBlank() || noClone(model) == yes) return
        cloneRefused[model] = yes
        prefs?.edit()?.putBoolean("noclone|$model", yes)?.apply()
    }

    fun setOcrByChat(model: String, yes: Boolean) {
        if (model.isBlank() || ocrByChat(model) == yes) return
        chatOcr[model] = yes
        prefs?.edit()?.putBoolean("ocrchat|$model", yes)?.apply()
    }
}

/**
 * Fits learnt from failed starts (5.8.84). A model's start can fail on a nearly full NPU though the Tiiny said it
 * fits: on 19 Dec 2026 d3-lite failed three times at 96% registered with 6.4 GB free ("Failed to load model from
 * memory") and loaded at once with the helper out. Per model the app keeps the most free NPU memory (GB, as the Tiiny
 * measures it) at which a start failed for lack of memory. Before a job loads the model into that much free memory or
 * less, one model goes first, by the one room order (Tools.firstToGo), instead of a try that is known to fail; it
 * comes back after the job like any model that made room. A start that works at that level or lower clears the entry.
 * The NAS agent keeps the same rule (2.9.28).
 */
object FitsLearnt {
    /** The entry after a failed start with [free] GB free: the largest such figure. */
    fun afterFail(had: Double?, free: Double): Double = maxOf(had ?: 0.0, free)

    /** Make room before the load? Yes when a start failed before with this much free memory or more. */
    fun roomFirst(had: Double?, free: Double?): Boolean = had != null && free != null && free <= had

    /** The entry after a start that worked with [free] GB free: gone when it worked at that level or lower. */
    fun afterLoad(had: Double?, free: Double?): Double? = if (roomFirst(had, free)) null else had

    private var prefs: android.content.SharedPreferences? = null
    private val known = ConcurrentHashMap<String, Double>()

    fun init(ctx: Context) {
        prefs = ctx.applicationContext.getSharedPreferences("fits_learnt", Context.MODE_PRIVATE)
        prefs?.all?.forEach { (k, v) -> (v as? Float)?.let { known[k] = it.toDouble() } }
    }

    fun of(model: String): Double? = known[model]

    /** Loads a job started itself, and when: it learns and clears for them with its own fresh reading (Tools). */
    private val jobLoads = ConcurrentHashMap<String, Long>()
    fun jobLoads(model: String, now: Long = System.currentTimeMillis()) { jobLoads[model] = now }
    /** Is the load of [model] seen at [now] a job's own (started within the last 10 minutes)? Then Models leaves it alone. */
    fun byJob(model: String, now: Long = System.currentTimeMillis()): Boolean = jobLoads[model]?.let { now - it in 0..600_000L } == true

    /** A start of [model] failed for lack of memory with [free] GB free. */
    fun failed(model: String, free: Double?) {
        if (model.isBlank() || free == null || free < 0) return
        val now = afterFail(known[model], free)
        if (known.put(model, now) != now) prefs?.edit()?.putFloat(model, now.toFloat())?.apply()
    }

    /** A start of [model] worked with [free] GB free. True: an entry was cleared by it. */
    fun loaded(model: String, free: Double?): Boolean {
        val had = known[model] ?: return false
        if (afterLoad(had, free) != null) return false
        known.remove(model)
        prefs?.edit()?.remove(model)?.apply()
        return true
    }
}
