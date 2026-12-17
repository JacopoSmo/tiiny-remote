package app.tiinyremote

import android.content.Context
import java.util.Locale

/**
 * What the NPU's memory really holds beside what the loaded models register (5.8.55). On 17 Dec 2026 a set of
 * models that had loaded together several times that day (99% registered) was refused three times running: the
 * Tiiny accepted each load and dropped it after about 35 s. After Unload all and loading the same models again it
 * worked. Whether memory of unloaded models stays behind wasn't known: the app never set the measured memory beside
 * the registered sum. Now it does, at every change on the NPU and at every dropped load.
 *
 * What the measurements showed the same afternoon (5.8.57): nothing stays behind. d3-lite (3.1 GB) was dropped five
 * times as the last model into 42.6 of 47.9 GB, with 5.3 GB free; the same eight models loaded when d3-lite went in
 * first and DaisyRose-27B-Turbo last (45.7 GB, the sum of their parts both times). So the order of loading matters,
 * and Unload all helped by changing it. Why the Tiiny drops the last one isn't known (asked of Tiiny support).
 */
object NpuRoom {
    /** From this registered fill on (the dropped model counted in), a dropped load is put down to a full NPU. */
    const val NEARLY_FULL = 95.0

    /** "46.1 of 48.0 GB (96%)", or null when the Tiiny doesn't measure it. */
    fun measured(mem: Pair<Double, Double>?): String? {
        val (used, total) = mem ?: return null
        if (total <= 0) return null
        return String.format(Locale.ROOT, "%.1f of %.1f GB (%d%%)", used / 1024, total / 1024, Math.round(used * 100 / total))
    }

    /** The measured fill in percent, or null. */
    fun measuredPct(mem: Pair<Double, Double>?): Double? = mem?.takeIf { it.second > 0 }?.let { it.first * 100 / it.second }

    /** Was the NPU nearly full for this load: by the registered shares with the model counted in, or as measured. */
    fun nearlyFull(registeredWith: Double, mem: Pair<Double, Double>?): Boolean =
        registeredWith >= NEARLY_FULL || (measuredPct(mem) ?: 0.0) >= NEARLY_FULL

    /** One set of models, whatever their order. */
    fun setKey(ids: Collection<String>): String = ids.map { it.substringAfterLast('/') }.distinct().sorted().joinToString("|")

    /**
     * What to say when the Tiiny dropped a load. Nearly full: clear the memory and load again ([before]: this very
     * set loaded together before, so it isn't the models). Else as before: it may not run on this Tiiny.
     */
    fun dropped(name: String, registeredWith: Double, mem: Pair<Double, Double>?, before: Boolean): String {
        val start = "The Tiiny stopped loading $name without giving a reason: it accepted the load, then dropped the model."
        if (!nearlyFull(registeredWith, mem)) return "$start If that happens each time, the model may not run on this Tiiny; loading it in TiinyOS may say why."
        val full = "The NPU was nearly full (${Math.round(registeredWith)}% registered with it" + (measured(mem)?.let { "; the Tiiny measured $it used" } ?: "") + ")."
        val why = if (before) " These models loaded together before, so it isn't the set: the order they are loaded in matters." else ""
        return "$start $full A model loaded last into a nearly full NPU can be dropped although it fits.$why $DROP_WAY_OUT"
    }

    /** The short form for the toast. */
    fun droppedShort(name: String, registeredWith: Double, mem: Pair<Double, Double>?): String =
        if (nearlyFull(registeredWith, mem)) "The Tiiny stopped loading $name: the NPU was nearly full. Unload the largest model, load this one, then the large one again."
        else "The Tiiny stopped loading $name without giving a reason"

    /** What worked on 17 Dec: the dropped model in first, the large one after it. */
    const val DROP_WAY_OUT = "Unload the largest model, let this one load, then load the large one again; or ■ Unload all and load the models again, the small ones first."

    private const val PREFS = "npu_room"
    private const val KEY = "full_sets"
    private const val KEEP = 30

    /** Remembers a set of models that is loaded together now on a nearly full NPU (the newest [KEEP]). */
    fun remember(ctx: Context, ids: Collection<String>) {
        val key = setKey(ids)
        if (key.isBlank()) return
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val had = p.getString(KEY, "").orEmpty().split('\n').filter { it.isNotBlank() }
        if (had.firstOrNull() == key) return
        p.edit().putString(KEY, (listOf(key) + had.filter { it != key }).take(KEEP).joinToString("\n")).apply()
    }

    /** Did this set load together before? */
    fun loadedBefore(ctx: Context, ids: Collection<String>): Boolean =
        setKey(ids) in ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "").orEmpty().split('\n')
}
