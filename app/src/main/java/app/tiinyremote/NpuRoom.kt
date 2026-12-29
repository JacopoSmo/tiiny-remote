package app.tiinyremote

import android.content.Context
import java.util.Locale

/**
 * What the app itself unloaded lately (a model's id, or "*" for all): such a load didn't stop by itself, so it isn't
 * reported as dropped by the Tiiny. For a minute. Kept here for the whole app (5.8.85): the Models page alone knew
 * of its own unloads, not of a job's (Tools.stop).
 */
/**
 * When you last stopped something on the Tiiny by hand from the app: Interrupt, unloading a model, Unload all
 * (5.8.144). Unlike [AppStops], never marked by the app's own work, so a job can tell your stop from a fault.
 */
internal object UserStop {
    private val at = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** [id]: the model you unloaded; "*": Interrupt or Unload all, which reach every model. */
    fun mark(id: String = "*", now: Long = System.currentTimeMillis()) { at[id] = now }
    /** You stopped [id] (or everything) at or after [t]. */
    fun since(t: Long, id: String): Boolean = (at[id] ?: 0L) >= t || (at["*"] ?: 0L) >= t
    internal fun forget() = at.clear()
}

internal object AppStops {
    const val FOR_MS = 60_000L
    private val at = java.util.concurrent.ConcurrentHashMap<String, Long>()
    fun mark(id: String, now: Long = System.currentTimeMillis()) { at[id] = now; MemLearn.changed(now) }
    fun clear(id: String) { at.remove(id); MemLearn.changed() }
    fun recent(id: String, now: Long = System.currentTimeMillis()): Boolean = now - (at[id] ?: 0L) < FOR_MS || now - (at["*"] ?: 0L) < FOR_MS
    internal fun forget() = at.clear()
}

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
 * and Unload all helped by changing it. Why (Tiiny's developer pages, 19 Dec 2026): short of NPU memory, a new load
 * unloads other models itself, one still loading first, then idle ones, the least recently used first.
 */
object NpuRoom {
    /** The log's line when you agree to "Unload & load" in the window "Not enough NPU room" (5.8.85). */
    fun swapSaid(names: List<String>, target: String): String =
        "${names.joinToString(" and ")} unloaded to make room for $target, as you chose (⇅ Unload & load)"

    /** From this registered fill on (the dropped model counted in), a dropped load is put down to a full NPU. */
    const val NEARLY_FULL = 95.0

    /** A measured figure older than this isn't "now" any more (the status is read every few seconds while the app is open). */
    const val MEM_FRESH_MS = 60_000L

    /** [mem], measured [at], if that was at [since] or later; null for an older figure or none. */
    fun since(mem: Pair<Double, Double>?, at: Long, since: Long): Pair<Double, Double>? = mem?.takeIf { at >= since }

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

    /** Free NPU memory in GB from the Tiiny's (used, total) in MB; null unknown. */
    fun freeGb(mem: Pair<Double, Double>?): Double? = mem?.let { (used, total) -> (total - used) / 1024.0 }

    /**
     * After a start that failed for lack of memory: is another try by itself worth it? Yes once one of the models
     * loaded then ([beside]) is gone, or at least 2 GB more are free than then. (Nothing was loaded then: yes, it
     * wasn't the others.)
     */
    fun retryStart(beside: Set<String>, loadedNow: Set<String>, freeThen: Double?, freeNow: Double?): Boolean =
        beside.isEmpty() || beside.any { it !in loadedNow } || (freeThen != null && freeNow != null && freeNow >= freeThen + 2.0)

    /** A tap on Load for a model the Tiiny reports as running or loading: what to say instead of loading; else null. */
    fun alreadyThere(name: String, tiinyStatus: String?): String? = when (tiinyStatus) {
        "running" -> "$name is already loaded"
        "loading" -> "$name is loading already"
        else -> null
    }

    /** One set of models, whatever their order. */
    fun setKey(ids: Collection<String>): String = ids.map { it.substringAfterLast('/') }.distinct().sorted().joinToString("|")

    /**
     * What to say when the Tiiny dropped a load. Nearly full: clear the memory and load again ([before]: this very
     * set loaded together before, so it isn't the models). Else as before: it may not run on this Tiiny.
     */
    fun dropped(name: String, registeredWith: Double, mem: Pair<Double, Double>?, before: Boolean, reason: String? = null): String {
        // The Tiiny's own reason (5.8.72, from its load stream) where it gave one.
        val start = if (reason.isNullOrBlank()) "The Tiiny stopped loading $name without giving a reason: it accepted the load, then dropped the model."
            else "The Tiiny stopped loading $name: it accepted the load, then dropped the model. Why: $reason."
        // 5.8.100: no guess before the Tiiny's model log has answered. 22 Dec 2026: "may not run on this Tiiny" stood
        // here for Arete, and a second later the model log said it was pushed out to make room for another load.
        if (!nearlyFull(registeredWith, mem)) return "$start " + (if (reason.isNullOrBlank()) "The Tiiny's model log, read in a few seconds, may name the cause; it follows in the log. " else "") +
            "Only if it fails each time with nothing else loading, the model may not run on this Tiiny; loading it in TiinyOS may say why."
        // Two different figures, each named (5.8.64): the registered share counts the model in, the measured memory is
        // from before its load. Read as one, they gave "nearly full (99%…; 19.5 of 47.9 GB (41%) used)" on 17 Dec.
        val full = "With it the NPU would have been ${Math.round(registeredWith)}% registered" + (measured(mem)?.let { "; before the load the Tiiny measured $it used" } ?: "") + "."
        // Only what is known (5.8.64). "Loaded last… the order matters" said more than the logs of 17 and 18 Dec carry:
        // last-in loads at 96 to 99% also succeeded, and Make room worked 4 of 4 times for d3-lite, 0 of 2 for DaisyRose.
        // 5.8.74: by what happened. Pushed out: what Tiiny's developer pages say (read 19 Dec 2026). Else a failed
        // start: on 19 Dec d3-lite failed to start three times at 96% registered with 6.4 GB free ("Failed to load
        // model from memory"), though the Tiiny had just said it fits, and loaded at once with the helper out. The
        // Tiiny's log of 7 days had 36 such loads, all failed starts, none pushed out.
        val why = (if (reason != null && "pushed it out" in reason) " When NPU memory is short, the Tiiny makes room for a new load by unloading other models itself: one that is still loading goes first, then idle ones, the least recently used first."
            else " On a nearly full NPU a model can fail to start though its registered share fits: it needs more free memory to start than its share says.") +
            if (before) " These models were loaded together before, so the set itself fits." else ""
        return "$start $full$why $DROP_WAY_OUT"
    }

    /**
     * The window's text (5.8.58), short: what was full, and what one tap would do. 5.8.57 put the whole log line into
     * the window: too long for it, cut off, with loose signs. [way]: the model that makes way; [isHelper]: it is the helper.
     */
    fun window(name: String, registeredWith: Double, mem: Pair<Double, Double>?, way: String?, isHelper: Boolean, reason: String? = null): String {
        val full = "With it the NPU would be ${Math.round(registeredWith)}% registered" + (measured(mem)?.let { "; before the load the Tiiny measured $it used" } ?: "") +
            (if (reason.isNullOrBlank()) ". The Tiiny gave no reason." else ". Why: $reason.") + " This has helped:"
        val tap = if (way == null) "Make room: nothing else is loaded, so $name is simply loaded again."
        else "Make room: $way (" + (if (isHelper) "the helper, so your main chat model stays" else "the largest loaded model") + ") is unloaded, $name is loaded, then $way is loaded back."
        return "$full\n\n$tap"
    }

    /** After a swap that didn't end with both loaded: no second swap is offered; the sure way is said. */
    const val SWAP_FAILED_WAY = "Use ■ Unload all and load the models again."

    /** The short form for the toast. */
    fun droppedShort(name: String, registeredWith: Double, mem: Pair<Double, Double>?, reason: String? = null): String =
        if (!reason.isNullOrBlank()) "The Tiiny stopped loading $name: $reason."
        else if (nearlyFull(registeredWith, mem)) "The Tiiny stopped loading $name without a reason; the NPU was nearly full by its registered shares. Make room or Unload all has helped."
        else "The Tiiny stopped loading $name without giving a reason"

    /** What has helped (17 and 18 Dec): the dropped model in first and the other after it, or all out and in again. */
    const val DROP_WAY_OUT = "What has helped: ↻ Make room (one model is unloaded, this one loaded, the other loaded back), or ■ Unload all and load the models again."

    /**
     * Which loaded model makes way for a dropped one (5.8.57, ↻ Make room): the helper when it is loaded, so
     * the main chat model stays for Chat and Code; else the largest loaded model, by what it really takes. Never the
     * dropped model itself. [loaded]: id → share of the NPU. Null: nothing else is loaded.
     */
    fun givesWay(loaded: Map<String, Double>, dropped: String, helper: String): String? {
        val others = loaded.filterKeys { it != dropped }
        if (helper.isNotBlank() && helper in others) return helper
        return others.entries.sortedWith(compareByDescending<Map.Entry<String, Double>> { RealShare.of(it.key, it.value) ?: 0.0 }.thenBy { it.key }).firstOrNull()?.key
    }

    /**
     * Always ready's order (5.8.57): the largest first, down to the one that registers 0%. Measured on 17 Dec: of a
     * full set, the mid-sized helpers (d3-lite 3.1 GB, Parakeet 2.0 GB, GLM-OCR 1.7 GB) were dropped five times out
     * of six when loaded last, while the tiny ones (Reranker, Embedding, MOSS, under 0.5 GB) loaded every time. So
     * the delicate ones go in while there is room. A share that isn't known counts as large.
     */
    fun <T> largestFirst(items: List<T>, share: (T) -> Double?): List<T> = items.sortedByDescending { share(it) ?: Double.MAX_VALUE }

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
