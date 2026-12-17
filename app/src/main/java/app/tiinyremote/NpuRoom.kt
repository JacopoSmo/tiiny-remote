package app.tiinyremote

import android.content.Context
import java.util.Locale

/**
 * What the NPU's memory really holds beside what the loaded models register (5.8.55). On 17 Dec 2026 a set of
 * models that had loaded together several times that day (99% registered) was refused three times running: the
 * Tiiny accepted each load and dropped it after about 35 s. After Unload all and loading the same models again it
 * worked. Whether memory of unloaded models stays behind wasn't known: the app never set the measured memory beside
 * the registered sum. Now it does, at every change on the NPU and at every dropped load.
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
        val why = if (before) " These models loaded together before, so memory left behind by unloaded models is the likely reason." else ""
        return "$start $full$why Clear the memory: ■ Unload all, then load the models again; or unload one model."
    }

    /** The short form for the toast. */
    fun droppedShort(name: String, registeredWith: Double, mem: Pair<Double, Double>?): String =
        if (nearlyFull(registeredWith, mem)) "The Tiiny stopped loading $name: the NPU was nearly full. Unload all, then load the models again."
        else "The Tiiny stopped loading $name without giving a reason"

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
