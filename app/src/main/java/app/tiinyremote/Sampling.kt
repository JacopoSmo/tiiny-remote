package app.tiinyremote

import android.content.Context
import org.json.JSONObject

/**
 * Sampling per chat model (5.8.27, Models → ⓘ): the temperature while it thinks and the one for the answer, and the
 * penalty used once after a loop. "Model card" (nothing kept here) is the standard: Qwen's own values for Qwen
 * models (Tools.sampling), nothing for the others. Looser thinking with a tighter answer helps long tasks on
 * quantized models, which tend to go round in circles.
 *
 * A request carries one temperature, so the two apply round by round: a round with thinking gets the thinking one, a
 * round without (tool steps of an automation, short helper answers) the answer one.
 */
object Sampling {
    /**
     * [longOnly]: only for long tasks in the background (Automate, Code's Build, jobs on the NAS); chats keep the
     * model card's values.
     */
    data class Own(val think: Double, val answer: Double, val penalty: Double, val longOnly: Boolean) {
        fun json(): JSONObject = JSONObject().put("think", think).put("answer", answer).put("penalty", penalty).put("long_only", longOnly)
    }

    /** The long-task profile: looser thinking, tighter answer, a gentle penalty after a loop. */
    val LONG = Own(0.93, 0.7, 0.5, longOnly = true)
    const val CARD_PENALTY = 1.5

    @Volatile private var all: Map<String, Own> = emptyMap()
    private var prefs: android.content.SharedPreferences? = null
    private var slots: android.content.SharedPreferences? = null

    fun init(ctx: Context) {
        val p = ctx.applicationContext.getSharedPreferences("sampling", Context.MODE_PRIVATE)
        prefs = p
        slots = ctx.applicationContext.getSharedPreferences("sampling_own", Context.MODE_PRIVATE)
        all = p.all.mapNotNull { (id, v) -> parse(v as? String)?.let { id to it } }.toMap()
    }

    internal fun parse(text: String?): Own? = runCatching {
        val o = JSONObject(text ?: return null)
        Own(temp(o.getDouble("think")), temp(o.getDouble("answer")), o.optDouble("penalty", CARD_PENALTY).coerceIn(0.0, 2.0), o.optBoolean("long_only", false))
    }.getOrNull()

    /** A temperature a model can work with: 0.05 to 2 (0 is greedy decoding, which makes thinking repeat). */
    fun temp(v: Double) = v.coerceIn(0.05, 2.0)

    /** The model's own values, or null: the model card's. */
    fun own(model: String): Own? = all[model]

    /** The values for this request, or null: the model card's. [long]: a long task in the background. */
    fun of(model: String, long: Boolean): Own? = all[model]?.takeIf { !it.longOnly || long }

    /** The presence penalty for the one try after a loop in the thinking (0: none). */
    fun loopPenalty(model: String, long: Boolean): Double = of(model, long)?.penalty ?: CARD_PENALTY

    fun set(model: String, own: Own?) {
        all = if (own == null) all - model else all + (model to own)
        prefs?.edit()?.apply { if (own == null) remove(model) else putString(model, own.json().toString()) }?.apply()
    }

    /**
     * The values you typed for a model, in a slot of their own (5.8.28): they stay while the model is set to "Model
     * card" or "Long tasks" and come back with "Own values" (they were lost when you looked at another choice).
     */
    fun slot(model: String): Own? = parse(slots?.getString(model, null))

    fun keepSlot(model: String, own: Own) {
        slots?.edit()?.putString(model, own.json().toString())?.apply()
    }

    /** Every model with its own values, for the NAS agent (its jobs are all long tasks). */
    fun forNas(): JSONObject = JSONObject().apply { for ((id, o) in all) put(id, o.json()) }

    /** "0.93 · 0.7" for a line of text. */
    fun label(o: Own) = "thinking ${num(o.think)} · answer ${num(o.answer)}" + (if (o.longOnly) " · long tasks only" else "")

    fun num(v: Double) = if (v == Math.rint(v)) "%.1f".format(java.util.Locale.ENGLISH, v) else "%.2f".format(java.util.Locale.ENGLISH, v).trimEnd('0')
}
