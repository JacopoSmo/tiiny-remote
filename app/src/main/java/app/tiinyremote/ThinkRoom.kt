package app.tiinyremote

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ceil

/**
 * How much room (max_tokens) a model gets to think and answer, learnt from its own answers: per model, depth and
 * place ("chat", Code's "ask" and "build"). Until [MIN_ANSWERS] answers at that depth finished, today's fixed room;
 * then what 9 of 10 of them needed, plus half again, between [FLOOR] and the place's Max ([cap]). Answers cut off at the limit count
 * as needing half again more; loops and stopped answers don't count. Kept across restarts.
 */
object ThinkRoom {
    const val MIN_ANSWERS = 10
    const val KEEP = 30
    const val FLOOR = 4096
    val LEVELS = listOf("low", "medium", "high", "veryhigh", "max", "manual")
    /** Manual: the room you type, in k tokens (learning still applies from it). */
    const val MANUAL_MIN_K = 1
    const val MANUAL_MAX_K = 256

    /**
     * The fixed room before enough answers (5.6.7, after issue #1: 16k wasn't enough for a Build at Low):
     * Chat 4k · 8k · 16k · 24k · 48k; Ask and Learn 8k · 16k · 24k · 32k · 64k; Build 16k · 32k · 48k · 64k · 128k.
     */
    fun default(place: String, level: String): Int {
        val k = when (place) {
            "chat" -> listOf(4, 8, 16, 24, 48)
            "build" -> listOf(16, 32, 48, 64, 128)
            else -> listOf(8, 16, 24, 32, 64)
        }
        // Manual without a value typed yet: as Max.
        return k[LEVELS.indexOf(level).coerceIn(0, k.lastIndex)] * 1024
    }

    private fun manualPrefs(ctx: Context) = ctx.getSharedPreferences("think_room_manual", Context.MODE_PRIVATE)

    /** The room typed for Manual in [place], in tokens (Max until one is typed). */
    fun manual(ctx: Context, place: String): Int =
        manualPrefs(ctx).getInt(place, 0).takeIf { it > 0 } ?: default(place, "max")

    fun setManual(ctx: Context, place: String, k: Int) =
        manualPrefs(ctx).edit().putInt(place, k.coerceIn(MANUAL_MIN_K, MANUAL_MAX_K) * 1024).apply()

    /** The fixed room for [level] in [place]: Manual's is the one typed. */
    fun fixed(ctx: Context, place: String, level: String): Int = if (level == "manual") manual(ctx, place) else default(place, level)

    /** The most a place ever gives: its Max. */
    fun cap(place: String): Int = default(place, "max")

    /** The most [level] in [place] ever gets: Max, or the Manual room when that's larger. */
    fun capFor(ctx: Context, place: String, level: String): Int = maxOf(cap(place), fixed(ctx, place, level))

    data class Seen(val tokens: Int, val cut: Boolean)

    /**
     * The learnt room from [seen] (null: too few answers yet): what 9 of 10 needed, plus half; never below half the
     * fixed room ([fixed]) or [FLOOR]; and an answer cut off among the last 10 asks for twice the room it had, so the
     * room grows back as soon as it's too small (a cut answer alone would hide among the top tenth).
     */
    fun learnt(seen: List<Seen>, fixed: Int = FLOOR, cap: Int = 32768): Int? {
        val lastCut = seen.takeLast(10).filter { it.cut }.maxOfOrNull { it.tokens }
        // Too few answers to learn from, but one was cut off: more room right away, the fixed room at least.
        if (seen.size < MIN_ANSWERS) return lastCut?.let { maxOf(fixed, it * 2).coerceIn(FLOOR, cap) }
        val needs = seen.map { if (it.cut) it.tokens * 1.5 else it.tokens.toDouble() }.sorted()
        val p90 = needs[(ceil(needs.size * 0.9).toInt() - 1).coerceIn(0, needs.lastIndex)]
        var room = ceil(p90 * 1.5 / 1024).toInt() * 1024
        lastCut?.let { room = maxOf(room, it * 2) }
        return room.coerceIn(maxOf(FLOOR, fixed / 2), cap)
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("think_room", Context.MODE_PRIVATE)
    private fun key(place: String, model: String, level: String) = "$place|$model|$level"

    private fun seen(ctx: Context, place: String, model: String, level: String): List<Seen> = try {
        val a = JSONArray(prefs(ctx).getString(key(place, model, level), "[]"))
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { Seen(it.optInt("t"), it.optBoolean("cut")) }
    } catch (e: Exception) {
        emptyList()
    }

    /** The room to give, and from how many answers it was learnt (0: the fixed room). */
    fun room(ctx: Context, place: String, model: String, level: String): Pair<Int, Int> {
        val s = seen(ctx, place, model, level)
        val fixed = fixed(ctx, place, level)
        // Manual may go past Max: its cap is the larger of the two.
        return learnt(s, fixed, capFor(ctx, place, level))?.let { it to s.size } ?: (fixed to 0)
    }

    /**
     * One answer (a whole question in Chat, a whole request in Code: its largest step, not each tool step) that
     * finished or was cut off at the limit; loops, stops, broken streams and unknown counts aren't kept.
     */
    @Synchronized
    fun note(ctx: Context, place: String, model: String, level: String, tokens: Int, cut: Boolean, looped: Boolean, stopped: Boolean) {
        if (looped || stopped || tokens <= 0 || level !in LEVELS) return
        val next = (seen(ctx, place, model, level) + Seen(tokens, cut)).takeLast(KEEP)
        val a = JSONArray()
        next.forEach { a.put(JSONObject().put("t", it.tokens).put("cut", it.cut)) }
        prefs(ctx).edit().putString(key(place, model, level), a.toString()).apply()
    }

    /** Forgets what was learnt for [model] (every place and depth): back to the fixed room. */
    @Synchronized
    fun reset(ctx: Context, model: String) {
        val p = prefs(ctx)
        p.edit().apply { p.all.keys.filter { it.split('|').getOrNull(1) == model }.forEach { remove(it) } }.apply()
    }

    /** "Low 6k* · Mid 9k* · High 8k · Max 24k" for one place; * = learnt. */
    fun line(ctx: Context, place: String, model: String): String = LEVELS.joinToString(" · ") { l ->
        val (r, n) = room(ctx, place, model, l)
        (when (l) { "medium" -> "Mid"; "veryhigh" -> "V.high"; "manual" -> "Manual"; else -> DEPTH_LABELS.getValue(l) }) + " ${r / 1024}k" + if (n > 0) "*" else ""
    }

    /** Anything recorded for [model] yet (Reset is offered then). */
    fun anyRecorded(ctx: Context, model: String): Boolean =
        prefs(ctx).all.keys.any { it.split('|').getOrNull(1) == model }
}
