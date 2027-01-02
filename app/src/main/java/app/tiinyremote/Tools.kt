package app.tiinyremote

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/** How a running tool reports progress, and how it learns it was cancelled. */
class Progress(
    val update: (message: String, percent: Int?) -> Unit,
    val cancelled: () -> Boolean,
)

/** Wraps an id the device gave a long job (video or 3D task) so a cancel can reach it. */
class RemoteJob {
    @Volatile
    var cancelPath: Pair<String, String>? = null // method to path
}

/**
 * The media tools, sending the same requests Tiiny Studio sends (rust/studio-core/src/media in its repository).
 * Everything here blocks: run it on Dispatchers.IO.
 */
object Tools {

    internal fun b64(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    internal fun unb64(s: String) = Base64.decode(s, Base64.DEFAULT)

    internal fun check(p: Progress) {
        if (p.cancelled()) throw MediaException("Cancelled")
    }

    internal fun short(model: String) = model.substringAfterLast('/')

    fun fmtDuration(sec: Long): String = when {
        sec >= 3600 -> "${sec / 3600} h ${sec % 3600 / 60} min"
        sec >= 60 -> "${sec / 60} min" + (if (sec % 60 > 0) " ${sec % 60} s" else "")
        else -> "$sec s"
    }

    // ---------------- loading models for a job (Tiiny Studio's make_room / put_back) ----------------

    /** log = false for the checks repeated every few seconds while a model loads (failures are still logged). */
    fun runningIds(c: DeviceClient, log: Boolean = true): Set<String> {
        val run = c.request("GET", "/api/v1/models/running", null, 15, log = log).json()
        val list = run.optJSONObject("instances")?.optJSONArray("running") ?: return emptySet()
        return (0 until list.length()).mapNotNull { list.optJSONObject(it)?.optString("model_id")?.takeIf { s -> s.isNotBlank() } }.toSet()
    }

    /** What is loaded now with its NPU share: id → percent (for the log's NPU level, and for making more room). */
    fun loadedNow(c: DeviceClient): Map<String, Double> {
        val list = c.request("GET", "/api/v1/models/running", null, 15, log = false).json().optJSONObject("instances")?.optJSONArray("running") ?: return emptyMap()
        val out = LinkedHashMap<String, Double>()
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            o.optString("model_id").takeIf { it.isNotBlank() }?.let { out[it] = o.optDouble("npu_usage", 0.0).let { v -> if (v.isNaN()) 0.0 else v } }
        }
        return out
    }

    /**
     * The models ready to answer: an instance with status "running" and progress 100. A model shows among the running
     * ones while it still loads, and answers "is not loaded" until then (Tiiny Studio's DEVICE-API; the NAS agent's
     * ready_ids).
     */
    fun readyIds(c: DeviceClient): Set<String> {
        val run = c.request("GET", "/api/v1/models/running", null, 15, log = false).json()
        val list = run.optJSONObject("instances")?.optJSONArray("running") ?: return emptySet()
        return (0 until list.length()).mapNotNull { list.optJSONObject(it) }
            .filter { it.optString("status") == "running" && it.optDouble("progress", 100.0) >= 100.0 }
            .mapNotNull { it.optString("model_id").takeIf { s -> s.isNotBlank() } }.toSet()
    }

    /**
     * Where [id] stands in the Tiiny's running list ([run], the answer of /api/v1/models/running): "loaded" (running
     * and at 100%), "loading" (listed but not there yet, or in a pending list), or null (not listed). Read as
     * TiinyApi.catalog reads the same answer.
     */
    internal fun stateOf(run: JSONObject, id: String): String? {
        val inst = run.optJSONObject("instances")
        inst?.optJSONArray("running")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                if (o.optString("model_id") == id) return if (o.optString("status") == "running" && o.optDouble("progress", 100.0) >= 100.0) "loaded" else "loading"
            }
        }
        for (a in listOfNotNull(inst?.optJSONArray("pending"), run.optJSONArray("pending"))) for (i in 0 until a.length()) {
            val p = a.opt(i)
            if ((p as? JSONObject)?.optString("model_id") == id || p == id) return "loading"
        }
        return null
    }

    /** [stateOf] asked now; null also when the Tiiny can't be asked. */
    fun stateNow(c: DeviceClient, id: String, log: Boolean = false): String? =
        runCatching { stateOf(c.request("GET", "/api/v1/models/running", null, 15, log = log).json(), id) }.getOrNull()

    fun waitLoaded(c: DeviceClient, model: String, p: Progress, limitMs: Long = 420_000) {
        val until = System.currentTimeMillis() + limitMs // the biggest models take about 2 minutes
        while (System.currentTimeMillis() < until) {
            check(p)
            if (model in readyIds(c)) return
            // The stream of this load ended with "done", success false, and a reason (5.8.72): said at
            // once. It waited the full 7 minutes for a load that had already dropped out.
            LoadStream.reason(model)?.let { why -> throw MediaException("${short(model)} wasn't loaded: $why.") }
            Thread.sleep(3_000)
        }
        throw MediaException("${short(model)} $NOT_FINISHED")
    }

    internal const val NOT_FINISHED = "didn't finish loading."

    /**
     * Is a failed load worth one more try with a model unloaded (5.8.76)? Only when more room can help: its start
     * failed for lack of NPU memory ([shortOfMemory], from the load stream), or it hung until the wait ran out. Not
     * when you unloaded it yourself, the Tiiny refused it for another reason, or the connection was lost: until then
     * any of these cost the biggest other model.
     */
    internal fun worthRetry(message: String?, shortOfMemory: Boolean): Boolean = shortOfMemory || message?.endsWith(NOT_FINISHED) == true

    /**
     * What goes for a load of [target] that hung or failed for lack of memory: the first in [roomOrder] among
     * [loaded] (the helper, then the decision model, the other small models, the main chat models) that takes
     * [HUNG_FROM] % of the NPU or more, since a model of a percent or two frees too little to matter; none that big:
     * the first with any share. null: nothing else is loaded. As the NAS agent (first_to_go, 2.9.25).
     */
    internal fun firstToGo(loaded: Map<String, Double>, target: String, roles: Roles = roles(), never: Set<String> = emptySet()): String? {
        val others = loaded - target
        // Everything that has a share, in the order it would go.
        val order = roomOrder(others, others.filterKeys { it !in never }.values.sum() - 1e-6, roles, never = never)
        return order.firstOrNull { (others[it] ?: 0.0) >= HUNG_FROM } ?: order.firstOrNull()
    }

    internal const val HUNG_FROM = 10.0

    /**
     * Who is who among the loaded models, kept up to date by MainViewModel: the helper (while on), the decision
     * models kept ready (d3-lite), and the chat models. [ids]: the helper and the decision models together.
     */
    object KeepLoaded {
        @Volatile var ids: Set<String> = emptySet()
        @Volatile var helper: String? = null
        @Volatile var deciders: Set<String> = emptySet()
        @Volatile var chat: Set<String> = emptySet()
    }

    /** The roles the one room order goes by. */
    data class Roles(val helper: String? = null, val deciders: Set<String> = emptySet(), val chat: Set<String> = emptySet())

    fun roles() = Roles(KeepLoaded.helper, KeepLoaded.deciders, KeepLoaded.chat)

    /**
     * The one order in which models make room for a job's model (5.8.65, the user's rule of 18 Dec 2026; before, three
     * orders answered the same question: helper and d3 last, helper and d3 first, and the smallest that frees enough):
     *
     *  1. the helper (while on, and not needed by the job);
     *  2. the decision model, d3-lite: only when the helper goes out before it. Its reload was dropped 3 of 3 times on
     *     18 Dec when it went back in beside the loaded helper, and worked 7 of 7 times with the helper out and loaded
     *     after it. Without a helper to go out first, it comes after the other small models;
     *  3. the other models that aren't a main chat model, the largest first;
     *  4. the main chat models, the largest first (in 3 and 4, among models of the same share the one quickest to
     *     load again first: [reload]);
     *  5. [stay], the models the job itself needs for a later step or has just used (Translate's translating, reading
     *     and listening models): only when all of the above isn't enough.
     *
     * [never] aren't unloaded at all (Chat options → Keep chat model). Taken in that order until [need]
     * percent of the NPU is free; then any that aren't needed after all stay loaded (the smallest first), so the
     * decision model never goes while the helper stays. Empty: nothing to free, or even all of them aren't enough.
     */
    fun roomOrder(
        loaded: Map<String, Double>, need: Double, roles: Roles = roles(), stay: Set<String> = emptySet(), never: Set<String> = emptySet(),
        /** A model's measured loading time in seconds, null: not measured (Timings). */
        reload: (String) -> Double? = { Timings.usual("load", it) },
    ): List<String> {
        if (need <= 0) return emptyList()
        val free = loaded.filterKeys { it !in never }
        // Among equals (the same share in whole percent; 5.8.89, the user's rule of 22 Dec 2026; by name before) the
        // one quickest to load again goes first; one with no measured loading time after the measured ones.
        val bySize = compareByDescending<String> { Math.round(free[it] ?: 0.0) }.thenBy { reload(it) ?: Double.MAX_VALUE }.thenBy { it }
        val helper = roles.helper?.takeIf { it in free && it !in stay }
        val deciders = free.keys.filter { it in roles.deciders && it != helper && it !in stay }.sortedWith(bySize)
        val mains = free.keys.filter { it in roles.chat && it != helper && it !in roles.deciders && it !in stay }.sortedWith(bySize)
        val small = free.keys.filter { it != helper && it !in deciders && it !in mains && it !in stay }.sortedWith(bySize)
        val last = free.keys.filter { it in stay }.sortedWith(bySize)
        val order = listOfNotNull(helper) + (if (helper != null) deciders + small else small + deciders) + mains + last
        val picked = ArrayList<String>()
        var freed = 0.0
        for (id in order) {
            if (freed >= need) break
            picked += id
            freed += free[id] ?: 0.0
        }
        if (freed < need) return emptyList()
        // What isn't needed after all stays loaded, the smallest first: so nothing small goes beside a main model that
        // frees enough by itself, and the decision model never goes while the helper stays.
        // The helper only stays when no decision model goes (5.8.83): the smallest-first rule alone kept a helper
        // smaller than d3-lite loaded and sent d3-lite out beside it, the one case its reload is dropped in.
        fun keep(id: String) {
            val share = free[id] ?: 0.0
            if (freed - share >= need) { picked -= id; freed -= share }
        }
        for (id in picked.sortedBy { free[it] ?: 0.0 }) if (id != helper) keep(id)
        if (helper != null && helper in picked && picked.none { it in deciders }) keep(helper)
        return picked
    }

    /**
     * The one order in which models are loaded (back) (5.8.65, the user's rule): the small ones the largest first, so
     * the decision model before the tiny ones; then the main chat models; the helper last. Before, loading back went
     * the smallest first (5.8.31) while Always ready loaded the largest first (5.8.57). Unknown sizes after the known.
     */
    fun backOrder(ids: Collection<String>, shares: Map<String, Double>, roles: Roles = roles()): List<String> {
        val bySize = compareBy<String>({ shares[it] == null }, { -(shares[it] ?: 0.0) }, { it })
        val all = ids.distinct()
        val helper = all.filter { it == roles.helper }
        val mains = all.filter { it in roles.chat && it !in helper && it !in roles.deciders }.sortedWith(bySize)
        return all.filter { it !in helper && it !in mains }.sortedWith(bySize) + mains + helper
    }

    /** A creation in Chat doesn't fit beside the models that must stay loaded (the chat model): nothing was unloaded. */
    class NoRoomBeside(message: String) : Exception(message)

    /**
     * Asks the Tiiny to load [id] (after any answer being written); [wait]: until it's loaded. [again]: a second try
     * right after this model was stopped, sent whatever the list still says. Otherwise no load is sent for a model
     * that is loaded or loading already (5.8.76; 5.8.75 did this for the Load button only): a loading one is waited for.
     */
    fun launch(c: DeviceClient, id: String, p: Progress, wait: Boolean = true, again: Boolean = false) {
        RoomHold.awaitSwap() // not into models being rearranged by ↻ Make room (5.8.58)
        NpuGate.awaitQuiet(id)
        if (!again) stateNow(c, id)?.let { state ->
            ApiLog.add("${short(id)} is ${if (state == "loaded") "already loaded" else "loading already"}: no load sent.", "Models", isProblem = false)
            if (wait && state == "loading") waitLoaded(c, id, p)
            return
        }
        // By the streaming route (5.8.72): it gives the Tiiny's reason when a load fails. No such route, or not
        // reached before any event: the plain route. A refusal is said at once (5.8.73: it was silent).
        AppStops.clear(id) // loaded anew: if the Tiiny drops it, that is said
        val start = runCatching { LoadStream.start(c, id) }.getOrNull()
        start?.refused?.let { why -> TiinyApi.invalidate(); throw MediaException("${short(id)} wasn't loaded: $why.") }
        if (start?.streamed != true) {
            val r = c.request("POST", "/api/v1/models/${c.quote(id)}/launch", JSONObject().put("model_id", id), 120)
            if (!r.ok) { TiinyApi.invalidate(); throw MediaException("${short(id)}: ${r.error()}") }
        }
        TiinyApi.invalidate()
        if (wait) waitLoaded(c, id, p)
    }

    /** Each installed model's share of the NPU as the Tiiny lists it; empty when it can't be asked. */
    fun npuShares(c: DeviceClient): Map<String, Double> = try {
        val arr = c.request("GET", "/api/v1/models/?including_downloading=false", null, 15, log = false).json().optJSONArray("data") ?: JSONArray()
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .filter { it.optString("id").isNotBlank() && !it.optDouble("npu_usage").isNaN() }.associate { it.optString("id") to it.optDouble("npu_usage") }
    } catch (_: Exception) {
        emptyMap()
    }

    /**
     * Loads [ids] back one after the other in the one order ([backOrder]: the small ones the largest first, then the
     * main chat models, the helper last; 5.8.65), each waited for (5.8.31, as the NAS agent). They
     * were all started at once, and a small model started into a nearly full NPU never loaded (GLM-OCR failed 14 times
     * at 95% full and loaded in 14 s into an empty NPU, 12 Dec). One that doesn't load is logged with the Tiiny's reason
     * and the next one is tried. [what] names the job for the log ("Speed test"); returns the ones that didn't load.
     */
    fun loadBack(c: DeviceClient, ids: Collection<String>, what: String, say: (String) -> Unit = {}): List<String> {
        if (ids.isEmpty()) return emptyList()
        val order = backOrder(ids, npuShares(c))
        val quiet = Progress({ _, _ -> }, { false })
        val failed = ArrayList<String>()
        for ((i, id) in order.withIndex()) {
            say("loading ${short(id)} back" + if (order.size > 1) " (${i + 1} of ${order.size})" else "")
            try {
                if (id !in runningIds(c, log = false)) launch(c, id, quiet, wait = false)
                waitLoaded(c, id, quiet)
            } catch (e: Exception) {
                failed += id
                ApiLog.add("$what: ${short(id)} didn't load back (${e.message})" + if (i < order.size - 1) "; going on with the next" else "", "Models", isProblem = true)
            }
        }
        if (order.size > 1) ApiLog.add(
            "$what: ${order.size - failed.size} of ${order.size} models loaded back (small ones the largest first, then the main model, the helper last)" +
                if (failed.isNotEmpty()) "; not loaded: ${failed.joinToString(", ") { short(it) }}" else "",
            "Models", isProblem = failed.isNotEmpty(),
        )
        return failed
    }

    /** Asks the Tiiny to unload [id]; returns whether it agreed. */
    fun stop(c: DeviceClient, id: String): Boolean {
        // The app's own unload (5.8.85): marked, so a model a job stops while it still loads isn't taken for a load the
        // Tiiny dropped (21 Dec: Improve prompt stopped, and the log said the Tiiny had stopped loading the model).
        AppStops.mark(id)
        return c.request("POST", "/api/v1/models/${c.quote(id)}/stop", null, 120).ok.also { TiinyApi.invalidate() }
    }

    /**
     * The other models still loading, from the Tiiny's running list ([run]): listed but not at 100%, or pending.
     * Not [target] itself.
     */
    internal fun othersLoading(run: JSONObject, target: String): List<String> {
        val out = LinkedHashSet<String>()
        val inst = run.optJSONObject("instances")
        inst?.optJSONArray("running")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val id = o.optString("model_id")
                if (id.isNotBlank() && !(o.optString("status") == "running" && o.optDouble("progress", 100.0) >= 100.0)) out += id
            }
        }
        for (a in listOfNotNull(inst?.optJSONArray("pending"), run.optJSONArray("pending"))) for (i in 0 until a.length()) {
            val x = a.opt(i)
            ((x as? JSONObject)?.optString("model_id") ?: x as? String)?.takeIf { it.isNotBlank() }?.let { out += it }
        }
        return (out - target).toList()
    }

    /**
     * Before room is made (5.8.85): a model that is still loading (the helper, an Always ready model, one you tapped)
     * is waited for, up to 4 minutes in all. Until then room was reckoned beside it: its share already counted as
     * taken, but it couldn't be chosen to go, so smaller models went instead (21 Dec: five, for one helper loading).
     * Once it is there, the one room order decides with it. A load that fails or takes longer isn't waited for, and
     * one that didn't arrive in that time isn't waited for again for half an hour (a model the Tiiny keeps listed as
     * pending would cost every job those minutes).
     */
    internal fun waitForOtherLoads(c: DeviceClient, target: String, p: Progress, patient: Boolean = false): Boolean {
        val loading = runCatching { othersLoading(c.request("GET", "/api/v1/models/running", null, 15, log = false).json(), target) }.getOrDefault(emptyList())
        val until = System.currentTimeMillis() + OTHERS_WAIT_MS
        var waited = false
        for (id in loading) {
            val left = until - System.currentTimeMillis()
            // [patient] (5.8.86, "Wait" in "Not enough NPU room"): asked for by you, so also for one given up on.
            if (!(patient || worthWaiting(gaveUpOn[id], System.currentTimeMillis())) || left < 3_000) continue
            waited = true
            ApiLog.add("${short(target)}: waiting for ${short(id)}, which is still loading, before room is made", "Models")
            p.update("Waiting for ${short(id)}: it is still loading", null)
            try {
                waitLoaded(c, id, p, left)
                gaveUpOn.remove(id)
            } catch (e: MediaException) {
                check(p) // stopped by you: passed on
                if (e.message?.endsWith(NOT_FINISHED) == true) gaveUpOn[id] = System.currentTimeMillis()
                ApiLog.add("${short(target)}: no longer waiting for ${short(id)} (${e.message})", "Models")
            }
        }
        return waited
    }

    internal const val OTHERS_WAIT_MS = 240_000L
    internal const val GAVE_UP_MS = 30 * 60_000L
    /** id → when a wait for its load ran out. */
    private val gaveUpOn = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** Wait for another model's load? Not when a wait for it ran out less than half an hour ago. */
    internal fun worthWaiting(gaveUpAt: Long?, now: Long): Boolean = gaveUpAt == null || now - gaveUpAt >= GAVE_UP_MS

    /**
     * Loads `target`, unloading what must go to make room (as little as possible). Returns what it unloaded.
     * What goes, and in which order: [roomOrder], the same for every job. [protect]: models that must stay loaded
     * whatever happens; when the room can't be made without one of them, [NoRoomBeside] is thrown and what had made
     * room so far is loaded back. [stay]: models the job needs itself; they go only when nothing else is enough.
     */
    fun makeRoom(c: DeviceClient, target: String, p: Progress, protect: Set<String>? = null, stay: Set<String> = emptySet()): List<String> {
        Work.model(target) // the job this belongs to works with this model from here on
        // Loaded: nothing to do. Loading already (Always ready or a tap started it): waited for, no second load
        // (5.8.76: it counted as loaded the moment it was listed, and the job began before the model was there).
        when (stateNow(c, target, log = true)) {
            "loaded" -> return emptyList()
            "loading" -> {
                p.update("Waiting for ${short(target)}: it is loading already", null)
                waitLoaded(c, target, p)
                return emptyList()
            }
        }
        waitForOtherLoads(c, target, p)
        val unloaded = ArrayList<String>()
        try {
            for (round in 0 until 4) {
                val plan = c.request("GET", "/api/v1/models/${c.quote(target)}/unload_candidate", null, 30)
                if (!plan.ok) throw MediaException(plan.error())
                val o = plan.json()
                val loaded = try {
                    val list = c.request("GET", "/api/v1/models/running", null, 15, log = false).json()
                        .optJSONObject("instances")?.optJSONArray("running") ?: JSONArray()
                    (0 until list.length()).mapNotNull { list.optJSONObject(it) }
                        .filter { it.optString("model_id").isNotBlank() && it.optString("model_id") != target && !it.optDouble("npu_usage").isNaN() }
                        .associate { it.optString("model_id") to it.optDouble("npu_usage") }
                } catch (e: Exception) {
                    emptyMap()
                }
                // What the target and the loaded models take beyond what they register (5.8.49): the Tiiny reckons with
                // the registered shares only, and let flux-3-image-klein load into an NPU too full for it to work.
                val more = RealShare.extra(target, o.optDouble("npu_required").takeIf { !it.isNaN() }) + RealShare.extra(loaded)
                if (more > 0 && round == 0) ApiLog.add("${short(target)}: reckoned with ${Math.round(more)}% more of the NPU than the Tiiny registers (the Store lists newer shares than some installed models registered, flux-3-image-klein takes about 36%, says Tiiny support, and the Memory test may have seen a model take more on this Tiiny)", "Models")
                // Fits only with NPU_MARGIN to spare: filled to exactly 100%, the load hangs.
                val spare = o.optDouble("npu_available") - o.optDouble("npu_required") - more
                if (!o.optBoolean("unload_required", false) && !(spare < NPU_MARGIN)) break
                // Always with NPU_MARGIN to spare: freeing exactly what's needed fills the NPU to 100%, where a load hangs.
                val need = o.optDouble("npu_required") - o.optDouble("npu_available") + NPU_MARGIN + more
                fun noRoom(): Nothing {
                    if (unloaded.isNotEmpty()) runCatching { loadBack(c, unloaded, "No room for ${short(target)}") }
                    throw NoRoomBeside("${short(target)} doesn't fit beside ${protect.orEmpty().joinToString(", ") { short(it) }}")
                }
                val victims = if (protect != null) {
                    // The Tiiny's own suggestion isn't taken here: it may name the very model that has to stay.
                    if (need.isNaN()) noRoom()
                    if (need <= 0) emptyList() else roomOrder(loaded, need, never = protect).ifEmpty { noRoom() }
                } else (if (!need.isNaN()) roomOrder(loaded, need, stay = stay) else emptyList()).ifEmpty {
                    o.optJSONArray("model_id")?.let { a -> (0 until a.length()).map { a.optString(it) } }
                        ?: listOfNotNull(o.optJSONObject("candidate")?.optString("model_id"))
                }
                for (v in victims.filter { it.isNotBlank() }) {
                    p.update("Unloading ${short(v)} to make room", null)
                    RoomHold.hold() // the room is the target's: Always ready and the helper don't take it meanwhile (5.8.55)
                    if (!stop(c, v)) throw MediaException("Couldn't unload ${short(v)}")
                    unloaded.add(v)
                }
            }
        } catch (e: Exception) {
            // A later unload refused, or the Tiiny's answer failed in a later round (5.8.83): what had gone out by
            // then comes back before the failure is passed on. It stayed unloaded, and the caller never learnt of it.
            if (e !is NoRoomBeside && unloaded.isNotEmpty()) {
                ApiLog.add("Making room for ${short(target)} failed (${e.message}); loading back what had gone out: ${unloaded.joinToString(", ") { short(it) }}", "Models", isProblem = true)
                runCatching { loadBack(c.apart(), unloaded, "Room for ${short(target)} couldn't be made") }
            }
            throw e
        }
        try {
            loadWithRetry(c, target, p, unloaded, protect.orEmpty())
        } catch (e: Exception) {
            // The load failed or was stopped after models made room: they come back, best effort, before the failure is
            // passed on (5.8.28: the caller never learnt which they were, so they stayed unloaded).
            if (unloaded.isNotEmpty()) {
                runCatching { stop(c, target) }
                ApiLog.add("${short(target)} didn't load; loading back what made room for it: ${unloaded.joinToString(", ") { short(it) }}", "Models", isProblem = true)
                runCatching { loadBack(c, unloaded, "After ${short(target)}") }
            }
            throw e
        }
        return unloaded
    }

    /**
     * Until [ids] have left the Tiiny's running list, at most a minute (5.9.4, as the NAS agent's wait_unloaded): until
     * then the Tiiny still counts them, and the load that follows is to find the room they leave.
     */
    private fun waitUnloaded(c: DeviceClient, p: Progress, ids: List<String>) {
        val until = System.currentTimeMillis() + UNLOAD_PATIENCE_MS
        while (System.currentTimeMillis() < until) {
            check(p)
            if (runCatching { loadedNow(c).keys.none { it in ids } }.getOrDefault(false)) return
            Thread.sleep(2_000)
        }
    }

    private const val UNLOAD_PATIENCE_MS = 60_000L

    private fun loadWithRetry(c: DeviceClient, target: String, p: Progress, unloaded: MutableList<String>, protect: Set<String> = emptySet()) {
        // Fits learnt (5.8.84): where this model's start failed before with this much NPU memory free or more, one model
        // goes first, by the one room order, instead of a try that is known to fail.
        // The free memory is asked of the Tiiny now: the app's last reading can be from before the models that just
        // made room went out, and would then be too low.
        val free = npuFreeNow(c)
        FitsLearnt.jobLoads(target) // Models' own watch leaves this load alone: its reading may be from before the unloads
        val had = FitsLearnt.of(target)
        var early: String? = null
        if (FitsLearnt.roomFirst(had, free)) {
            early = try { firstToGo(loadedNow(c), target, never = protect) } catch (x: Exception) { null }
            early?.let { out ->
                ApiLog.add("${short(target)}: its start failed before with ${gb(had)} GB of NPU memory free; now ${gb(free)} GB are free, so ${short(out)} (first in the room order) is unloaded before the load.", "Models")
                p.update("Unloading ${short(out)} (for the load)", null)
                RoomHold.hold() // the room is the target's: Always ready doesn't load it back meanwhile
                if (stop(c, out)) { unloaded.add(out); waitUnloaded(c, p, listOf(out)); RoomHold.hold() } else early = null
            }
        }
        p.update("Loading ${short(target)}", null)
        launch(c, target, p, wait = false)
        try {
            waitLoaded(c, target, p, LOAD_PATIENCE_MS)
            if (early == null && FitsLearnt.loaded(target, free)) ApiLog.add("${short(target)} started with ${gb(free)} GB of NPU memory free: the note that its start fails at that level is cleared.", "Models")
        } catch (e: MediaException) {
            if (early == null && LoadStream.shortOfMemory(target)) FitsLearnt.failed(target, free)
            // One more try with a model unloaded, as the NAS agent does, but only where room can help (5.8.76, see
            // worthRetry), and what goes is the first in the one room order of 10% or more: the helper, not the biggest other model
            // (19 Dec 2026: d3-lite's start failed beside the helper and DaisyRose and worked once the helper was out).
            check(p)
            if (!worthRetry(e.message, LoadStream.shortOfMemory(target))) throw e
            val out = try {
                firstToGo(loadedNow(c), target, never = protect)
            } catch (x: Exception) {
                null
            } ?: throw e
            ApiLog.add("${short(target)} didn't load beside the others (${e.message}): unloading ${short(out)} (first in the room order among the models of 10% or more) and trying once more.", "Models", isProblem = true)
            p.update("Unloading ${short(out)} (for the load)", null)
            RoomHold.hold() // as when room is made: nothing loads into it by itself (5.8.84; this step left it open)
            stop(c, target)
            stop(c, out)
            unloaded.add(out)
            waitUnloaded(c, p, listOf(target, out))
            RoomHold.hold()
            launch(c, target, p, wait = false, again = true)
            waitLoaded(c, target, p)
        }
    }

    /** Free NPU memory in GB as the Tiiny measures it at this moment; null when it doesn't say. */
    internal fun npuFreeNow(c: DeviceClient): Double? = try {
        val r = c.request("GET", "/api/v1/npu/status", null, 5, log = false)
        if (r.ok) freeFromStatus(r.json()) else null
    } catch (e: Exception) {
        null
    }

    /** Free GB from the Tiiny's status ({"devices": [{"mem_used_mb": …, "mem_total_mb": …}]}); null without both figures. */
    internal fun freeFromStatus(o: JSONObject): Double? {
        val dev = o.optJSONArray("devices")?.optJSONObject(0) ?: return null
        val used = dev.optDouble("mem_used_mb")
        val total = dev.optDouble("mem_total_mb")
        return if (used.isNaN() || total.isNaN() || total <= 0) null else (total - used) / 1024.0
    }

    private fun gb(v: Double?) = v?.let { String.format(java.util.Locale.ROOT, "%.1f", it) } ?: "?"

    /** How long a load may take before it counts as hung (the biggest take about 2 minutes); as the agent's LOAD_PATIENCE_S. */
    const val LOAD_PATIENCE_MS = 5 * 60_000L

    /** [use] with [model] loaded; what had to make room for it comes back afterwards, whatever happened ([back]: where that is told). */
    inline fun <T> withRoom(c: DeviceClient, model: String, p: Progress, back: Progress = p, use: () -> T): T {
        val unloaded = makeRoom(c, model, p)
        try {
            return use()
        } finally {
            putBack(c, model, unloaded, back)
        }
    }

    /** After a job: if models had to make room, unload `target` and load them back. */
    fun putBack(c: DeviceClient, target: String, unloaded: List<String>, p: Progress) {
        if (unloaded.isEmpty()) return
        var failed: String? = null
        p.update("Unloading ${short(target)}", null)
        stop(c, target)
        // One after the other, in the one order (5.8.65). One that fails doesn't keep the others from coming back;
        // the failure is said at the end.
        val not = loadBack(c, unloaded, "After ${short(target)}") { p.update(it.replaceFirstChar { ch -> ch.uppercase() }, null) }
        if (not.isNotEmpty()) failed = "Couldn't load back ${not.joinToString(", ") { short(it) }}"
        // Said, not thrown (5.8.41): this runs in the callers' `finally`, where throwing replaced a finished result
        // (an edit, a cut-out, a song, the recommendations) with this message and the result was lost.
        failed?.let {
            ApiLog.add("$it after ${short(target)}; what was made is kept. Load it in Models when there's room.", "Models", isProblem = true)
            NoteLayer.current.value = NoteLayer.Note(android.os.SystemClock.uptimeMillis(), "$it. What was made is kept; load it in Models when there's room.")
        }
    }

    /**
     * How a chat model thinks, from its /v1/models entry: "switch" (enable_thinking on or off), "always"
     * (reasons whatever it's sent, like gpt-oss: only the effort can change) or "none". Looked up once per model.
     */
    fun thinkingMode(c: DeviceClient, model: String): String {
        thinkingModes[c.base + " " + model]?.let { return it }
        val data = try {
            c.request("GET", "/v1/models", null, 15).json().optJSONArray("data")
        } catch (e: Exception) {
            null
        }
        var t: JSONObject? = null
        var listed = false
        if (data != null) for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            if (item.optString("id") == model) { listed = true; t = item.optJSONObject("thinking") }
        }
        // Only gpt-oss truly can't stop (and refuses enable_thinking). A model reported as thinking but not switchable
        // (Ornith-1.5) switches off with enable_thinking all the same (tiiny-api-notes: "the store is right").
        val mode = when {
            model.contains("gpt-oss") -> "always"
            t == null -> "switch"
            !t.optBoolean("supported", false) -> "none"
            else -> "switch"
        }
        // Only what the Tiiny actually said is kept: also a model it lists without a "thinking" part (5.8.83: such a
        // model was asked for anew, and /v1/models logged, with every answer).
        if (t != null || listed) thinkingModes[c.base + " " + model] = mode
        return mode
    }

    /**
     * Thinking on or off for one request, the same way everywhere: gpt-oss ("always") by its effort ([effort] on,
     * "low" off); every other model by enable_thinking, "none" too: a model that reports it can't think may reason
     * anyway (Qwen-Image's prompt enhancers) unless told not to; the flag is ignored where it means nothing.
     */
    fun thinking(body: JSONObject, mode: String, on: Boolean, effort: String = "medium"): JSONObject = body.apply {
        if (mode == "always") put("reasoning_effort", if (on) effort else "low")
        else put("chat_template_kwargs", JSONObject().put("enable_thinking", on && mode == "switch"))
    }

    /**
     * Qwen's own sampling for its models (model card, "Best Practices"): thinking temperature 0.6, top_p 0.95, top_k 20;
     * without thinking 0.7, 0.8, 20. Qwen warns that greedy decoding makes thinking repeat endlessly, and the app sent
     * nothing before (whatever the Tiiny then used). [penalty] (presence_penalty, Qwen: 0 to 2) after a loop. Other
     * models keep their own defaults; a model whose request refuses these is asked without them from then on.
     * Your own values for a model (Models → ⓘ → Sampling, 5.8.27) replace the temperature: the thinking one for a
     * round with thinking, the answer one for a round without. [long]: a long task in the background.
     */
    fun sampling(body: JSONObject, model: String, thinking: Boolean, penalty: Double = 0.0, long: Boolean = false): JSONObject = body.apply {
        if (model in noSampling) return@apply
        val qwen = model.contains("qwen", ignoreCase = true)
        if (qwen) {
            put("temperature", if (thinking) 0.6 else 0.7)
            put("top_p", if (thinking) 0.95 else 0.8)
            put("top_k", 20)
        }
        Sampling.of(model, long)?.let { put("temperature", if (thinking) it.think else it.answer) }
        if (penalty > 0) put("presence_penalty", penalty)
    }

    /** Models whose request refused the sampling settings (see [sampling]). */
    private val noSampling = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Was [e] the Tiiny refusing the sampling settings? Then they're left out for [model] from now on (true: ask again). */
    fun samplingRefused(e: Exception, model: String, body: JSONObject): Boolean {
        val sent = listOf("temperature", "top_p", "top_k", "presence_penalty").any { body.has(it) }
        if (!sent || model in noSampling || !Regex("(?i)top_k|top_p|presence_penalty|temperature")
                .containsMatchIn(e.message ?: "")) return false
        noSampling.add(model)
        ApiLog.add("$model refused the sampling settings (${e.message?.take(120)}): asked without them from now on", "Chat", isProblem = true)
        return true
    }

    /**
     * Watches the thinking stream for a loop: once past 6,000 characters, every 1,500 more. A loop is thinking that
     * truly goes round: the end of it is the same passage again, back to back, with nothing new between (two
     * identical cycles, and at least [REPEATED] characters of it), or its last 300 characters stand in it six times.
     *
     * Until 5.8.27 three times anywhere was enough. Thinking about code quotes the same lines again and again while
     * it moves on, so Code broke off models that weren't looping (the same model on the same task ran through elsewhere).
     */
    class LoopWatch {
        private val text = StringBuilder()
        private var next = 6_000
        @Volatile var looped = false
            private set

        fun feed(piece: String) {
            if (looped || piece.isEmpty()) return
            text.append(piece)
            if (text.length < next) return
            next = text.length + 1_500
            val n = text.length
            val tail = text.substring(n - 300)
            // Where the same 300 characters stood last before: the length of one round, if it is one.
            val before = text.lastIndexOf(tail, n - 301)
            if (before < 0) return
            val period = (n - 300) - before
            val rounds = maxOf(2, (REPEATED + period - 1) / period)
            val from = n - (rounds - 1) * period
            if (from - period >= 0 && (from until n).all { text[it] == text[it - period] }) { looped = true; return }
            var count = 0
            var at = text.indexOf(tail)
            while (at >= 0 && count < 6) { count++; at = text.indexOf(tail, at + tail.length) }
            if (count >= 6) looped = true
        }

        val length get() = text.length

        private companion object {
            /** How much must repeat back to back: a short phrase said twice in a row is no loop. */
            const val REPEATED = 1_200
        }

        /** A model that thinks inside <think>…</think> in its answer (not as reasoning): that part is watched too. */
        private var inThink = false
        fun feedContent(piece: String) {
            if (piece.isEmpty()) return
            var rest = piece
            while (rest.isNotEmpty()) {
                if (inThink) {
                    val end = rest.indexOf("</think>")
                    if (end < 0) { feed(rest); return }
                    feed(rest.substring(0, end)); inThink = false; rest = rest.substring(end + 8)
                } else {
                    val start = rest.indexOf("<think>")
                    if (start < 0) return
                    inThink = true; rest = rest.substring(start + 7)
                }
            }
        }
    }

    /** What thinkingMode found per model, so helpers called several times at once don't each ask again. */
    private val thinkingModes = java.util.concurrent.ConcurrentHashMap<String, String>()

    // ---------------- images ----------------

    /** The picture forming, while an image is made with live preview on (and the step it shows); null otherwise. */
    val livePreview = kotlinx.coroutines.flow.MutableStateFlow<Pair<ByteArray, Int>?>(null)
    /** Whether the progress card shows the preview (switchable while the image is being made). */
    val showPreview = kotlinx.coroutines.flow.MutableStateFlow(false)

    /** Each image model's own step count, as its live route tells it ("… between 1 and steps (40)"). */
    internal val modelSteps = java.util.concurrent.ConcurrentHashMap<String, Int>()

    data class VoiceCaps(
        val clone: Boolean,
        val speakers: List<String>,
        val design: Boolean,
        val instruct: Boolean,
        val languages: List<String>,
    )

    internal val newOs = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /** What the song model is, from /v1/music/info: SongGeneration (preview, resume) or a plain one (AceStep, YuE2). */
    data class SongInfo(
        val known: Boolean,
        val plain: Boolean,
        val ace: Boolean,
        val yue: Boolean,
        val steps: Double?,
        val temperature: Double?,
        val topK: Double?,
        val topP: Double?,
        val maxSteps: Int?,
        val maxSeconds: Int,
        val secsPerSec: Double?,
        /** Takes a style reference: a clip of music whose feel the song borrows (SongGeneration, AceStep; not YuE2). */
        val styleRef: Boolean = false,
    )

    /** A made song, and the device's session id when it was a preview that can be continued. */
    class SongOut(val entry: ResultEntry, val session: String?)

    const val PROMPT_SYSTEM = "You improve prompts for a text-to-image model. Rewrite the user's idea as one vivid, concrete prompt: " +
        "subject, setting, composition, lighting, style, mood. Keep everything the user asked for and invent nothing " +
        "that contradicts it. Under 80 words. Reply with the prompt only: no preamble, no quotes, no lists."

    /** For a video (5.9.2): what moves and how the camera moves, which an image prompt doesn't say. */
    const val VIDEO_SYSTEM = "You improve prompts for a text-to-video model. Rewrite the user's idea as one vivid, concrete prompt for a " +
        "short clip: the subject, what moves and how, the camera's movement, setting, lighting, mood. Keep everything the user asked " +
        "for and invent nothing that contradicts it. Under 80 words. Reply with the prompt only: no preamble, no quotes, no lists."

    const val EDIT_SYSTEM = "You improve instructions for an image-editing model that changes an existing picture. Rewrite the user's " +
        "request as one clear, specific edit instruction: say exactly what to change and what must stay the same " +
        "(subject, pose, framing, style). Under 60 words. Reply with the instruction only: no preamble, no quotes."

    const val LYRICS_SYSTEM = "You write song lyrics for a singing model. Use only these section tags, each alone on its own line: " +
        "[verse], [chorus], [bridge]. Under each tag write 2-4 short singable lines, one per line, then a blank line " +
        "before the next tag. Repeat the chorus word for word. No title, no notes, no other markup, no blank lines " +
        "inside a section. Reply with the lyrics only."

    const val TAGS_SYSTEM = "You write prompts for Foundation-1, a model that makes instrument loops from comma-separated tags. Turn the " +
        "user's description into tags: first exactly one instrument, then 1-3 character tags, 1-2 phrase tags and 0-2 " +
        "effect tags. Prefer tags from the vocabulary given; never mention drums, tempo, bars or key. Reply with one " +
        "line of comma-separated tags only."

    /** One typed question for a Text Classification (Jev / System One) model. */
    data class Question(val type: String, val instructions: String, val options: List<String>)

    data class VideoInfo(
        val canvases: List<String>, val steps: List<Int>, val defaultSteps: Int, val fps: Int, val audio: Boolean,
        /** Size → the frames it takes, where the model says so. */
        val rules: Map<String, VideoRule> = emptyMap(),
        /** The model stated its frame rate ([fps] is else the usual 24, not shown as its own). */
        val fpsSaid: Boolean = false,
    )

    /** A stage's result: in memory ([data]), or, for the last stage's, in [file] (5.8.115; then [data] is empty). */
    internal class Artifact(val name: String, val data: ByteArray, val mime: String, val file: java.io.File? = null)

    /** What a loaded 3D model offers (its /v1/3d/capabilities); Hunyuan3D's options when it doesn't say. */
    data class MeshCaps(
        val family: String,
        val known: Boolean,
        val stages: List<String>,
        /** (value, label, hint) of the geometry details it accepts: draft / standard / high */
        val precisions: List<Triple<String, String, String>>,
        val qualities: List<String>,
        val assetQualities: List<String>,
    ) {
        val simplify get() = "simplify" in stages
        val texture get() = "texture" in stages && "export" in stages
    }

    data class MeshOptions(
        val precision: String,
        val quality: String,
        val assetQuality: String?,
        /** 0 = keep every polygon (no simplify stage) */
        val faces: Int,
        val textured: Boolean,
        val seed: Long?,
        /** An image model that puts the subject on a transparent background first, or null. */
        val cutoutModel: String?,
        val cutoutSize: String,
    )

    internal const val CUTOUT_PROMPT = "Extract the main subject from this photo onto a transparent background. Keep the subject exactly the same: " +
        "shape, colours, details. Remove everything else. The image has an alpha channel and a transparent background."

}
