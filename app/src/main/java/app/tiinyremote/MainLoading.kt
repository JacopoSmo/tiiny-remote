package app.tiinyremote

import android.app.Application
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Loading and unloading models, and making room for them.

/** What [id] and the loaded models take beyond what they register (see [RealShare]), for a plan to load [id]. */
internal fun MainViewModel.realExtra(id: String, plan: Plan): Double =
    RealShare.extra(id, plan.npuRequired) +
        RealShare.extra(_state.value.models.filter { it.running && it.id != id && it.npuUsage != null }.associate { it.id to it.npuUsage!! })

fun MainViewModel.dismissDropped() {
    _state.update { it.copy(dropped = null) }
}

/**
 * ↻ Make room (5.8.57): the model that gives way is unloaded, the dropped one loaded and waited for, then
 * the first loaded back. What the user did by hand on 17 Dec, eleven times in an afternoon. Nothing loads by itself
 * meanwhile (RoomHold). If the dropped one is dropped again, the other still comes back, and that is said.
 */
fun MainViewModel.makeRoomAndLoad() {
    val d = _state.value.dropped ?: return
    _state.update { it.copy(dropped = null) }
    val way = d.giveWay ?: run { load(d.model, force = true); return }
    viewModelScope.launch {
        setWorking(d.model.id, true)
        setWorking(way.id, true)
        RoomHold.hold(15 * 60_000L)
        RoomHold.swapping = true
        swapIds = setOf(d.model.id, way.id)
        // No window for either while this runs or after it failed (5.8.58): on 17 Dec each failed swap offered the
        // next one, and two models changed places twice. They may show again once they have loaded.
        droppedShown.add(d.model.id); droppedShown.add(way.id)
        val quiet = Progress({ _, _ -> }, { false })
        var loaded = false
        try {
            ApiLog.add("Make room: ${way.name} makes way for ${d.model.name} and is loaded back after it", "Models")
            toast("Unloading ${way.name}, then loading ${d.model.name}…")
            // What the app does here isn't a load the Tiiny gave up: not said as one.
            AppStops.mark(way.id)
            AppStops.mark(d.model.id)
            loaded = withContext(Dispatchers.IO) {
                val c = DeviceClient(settings.tiinyUrl, settings.apiKey)
                RoomHold.asSwap {
                    if (!Tools.stop(c, way.id)) throw MediaException("Couldn't unload ${way.name}")
                    Tools.launch(c, d.model.id, quiet, wait = false)
                    loadedOrDropped(d.model.id)
                }
            }
            AppStops.mark(d.model.id)
            if (loaded) toast("${d.model.name} is loaded; loading ${way.name} back…")
            else ApiLog.add("Make room: the Tiiny dropped ${d.model.name} again, with ${way.name} unloaded too; ${way.name} is loaded back", "Models", isProblem = true)
            val back = withContext(Dispatchers.IO) {
                val c = DeviceClient(settings.tiinyUrl, settings.apiKey)
                RoomHold.asSwap {
                    Tools.launch(c, way.id, quiet, wait = false)
                    loadedOrDropped(way.id)
                }
            }
            when {
                loaded && back -> { ApiLog.add("Make room: ${d.model.name} and ${way.name} are both loaded", "Models"); toast("${d.model.name} and ${way.name} are both loaded") }
                loaded -> { ApiLog.add("Make room: ${d.model.name} is loaded, but the Tiiny dropped ${way.name} on its way back. ${NpuRoom.SWAP_FAILED_WAY}", "Models", isProblem = true)
                    toast("${d.model.name} is loaded, but ${way.name} didn't load back. ${NpuRoom.SWAP_FAILED_WAY}") }
                back -> toast("The Tiiny dropped ${d.model.name} again; ${way.name} is loaded back. ${NpuRoom.SWAP_FAILED_WAY}")
                else -> { ApiLog.add("Make room: neither ${d.model.name} nor ${way.name} loaded. ${NpuRoom.SWAP_FAILED_WAY}", "Models", isProblem = true)
                    toast("Neither ${d.model.name} nor ${way.name} loaded. ${NpuRoom.SWAP_FAILED_WAY}") }
            }
        } catch (e: Exception) {
            ApiLog.add("Make room failed: ${e.message}", "Models", isProblem = true)
            toast(e.message ?: "Make room failed")
        } finally {
            RoomHold.swapping = false
            swapIds = emptySet()
            RoomHold.release()
            setWorking(d.model.id, false)
            setWorking(way.id, false)
            refresh()
        }
    }
}

/** Waits for a started load: true once the model runs, false when the Tiiny drops it or 7 minutes pass. */
private fun MainViewModel.loadedOrDropped(id: String): Boolean {
    val began = System.currentTimeMillis()
    var gone = 0
    while (System.currentTimeMillis() - began < 7 * 60_000L) {
        Thread.sleep(3_000)
        val m = runCatching { api().catalog().models.firstOrNull { it.id == id } }.getOrNull() ?: continue
        if (m.running) return true
        // Neither loading nor loaded, three readings running and not in the first 15 s: dropped.
        gone = if (m.status == "loading" || m.onNpu) 0 else gone + 1
        if (gone >= 3 && System.currentTimeMillis() - began > 15_000L) return false
    }
    return false
}
fun MainViewModel.sawFault(f: String?) {
    _faultSeen.value = f
}

// ---------- models ----------

fun MainViewModel.load(model: ModelInfo, force: Boolean = false) {
    if (!force) {
        // This model beside one it has faulted the NPU with at least twice: asked first.
        val app = getApplication<Application>()
        val loaded = _state.value.models.filter { it.running && (it.npuUsage ?: 0.0) >= FaultMath.MIN_SHARE }.map { it.testKey }
        // By the Tiiny's own name (as the NAS reports faults), so renaming a model in the app keeps its faults.
        FaultMath.warn(FaultLog.all(app), model.testKey, loaded, FaultLog.silenced(app))?.let { (other, n, last) ->
            _state.update { it.copy(faultWarn = FaultWarn(model, _state.value.models.first { m -> m.testKey == other }, n, last)) }
            return
        }
    }
    // Not into a swap (5.8.58), so the swap's own outcome stays readable. (Two loads at once aren't dropped as such:
    // on 17 Dec two at once loaded at 18:09:16 and 18:30:35, and one of two was dropped at 17:56:30 and 18:30:59.)
    if (RoomHold.swapping) { toast("↻ Make room is still moving models: load ${model.name} when it's done"); return }
    // Loading a model yourself ends Always ready's pause after Unload all.
    if (readyPausedUntil > System.currentTimeMillis()) { readyPausedUntil = 0L; ApiLog.add("Always ready: on again (you loaded ${model.name})", "Models") }
    viewModelScope.launch {
        setWorking(model.id, true)
        try {
            var asked = withContext(Dispatchers.IO) { api().plan(model.id) }
            // Room needed while another model still loads (5.8.86, as a job's loading since 5.8.85): waited for
            // first (up to 4 minutes in all), then asked again. On 21 Dec the window offered DaisyRose-27B-Turbo
            // while it loaded, and agreeing broke its load off twice.
            if (asked.unloadRequired && asked.targetStatus !in setOf("loading", "running")) {
                val waited = withContext(Dispatchers.IO) {
                    Tools.waitForOtherLoads(DeviceClient(settings.tiinyUrl, settings.apiKey), model.id,
                        Progress({ msg, _ -> if (msg.startsWith("Waiting for")) toast(msg) }, { false }))
                }
                if (waited) asked = withContext(Dispatchers.IO) { api().plan(model.id) }
            }
            // Shown as loading here, but the Tiiny reports it as not loading (5.8.64): it dropped the load without a
            // word and the list hasn't caught up. On 17 Dec 22:30 d3-lite was launched three times in 40 s this
            // way, each load gone again, and the app said "dropped" only after 51 s.
            if (model.status == "loading" && asked.targetStatus != null && asked.targetStatus !in setOf("loading", "running")) {
                val said = "The Tiiny no longer loads ${model.name} (it reports it as \"${asked.targetStatus}\"), though it accepted the load: " + (LoadStream.reason(model.id) ?: "it gave no reason") + ". Loading it again."
                ApiLog.add(said, "Models", isProblem = true)
                toast("The Tiiny dropped ${model.name}; loading it again")
            }
            // Already loaded or loading by the Tiiny's own word (5.8.75): said, and no load sent. A second tap on
            // 19 Dec sent a load for a running model.
            NpuRoom.alreadyThere(model.name, asked.targetStatus)?.let { said ->
                ApiLog.add("$said: no load sent", "Models")
                toast(said)
                TiinyApi.invalidate()
                return@launch
            }
            // By what the models really take (5.8.55), as the app's own loading does since 5.8.49.
            val more = realExtra(model.id, asked)
            val plan = asked.withReal(more)
            if (more > 0 && plan.unloadRequired && !asked.unloadRequired) ApiLog.add(
                "${model.name}: reckoned with ${Math.round(more)}% more of the NPU than the Tiiny registers: it doesn't fit as it is. Why more: the Store lists newer shares than some installed models registered (flux-3-image-klein takes about 36%, says Tiiny support), and the Memory test may have seen a model take more on this Tiiny.", "Models")
            if (plan.unloadRequired) {
                val room = roomFor(model.id, plan)
                if (plan.candidateId != null || room.isNotEmpty()) {
                    val loading = if (room.isNotEmpty()) room.filter { it.status == "loading" }.map { it.name }
                    else listOfNotNull(plan.candidateName.takeIf { plan.candidateStatus == "loading" })
                    _state.update { it.copy(swap = PendingSwap(model.id, model.name, plan, room, more, loading, NasNow.running)) }
                    return@launch
                }
            }
            if (NpuGate.busy) toast("${model.name} loads once the answer being written is finished")
            LoadAhead.note(getApplication(), model.id, model.name)
            AppStops.clear(model.id) // loaded anew: if the Tiiny drops it, that is said (5.8.55)
            RoomHold.hold(20_000L) // until it shows as loading: the room is this model's
            withContext(Dispatchers.IO) { api().launch(model.id) }
            toast("Loading ${model.name}…")
        } catch (e: TiinyException) {
            ApiLog.add("Loading ${model.id} failed: ${e.message}")
            if (e.kind == TiinyException.Kind.NOT_FOUND) {
                setUnavailable(_state.value.unavailable + model.id)
                toast("${model.name} isn't available on the Tiiny. If it's a leftover copy, delete it with the bin on its card.")
            } else {
                toast(e.message ?: "Loading failed")
            }
        } catch (e: Exception) {
            // Anything else on the way (the wait for another load losing its network, say): said, not a crash.
            ApiLog.add("Loading ${model.id} failed: ${e.message ?: e.javaClass.simpleName}")
            toast(e.message ?: "Loading failed")
        } finally {
            setWorking(model.id, false)
            refresh()
        }
    }
}

/**
 * The helper (when on) and the d3 decision model (Thinking on Auto kept loaded), and with them the roles the one
 * room order goes by (5.8.65): who the helper is, which are decision models, which are chat models.
 */
internal fun MainViewModel.keepIds(): Set<String> {
    val st = settings
    val models = _state.value.models
    val helper = st.helperModel.takeIf { st.helperOn && it.isNotBlank() }
    val deciders = if (st.keepDecide) models.filter { it.running && it.isDecider }.map { it.id }.toSet() else emptySet()
    Tools.KeepLoaded.helper = helper
    Tools.KeepLoaded.deciders = deciders
    Tools.KeepLoaded.chat = models.filter { it.isChat && !it.isDecider }.map { it.id }.toSet()
    return setOfNotNull(helper) + deciders
}

/**
 * What to unload so [targetId] fits, from the loaded models' known shares: the smallest single model that frees
 * enough, else the fewest models together (largest first). The Tiiny's own suggestion is just one model, often too
 * small, so it took several questions and unloaded models for nothing. Empty when the shares aren't known.
 */
private fun MainViewModel.roomFor(targetId: String, plan: Plan): List<ModelInfo> {
    Tools.KeepLoaded.ids = keepIds()
    // With NPU_MARGIN to spare, as Tools.makeRoom and the NAS agent: filled to exactly 100%, a load hangs.
    val need = (plan.npuRequired ?: return emptyList()) - (plan.npuAvailable ?: return emptyList()) +
        (if (plan.marginTaken) 0.0 else NPU_MARGIN)
    val loaded = _state.value.models.filter { it.running && it.id != targetId && it.npuUsage != null }
    // The one order, whatever is loaded (5.8.65): the helper, the decision model after it, the other small ones the
    // largest first, the main chat model last. (Before: helper and d3 first for a Create model, last for any other.)
    val ids = Tools.roomOrder(loaded.associate { it.id to it.npuUsage!! }, need)
    return ids.mapNotNull { id -> loaded.firstOrNull { it.id == id } }
}

/** The fault warning's answers: load anyway, unload the other model first, or never ask for this pair again. */
fun MainViewModel.answerFaultWarn(choice: String) {
    val w = _state.value.faultWarn ?: return
    _state.update { it.copy(faultWarn = null) }
    when (choice) {
        "anyway" -> load(w.model, force = true)
        "silence" -> {
            FaultLog.silence(getApplication(), FaultMath.key(w.model.testKey, w.other.testKey))
            load(w.model, force = true)
        }
        "first" -> viewModelScope.launch {
            // The other one out first (the helper switched off, if it was the helper), then this one in.
            if (settings.helperModel == w.other.id) setDisplay(settings.copy(helperOn = false))
            setWorking(w.other.id, true)
            try {
                withContext(Dispatchers.IO) { api().stop(w.other.id) }
            } catch (e: Exception) {
                toast(e.message ?: "Unloading failed")
            } finally {
                setWorking(w.other.id, false)
            }
            load(w.model, force = true)
        }
    }
}

/** Unloads the models chosen (or the one the Tiiny suggested), then tries the load again (re-asks if still short). */
fun MainViewModel.confirmSwap() {
    val swap = _state.value.swap ?: return
    _state.update { it.copy(swap = null) }
    val victims = swap.victims.map { it.id }.ifEmpty { listOfNotNull(swap.plan.candidateId) }
    if (victims.isEmpty()) return
    viewModelScope.launch {
        setWorking(swap.targetId, true)
        RoomHold.hold() // the room made here is the target's: nothing loads by itself into it (5.8.55)
        try {
            // Said in the log (5.8.85): on 21 Dec Parakeet went this way with no line saying who unloaded it or why.
            val names = victims.map { v -> _state.value.models.firstOrNull { it.id == v }?.name ?: swap.plan.candidateName?.takeIf { v == swap.plan.candidateId } ?: v.substringAfterLast('/') }
            val job = NasNow.running
            ApiLog.add(NpuRoom.swapSaid(names, swap.targetName) + (job?.let { ", while the NAS ran a job" } ?: ""), "Models")
            // Said to the NAS at once (5.8.104), so its test doesn't take the room back before the phone is at work.
            if (job != null) withContext(Dispatchers.IO) { NasAgent.hold(NightShift.connectors(getApplication()), 90, "the phone is loading ${swap.targetName}") }
            withContext(Dispatchers.IO) { for (v in victims) { AppStops.mark(v); api().stop(v) } }
        } catch (e: TiinyException) {
            toast(e.message ?: "Unloading failed")
            setWorking(swap.targetId, false)
            return@launch
        }
        setWorking(swap.targetId, false)
        refresh()
        val target = _state.value.models.firstOrNull { it.id == swap.targetId }
            ?: ModelInfo(swap.targetId, swap.targetName, "", null, null, "stopped", false)
        load(target)
    }
}

fun MainViewModel.cancelSwap() {
    _state.update { it.copy(swap = null) }
}

/**
 * "Wait" in "Not enough NPU room" (5.8.86): the models still loading are waited for (up to 4 minutes in all),
 * then the load is tried again from the start; nothing is unloaded meanwhile.
 */
fun MainViewModel.waitThenLoad() {
    val sw = _state.value.swap ?: return
    _state.update { it.copy(swap = null) }
    val model = _state.value.models.firstOrNull { it.id == sw.targetId } ?: return
    ApiLog.add("${sw.targetName}: waiting for ${sw.stillLoading.joinToString(" and ")} to finish loading, as you chose (⏳ Wait)", "Models")
    viewModelScope.launch {
        setWorking(model.id, true)
        try {
            withContext(Dispatchers.IO) {
                Tools.waitForOtherLoads(DeviceClient(settings.tiinyUrl, settings.apiKey), model.id,
                    Progress({ msg, _ -> if (msg.startsWith("Waiting for")) toast(msg) }, { false }), patient = true)
            }
        } catch (e: Exception) {
            // The wait itself broke off: the load is still tried, and says what it finds.
            ApiLog.add("${sw.targetName}: the wait broke off (${e.message ?: e.javaClass.simpleName}); trying the load", "Models")
        } finally {
            setWorking(model.id, false)
        }
        TiinyApi.invalidate()
        load(model, force = true)
    }
}

fun MainViewModel.unload(model: ModelInfo, sure: Boolean = false) {
    // A job on the NAS may be using it (5.8.28: a tap on Unload broke a running Quick check without a word).
    NasNow.running?.takeIf { !sure }?.let { job -> _state.update { it.copy(nasUnload = NasUnload(model, job)) }; return }
    // The helper unloaded by hand: not loaded again by itself beside the same chat models.
    if (model.id == settings.helperModel) helperPausedFor = _state.value.models.filter { it.running && it.isChat && it.id != model.id }.map { it.id }.toSet()
    // Unloading an "Always ready" model yourself means you don't want it kept: that setting goes off.
    // Only the model the slot keeps: one of the same kind loaded for a single job (Qwen3-ASR beside Parakeet) leaves it on.
    val s0 = settings
    val mine = _state.value.models.filter { it.id !in _state.value.unavailable }
    fun kept(task: String, kind: (ModelInfo) -> Boolean) = kind(model) && keptModel(task, mine.filter(kind), s0.keepPicks)?.id == model.id
    val isKept = s0.keepAsr && kept("transcribe") { it.isAsr } || s0.keepOcr && kept("ocr") { it.isOcr } ||
        s0.keepEmbed && kept("embed") { it.isEmbedder } || s0.keepRerank && kept("rerank") { it.isReranker } ||
        s0.keepTts && kept("speechfast") { it.isSpeech } || s0.keepDecide && kept("decide") { it.isDecider }
    if (isKept) {
        setDisplay(s0.copy(
            keepAsr = s0.keepAsr && !model.isAsr, keepOcr = s0.keepOcr && !model.isOcr,
            keepEmbed = s0.keepEmbed && !model.isEmbedder, keepRerank = s0.keepRerank && !model.isReranker,
            keepTts = s0.keepTts && !model.isSpeech, keepDecide = s0.keepDecide && !model.isDecider,
        ))
        val what = when {
            model.isAsr -> "Transcribe (ASR)"
            model.isOcr -> "Read text (OCR)"
            model.isEmbedder -> "the embedding model"
            model.isSpeech -> "reading aloud"
            model.isDecider -> "the decision model"
            else -> "the reranker"
        }
        toast("Always ready: $what switched off")
        // In the log too (5.8.86): on 21 Dec d3-lite stayed out after 15:50 and the log didn't say why.
        ApiLog.add("Always ready: $what switched off, as you unloaded ${model.name} (switch it on again in Settings → Always ready)", "Models")
    }
    viewModelScope.launch {
        setWorking(model.id, true)
        try {
            AppStops.mark(model.id)
            UserStop.mark(model.id)
            withContext(Dispatchers.IO) { api().stop(model.id) }
            // Said in the log too: a NAS test using it then fails, and the log should say why (4 Dec).
            ApiLog.add("${model.name} unloaded by you", "Models")
            toast("${model.name} unloaded")
            // Shown as unloaded at once (5.8.113): on a bad connection the list read after it timed out, the model
            // went on showing "Loaded" and was unloaded a second time 40 s later (25 Dec 2026, 22:49). The next
            // list that arrives says how it really stands.
            _state.update { st -> st.copy(models = st.models.map { if (it.id == model.id && it.running) it.copy(status = "stopped") else it }) }
        } catch (e: TiinyException) {
            ApiLog.add("Unloading ${model.id} failed: ${e.message}")
            toast(e.message ?: "Unloading failed")
        } finally {
            setWorking(model.id, false)
            refresh()
        }
    }
}

/** The answer to "the NAS is running a job: unload all the same?". */
fun MainViewModel.answerNasUnload(yes: Boolean) {
    val ask = _state.value.nasUnload ?: return
    _state.update { it.copy(nasUnload = null) }
    if (yes) { if (ask.model != null) unload(ask.model, sure = true) else unloadAll(sure = true) }
}

/** The NPU panel's "Unload all": every model off in one go; "Always ready" ones come back after you load one, or in 10 minutes. */
fun MainViewModel.unloadAll(sure: Boolean = false) {
    NasNow.running?.takeIf { !sure }?.let { job -> _state.update { it.copy(nasUnload = NasUnload(null, job)) }; return }
    // One at a time (5.8.57): on 17 Dec it went out twice in the same second, and the second answer listed a
    // model as failed that the first had already unloaded.
    if (!unloadingAll.compareAndSet(false, true)) return
    viewModelScope.launch {
        try {
            // Always ready doesn't load straight back what you just unloaded (it did, 4 s before Unload all, 9 Dec).
            readyPausedUntil = System.currentTimeMillis() + 10 * 60_000L
            AppStops.mark("*")
            UserStop.mark()
            withContext(Dispatchers.IO) { api().unloadAll() }
            ApiLog.add("All models unloaded (asked from the app)", "Models")
            if (settings.let { it.keepAsr || it.keepOcr || it.keepEmbed || it.keepRerank || it.keepTts || it.keepDecide })
                ApiLog.add("Always ready: paused because you unloaded, until you load a model or for 10 minutes", "Models")
            toast("All models unloaded")
        } catch (e: TiinyException) {
            readyPausedUntil = 0L // nothing was unloaded: no reason to hold Always ready back
            ApiLog.add("Unloading all failed: ${e.message}", "Models", isProblem = true)
            toast(e.message ?: "Unloading all failed")
        } finally {
            unloadingAll.set(false)
            refresh()
        }
    }
}

/** ⏳ → Interrupt: ends every chat answer on the Tiiny (a stuck answer, say); the models stay loaded. */
fun MainViewModel.interruptAll() {
    viewModelScope.launch {
        try {
            AppStops.mark("*")
            UserStop.mark()
            withContext(Dispatchers.IO) { api().interruptAll() }
            ApiLog.add("Every chat answer the Tiiny was writing interrupted (asked from the app); images, video, OCR and 3D go on", "Models")
            toast("Interrupted")
        } catch (e: TiinyException) {
            ApiLog.add("Interrupting failed: ${e.message}", "Models", isProblem = true)
            toast(e.message ?: "Interrupting failed")
        } finally {
            refresh()
        }
    }
}

/** Settings → Power off / Restart the Tiiny. Loaded models are unloaded and running jobs stop on the device. */
fun MainViewModel.power(restart: Boolean) {
    viewModelScope.launch {
        try {
            withContext(Dispatchers.IO) { if (restart) api().reboot() else api().shutdown() }
            ApiLog.add(if (restart) "Tiiny restarting (asked from the app)" else "Tiiny switching off (asked from the app)", "Device")
            toast(
                if (restart) "The Tiiny is restarting: it's back in a few minutes" +
                    (if (settings.autoUnlock && canUnlock(settings)) ", then the app unlocks it." else ". Then unlock it on the Activity page.")
                else "The Tiiny switches off in about 10 seconds. To switch it on again, press its power button.",
            )
            lastAutoUnlock = 0L // after a restart, unlock as soon as it answers
            autoUnlockFails = 0
        } catch (e: Exception) {
            ApiLog.add("${if (restart) "Restart" else "Power off"} failed: ${e.message}", "Device")
            toast("${if (restart) "Restart" else "Power off"} failed: ${e.message}")
        }
    }
}

/** "Try again" on a model marked unavailable. */
fun MainViewModel.retry(model: ModelInfo) {
    setUnavailable(_state.value.unavailable - model.id)
    load(model)
}

internal fun MainViewModel.setUnavailable(ids: Set<String>) {
    store.setUnavailable(ids)
    _state.update { it.copy(unavailable = ids) }
}

internal fun MainViewModel.setWorking(id: String, on: Boolean) {
    _state.update { it.copy(working = if (on) it.working + id else it.working - id) }
}
