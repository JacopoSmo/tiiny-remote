package app.tiinyremote

import org.json.JSONObject

// What a model really takes of the NPU, and room made for it.

/** What a load leaves free at least: filled to exactly 100%, the Tiiny's load hangs. */
const val NPU_MARGIN = 1.0

/**
 * What a model really takes of the NPU where that is more than it registers (5.8.49). Tiiny support measured
 * flux-3-image-klein on 16 Dec 2026: registered at 22%, about 35% (17 GB) from its first image on; the Tiiny checks
 * fit by the registered share, so a total near 97 to 100% overfills the NPU (images fail with "upload TCIM tensor
 * failed", other loads are accepted and then dropped). Their advice: count it as about 36%.
 */
object RealShare {
    private val KNOWN = mapOf("flux-3-image-klein" to 36.0)

    /**
     * The shares the Model Store lists now, by model id (5.8.86). Tiiny support, 21 Dec: an installed model keeps the
     * share recorded when it was installed (Qwen3-Embedding-0.6B 1%, the Store 2%; flux-3-image-klein 22%, the
     * Store 36%) until it is installed again. The larger of the two is reckoned with.
     */
    private val store = java.util.concurrent.ConcurrentHashMap<String, Double>()

    /** The Store's list, read (MainViewModel.loadStore). */
    fun fromStore(list: List<StoreModel>) {
        list.forEach { m -> m.npuUsage?.takeIf { it > 0 }?.let { store[m.id] = it } }
    }

    /** For the tests only: each begins without what another learnt. */
    internal fun forgetStore() = store.clear()

    internal fun storeSays(id: String): Double? = store[id] ?: store.entries.firstOrNull { it.key.substringAfterLast('/') == id.substringAfterLast('/') }?.value

    /** The share to reckon with: the known real one, or the Store's newer one, if larger than [said]. */
    fun of(id: String, said: Double?): Double? {
        // What this Tiiny was seen to take (5.8.88, MemLearn): counted like the two others, where it is more.
        val more = listOfNotNull(KNOWN[id.substringAfterLast('/')], storeSays(id), MemLearn.share(id, said)).maxOrNull() ?: return said
        return maxOf(more, said ?: 0.0)
    }

    /** What the loaded ones of [models] take of the NPU together: one sum for the status bar, its panel, the Models page and the widget (5.9.5: four before). */
    fun taken(models: List<ModelInfo>): Double = models.filter { it.running }.sumOf { of(it.id, it.npuUsage) ?: 0.0 }

    /**
     * "the Store now lists 36%" for an installed model registered at less (5.8.86); null when they agree or the
     * Store isn't read. Reinstalling picks the new share up.
     */
    fun storeNote(id: String, said: Double?): String? {
        val s = storeSays(id) ?: return null
        return if (said != null && s > said + 0.5) "the Store now lists ${Math.round(s)}%" else null
    }

    /** How much more than it registers ([said]) the model takes; 0 for every model not known to take more. */
    fun extra(id: String, said: Double?): Double = ((of(id, said) ?: 0.0) - (said ?: 0.0)).coerceAtLeast(0.0)

    /** "really about 36%" for a model known to take more than the [said] it registers; null for every other (5.8.55). */
    fun note(id: String, said: Double?): String? = when {
        storeNote(id, said) != null && KNOWN[id.substringAfterLast('/')]?.let { it <= (storeSays(id) ?: 0.0) } != false -> storeNote(id, said)
        extra(id, said) > 0 -> "really about ${Math.round(of(id, said) ?: 0.0)}%"
        else -> null
    }

    /** The extra of all of [loaded] (id → registered share) together. */
    fun extra(loaded: Map<String, Double>): Double = loaded.entries.sumOf { extra(it.key, it.value) }
}

/** The decision model chosen in Tests → Decision test (set from the settings); blank: a d3 model, by its name. */
object Decider {
    @Volatile var chosen: String = ""
}

/** Answer of /api/v1/models/{id}/unload_candidate: does the model fit, and what to unload if not. */
data class Plan(
    val unloadRequired: Boolean,
    val npuRequired: Double?,
    val npuAvailable: Double?,
    val candidateId: String?,
    val candidateName: String?,
    val candidateNpu: Double?,
    /** npuAvailable already has NPU_MARGIN taken off (the Tiiny said it fits, but only to the last percent). */
    val marginTaken: Boolean = false,
    /** What the Tiiny says the model is right now ("downloaded", "loading", "running"), from the same answer. */
    val targetStatus: String? = null,
    /** What the Tiiny says its candidate to unload is right now (5.8.86: it offered one still loading). */
    val candidateStatus: String? = null,
)

/**
 * [this] plan reckoned with what the models really take beyond what they register ([more], see [RealShare]; 5.8.55:
 * loading by hand went by the registered shares alone, and let Qwen-Image load beside flux-3-image-klein into an NPU
 * about 111% full). Always with NPU_MARGIN to spare, as [TiinyApi.plan].
 */
fun Plan.withReal(more: Double): Plan {
    val need = npuRequired
    val had = npuAvailable
    if (more <= 0 || need == null || had == null) return this
    val free = had - more
    val short = if (marginTaken) free < need else free - need < NPU_MARGIN
    if (!short) return copy(npuAvailable = free)
    return copy(unloadRequired = true, npuAvailable = if (marginTaken) free else free - NPU_MARGIN, marginTaken = true)
}

/**
 * Room is being made for a load (5.8.55): nothing loads by itself meanwhile. Between the unloading and the load the
 * NPU looks free, and Always ready put d3-lite back into the room just made for another model (17 Dec: the model
 * asked for then didn't load, and had to be loaded a second time).
 */
object RoomHold {
    @Volatile private var until = 0L

    /** Hold for [ms] from now (the load shows as "loading" well within that; it then holds by itself). */
    fun hold(ms: Long = 45_000L) { until = System.currentTimeMillis() + ms }

    fun on(now: Long = System.currentTimeMillis()) = making || now < until

    /**
     * A piece of work with several loads in a row is under way (a new Quality set: its writer, then its checker):
     * nothing loads by itself until it is over. On 24 Dec 2026 the helper loaded itself between the two, twice, and
     * the checker's start broke off both times (16:35 and 22:33); the tasks went unchecked.
     */
    @Volatile var making = false

    /** The load is through: the room is no longer held. */
    fun release() { until = 0L }

    /**
     * ↻ Make room is rearranging models (5.8.58): no other page loads one meanwhile. On 17 Dec Translate's Automatic
     * started its model in the very second the swap loaded DaisyRose back, and the Tiiny dropped DaisyRose again.
     */
    @Volatile var swapping = false
    private val own = ThreadLocal<Boolean>()

    /** Runs the swap's own loads: they pass [awaitSwap]. */
    fun <T> asSwap(block: () -> T): T {
        own.set(true)
        try { return block() } finally { own.set(false) }
    }

    /** Called before a load: waits (at most 15 minutes) while a swap is under way, unless this is the swap itself. */
    fun awaitSwap() {
        if (!swapping || own.get() == true) return
        val until = System.currentTimeMillis() + 15 * 60_000L
        while (swapping && System.currentTimeMillis() < until) Thread.sleep(500)
    }
}

/** The Tiiny's answer of unload_candidate as a [Plan] (5.8.86: apart, so it can be tested). */
internal fun parsePlan(p: JSONObject): Plan {
    val cand = p.optJSONObject("candidate")
    var candId = cand?.optString("model_id")?.takeIf { it.isNotEmpty() }
    if (candId == null) {
        // Some answers list the models to unload as an array instead.
        val arr = p.optJSONArray("model_id")
        if (arr != null && arr.length() > 0) candId = arr.optString(0)
    }
    val required = p.optDouble("npu_required").takeIf { !it.isNaN() }
    val available = p.optDouble("npu_available").takeIf { !it.isNaN() }
    // The NPU full to the last percent: the Tiiny says it fits, but the load hangs (Arete 56% into 56% free failed
    // four times on 2 Dec; with 62% free it loaded at once). So it needs NPU_MARGIN to spare.
    val tight = !p.optBoolean("unload_required", false) && required != null && available != null && available - required < NPU_MARGIN
    return Plan(
        unloadRequired = p.optBoolean("unload_required", false) || tight,
        npuRequired = required,
        npuAvailable = if (tight) available!! - NPU_MARGIN else available,
        candidateId = candId,
        candidateName = (cand?.optString("fullname")?.takeIf { it.isNotEmpty() } ?: candId)
            ?.substringAfterLast('/'),
        candidateNpu = cand?.optDouble("npu_usage")?.takeIf { !it.isNaN() },
        marginTaken = tight,
        targetStatus = p.optJSONObject("target_model")?.optString("status")?.takeIf { it.isNotBlank() },
        candidateStatus = cand?.optString("status")?.takeIf { it.isNotBlank() },
    )
}
