package app.tiinyremote

import android.app.Application
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.tiinyremote.MainViewModel.StartFailed

// What is loaded by itself: the helper, Always ready, load ahead; and the notes on what sits on the NPU.

/** Loads [model] by itself (the helper beside [main]): only if it fits; never a swap offer nobody asked for. */
internal fun MainViewModel.autoLoad(model: ModelInfo, main: ModelInfo) {
    viewModelScope.launch {
        // Never while a test runs on the NAS (it measures from a clean slate). A NAS that doesn't answer is asked
        // again after 1, 3 and 5 minutes, then taken as off (HelperNas). Checked before anything shows.
        val app = getApplication<Application>()
        if (withContext(Dispatchers.IO) { HelperNas.holds(app) }) {
            helperTriedFor = null
            return@launch
        }
        // A creation in Chat began while the NAS was asked (5.8.46): the helper stays out until it's done.
        if (NpuGate.held) {
            helperTriedFor = null
            return@launch
        }
        // Not beside the load before an answer (5.8.30), and not for a helper that is loaded or loading by now.
        if (_state.value.models.any { it.id == model.id && (it.running || it.status == "loading") }) return@launch
        // Room being made for another load isn't the helper's (5.8.55).
        if (RoomHold.on() || Work.jobRunning()) { helperTriedFor = null; return@launch }
        if (!HelperNas.loading.compareAndSet(false, true)) return@launch
        ApiLog.add("Helper: loading ${model.name} beside ${main.name} (the speed test found it at least 25% faster)", "Models")
        setWorking(model.id, true)
        try {
            val plan = withContext(Dispatchers.IO) { api().plan(model.id) }.let { it.withReal(realExtra(model.id, it)) }
            AppStops.clear(model.id) // loaded anew: if the Tiiny drops it, that is said (5.8.55)
            // Loading or loaded by now (5.8.66): a job put it back in the same second. On 18 Dec 23:59:27 the Tiiny
            // answered "already running or loading", and the line below was written about a helper loading fine.
            if (plan.targetStatus == "loading" || plan.targetStatus == "running") return@launch
            if (plan.unloadRequired) {
                ApiLog.add("Helper: ${model.name} would need another model unloaded: not loaded by itself.", "Models")
                return@launch
            }
            withContext(Dispatchers.IO) { Tools.launch(DeviceClient(settings.tiinyUrl, settings.apiKey), model.id, Progress({ _, _ -> }, { false }), wait = false) }
            refreshNow()
        } catch (e: Exception) {
            ApiLog.add("Helper: couldn't load ${model.name} by itself (${e.message})", "Models")
        } finally {
            setWorking(model.id, false)
            HelperNas.loading.set(false)
        }
    }
}

/**
 * Settings → Always ready: a speech-to-text and/or OCR model loaded whenever there's room on the NPU, so dictation,
 * Translate and OCR start at once. Never unloads anything for it; one load at a time, at most once a minute, and not
 * while a model is writing or loading.
 */
internal fun MainViewModel.keepReady(models: List<ModelInfo>) {
    val st = settings
    if (!st.keepAsr && !st.keepOcr && !st.keepEmbed && !st.keepRerank && !st.keepTts && !st.keepDecide) return
    val now = System.currentTimeMillis()
    if (now < readyPausedUntil) return
    // The last one loaded fine: the next follows at once (after an unlock all came one a minute, 6 minutes in all).
    // Still loading or failed: a minute between tries, as before.
    val lastDone = readyLastId?.let { id -> models.any { it.id == id && it.running } } == true
    // The last load didn't finish: counted; after 2 in a row that model waits (5.8.22).
    val loadedNow = models.filter { it.running }.map { it.id }.toSet()
    readyLastId?.let { id ->
        val m = models.firstOrNull { it.id == id }
        if (m != null && !m.running && m.status != "loading" && now - readyTried > 30_000) {
            val n = (readyFails[id] ?: 0) + 1
            readyFails[id] = n
            readyFailAt[id] = now
            readyFailedBeside = loadedNow
            readyLastId = null
            if (n == 2) {
                val round = (readyRounds[id] ?: 0) + 1
                readyRounds[id] = round
                // One line a round, and after the second round no more tries by the clock (it was a line every 30 minutes, without end).
                if (round == 1) ApiLog.add("Always ready: ${m.name} didn't finish loading twice (the Tiiny dropped it; on a nearly full NPU a model can fail to start though its registered share fits; " +
                    "↻ Make room has helped); tried again in 30 minutes, or once a model is unloaded", "Models", isProblem = true)
                else if (round == 2) ApiLog.add("Always ready: ${m.name} didn't load after the 30 minutes either: waiting until a model is unloaded, " +
                    "the Tiiny restarts or you load it yourself", "Models", isProblem = true)
                ReadyWaiting.ids.value = readyRounds.filterValues { it >= 1 }.keys.toSet()
            }
        } else if (m?.running == true) { readyFails.remove(id); if (readyRounds.remove(id) != null) ReadyWaiting.ids.value = readyRounds.keys.toSet() }
    }
    // Something was unloaded since: worth trying again.
    if (readyFails.isNotEmpty() && readyFailedBeside.any { it !in loadedNow }) { readyFails.clear(); readyRounds.clear(); ReadyWaiting.ids.value = emptySet() }
    // Loaded by hand meanwhile: no longer waiting.
    if (readyRounds.keys.any { it in loadedNow }) { readyRounds.keys.removeAll(loadedNow); readyFails.keys.removeAll(loadedNow); ReadyWaiting.ids.value = readyRounds.keys.toSet() }
    if (now - readyTried < (if (lastDone) 3_000 else 60_000) || NpuGate.busy || NpuGate.held || models.any { it.status == "loading" }) return
    // Room being made for a load by hand, or that load being started (5.8.55): it isn't Always ready's to take.
    if (RoomHold.on(now) || _state.value.working.isNotEmpty() || _state.value.swap != null) return
    // Not to the last percent: filled to exactly 100%, a load hangs (MOSS was tried every minute beside Arete).
    // By what the loaded models really take where that is known to be more than they register (5.8.49).
    val free = 100 - NPU_MARGIN - models.filter { it.running || it.status == "loading" }.sumOf { RealShare.of(it.id, it.npuUsage) ?: 0.0 }
    // What, its recommendation task (kept loaded: picked for a small NPU share), and which models are of its kind.
    val wanted = listOfNotNull(
        if (st.keepAsr) Triple("Transcribe (ASR)", "transcribe") { m: ModelInfo -> m.isAsr } else null,
        if (st.keepOcr) Triple("Read text (OCR)", "ocr") { m: ModelInfo -> m.isOcr } else null,
        if (st.keepEmbed) Triple("projects' search", "embed") { m: ModelInfo -> m.isEmbedder } else null,
        if (st.keepRerank) Triple("projects' search order", "rerank") { m: ModelInfo -> m.isReranker } else null,
        if (st.keepTts) Triple("reading aloud", "speechfast") { m: ModelInfo -> m.isSpeech } else null,
        if (st.keepDecide) Triple("Thinking on Auto", "decide") { m: ModelInfo -> m.isDecider } else null,
    )
    // Each slot's model: your choice for the slot, else the recommended one (picked for a small NPU share), else the
    // smallest of its kind, leaving the most room for the chat models. Then the largest of them first (5.8.57, see
    // NpuRoom.largestFirst): loaded last into a nearly full NPU, the mid-sized ones are the ones the Tiiny drops.
    val due = NpuRoom.largestFirst(wanted.mapNotNull { (what, task, kind) ->
        if (models.any { it.running && kind(it) }) null
        else keptModel(task, models.filter { kind(it) && it.id !in _state.value.unavailable }, st.keepPicks)?.let { what to it }
    }) { RealShare.of(it.second.id, it.second.npuUsage) }
    for ((what, m) in due) {
        // Its start just failed for lack of memory, whoever asked for it (5.8.75): not again until a model is
        // unloaded or more memory is free. On 19 Dec Always ready loaded d3-lite 30 s after two such failures
        // from the Models page, and it failed a third time.
        LoadStream.failedStartAt(m.id)?.let { at ->
            if (at > (startFailed[m.id]?.at ?: 0L)) startFailed[m.id] = StartFailed(at, loadedNow, NpuRoom.freeGb(Stats.npuMemNow()))
        } ?: startFailed.remove(m.id)
        startFailed[m.id]?.let { f ->
            if (NpuRoom.retryStart(f.beside, loadedNow, f.freeGb, NpuRoom.freeGb(Stats.npuMemNow()))) { startFailed.remove(m.id); LoadStream.forgetFailedStart(m.id); return@let }
            if (!f.said) {
                f.said = true
                ApiLog.add("Always ready: not loading ${m.name} again now: its start just failed for lack of free NPU memory. It loads once a model is unloaded or more memory is free.", "Models", isProblem = true)
            }
        }
        if (startFailed.containsKey(m.id)) continue
        if ((readyFails[m.id] ?: 0) >= 2) {
            if ((readyRounds[m.id] ?: 0) >= 2) continue // until something changes (above)
            if (now - (readyFailAt[m.id] ?: 0L) < 30 * 60_000L) continue
            readyFails[m.id] = 1 // one more try after 30 minutes
        }
        if ((RealShare.of(m.id, m.npuUsage) ?: 100.0) > free) {
            if (readyNoRoom.add(m.id)) {
                ApiLog.add("Always ready: no room for ${m.name} (${m.npuUsage?.let { "${Math.round(it)}%" } ?: "an unknown share"} of the NPU) beside the loaded models; it loads once there is.", "Models")
            }
            continue
        }
        readyTried = now
        readyLastId = m.id
        readyNoRoom.remove(m.id)
        viewModelScope.launch {
            try {
                // Not while the NAS runs a test: it unloaded the others for clean timing (and puts them back itself).
                val app = getApplication<Application>()
                // Not sure (the NAS didn't answer): not loaded now, asked again next minute. Before, a NAS that
                // didn't answer once let MOSS load into the middle of a speed test.
                val unsure = NasAgent.NasJob.from(org.json.JSONObject().put("id", "?").put("title", "the NAS didn't answer").put("kind", "speed").put("status", "running"))
                val test = withContext(Dispatchers.IO) {
                    if (!NightShift.ready(app)) null else runCatching {
                        NasAgent.jobs(NightShift.connectors(app), log = false)
                            // Any job: it loads its model itself (a review's Arete came, and MOSS went in beside it).
                            .firstOrNull { it.status == "running" }
                    }.getOrElse { unsure }
                }
                if (test?.id == "?") {
                    if (nasUnsureSince == 0L) nasUnsureSince = System.currentTimeMillis()
                } else nasUnsureSince = 0L
                // A NAS that stays away (switched off, say) mustn't stop Always ready for good: after 15 minutes, on.
                val away = test?.id == "?" && System.currentTimeMillis() - nasUnsureSince > NAS_UNSURE_MAX
                if (away && readyNasWait != "away") {
                    ApiLog.add("Always ready: the NAS hasn't answered for 15 minutes; loading again without asking it", "Models")
                    readyNasWait = "away"
                }
                if (test != null && !away) {
                    if (readyNasWait != test.id) ApiLog.add(
                        if (test.id == "?") "Always ready: waiting, the NAS didn't answer (it may be running a test)"
                        else "Always ready: waiting, the NAS is running ${NightShift.inLog(test)}", "Models",
                    )
                    readyNasWait = test.id
                    readyLastId = null // not started: not a failed load
                    return@launch
                }
                if (!away) readyNasWait = ""
                ApiLog.add("Always ready: loading ${m.name} ($what)", "Models")
                withContext(Dispatchers.IO) { api().launch(m.id) }
            } catch (e: Exception) {
                ApiLog.add("Always ready: loading ${m.name} failed: ${e.message}", "Models")
                // The Tiiny wasn't reached, or is locked (5.8.112): nothing started there, so it isn't counted as a
                // load the Tiiny dropped (two of those make the model wait 30 minutes).
                if (e is TiinyException && e.kind in setOf(TiinyException.Kind.UNREACHABLE, TiinyException.Kind.LOCKED, TiinyException.Kind.UNAUTHORIZED) && readyLastId == m.id) readyLastId = null
            }
        }
        return
    }
}

/**
 * Which models are on the NPU, logged each time that changes (also when Tiiny Studio loads or stops one), so the log
 * shows what ran side by side, and an NPU fault can be matched to it.
 */
internal fun MainViewModel.logOccupants(models: List<ModelInfo>) {
    val on = models.filter { it.onNpu }.sortedBy { it.name }
    val text = on.joinToString(" + ") { m ->
        m.name + (m.npuUsage?.let { " ${Math.round(it)}%" } ?: "") + if (m.status == "loading") " (loading)" else ""
    }
    Stats.onNpu = text
    Stats.onNpuBig = on.filter { it.running && (it.npuUsage ?: 0.0) >= FaultMath.MIN_SHARE }.map { it.testKey }
    if (text == lastOccupants) return
    lastOccupants = text
    val total = on.sumOf { it.npuUsage ?: 0.0 }
    ApiLog.add(if (on.isEmpty()) "On the NPU now: no model." else "On the NPU now: $text (together ${Math.round(total)}% of the NPU).", "Models")
    // The memory the Tiiny measures, beside what the models register (5.8.55). In a line of its own a few seconds
    // later (5.8.57), once nothing is loading: read at the moment of the change, the measurement was still the one
    // from before it ("no model … 11.3 GB used", one second after the last unload).
    // Only a figure measured after this change (5.8.80): the last one read stays when nothing reads the Tiiny, and
    // was written here as if it were new. Waited for a while; if none comes, that is said instead of an old figure.
    memNote?.cancel()
    val changedAt = System.currentTimeMillis()
    if (on.none { it.status == "loading" }) memNote = viewModelScope.launch {
        kotlinx.coroutines.delay(MEM_SETTLE_MS)
        val from = changedAt + MEM_SETTLE_MS - 1_000
        var mem = Stats.npuMemSince(from)
        var waited = 0L
        while (mem == null && waited < MEM_WAIT_MS) { kotlinx.coroutines.delay(2_000); waited += 2_000; mem = Stats.npuMemSince(from) }
        // 5.8.101: the figure can be ahead of the model list. 23 Dec 2026, 09:43:11: "with no model loaded: 11.3 GB",
        // and in the same second the list showed Qwen3.5-9B-Turbo loaded, whose 11.3 GB it was. So the list gets a
        // moment to catch up: a change cancels this note, and the newest figure is the one written.
        if (mem != null) { kotlinx.coroutines.delay(MEM_CONFIRM_MS); mem = Stats.npuMemSince(from) ?: mem }
        val with = "NPU memory with " + (if (on.isEmpty()) "no model loaded" else "${count(on.size, "model")} loaded (${Math.round(total)}% registered)")
        val said = NpuRoom.measured(mem)
        if (said != null) ApiLog.add("$with: the Tiiny measures $said used.", "Models")
        else if (Stats.npuMem != null) ApiLog.add("$with: not measured since this change (the app isn't reading the Tiiny's figures now); the last figure is from before it, so it isn't given.", "Models")
    }
    // A nearly full set that is loaded whole: remembered, so a later refusal of the same set can say it worked before.
    if (total >= NpuRoom.NEARLY_FULL && on.all { it.running }) NpuRoom.remember(app, on.map { it.id })
}

/**
 * A load the Tiiny gave up (5.8.41): it accepts the load, shows the model as loading, then drops it without a
 * word (14 Dec: one model six times, each after about 40 s, with room to spare). The app only saw the model
 * vanish and said nothing. Not said for what the app unloaded itself, nor while the NAS runs a job or a speed
 * test runs (they load and unload their own models).
 */
internal fun MainViewModel.noteLoads(models: List<ModelInfo>) {
    val loading = models.filter { it.status == "loading" }.map { it.id }.toSet()
    val now = System.currentTimeMillis()
    // Read at every look, so "a NAS job ran a moment ago" is known when a load it began is gone (see NasNow.recently).
    val nasBusy = NasNow.recently(now)
    // How full the NPU was when each load began (5.8.57): judged at the drop, a model unloaded meanwhile made a
    // full NPU look half empty, and the message said the model "may not run on this Tiiny".
    for (id in loading - loadingBefore) {
        // For fits learnt: the free memory as read at the check before this one, when the load hadn't begun. The
        // reading of now can already hold part of the model. Older than a minute: not known.
        // A job's own load is left to the job (null: neither learnt nor cleared here).
        freeBefore[id] = if (FitsLearnt.byJob(id, now)) null else memSeen?.takeIf { now - it.second <= NpuRoom.MEM_FRESH_MS }?.let { NpuRoom.freeGb(it.first) }
        val beside = models.filter { it.onNpu && it.id != id }
        loadStart[id] = Triple(beside.sumOf { it.npuUsage ?: 0.0 } + (models.firstOrNull { it.id == id }?.npuUsage ?: 0.0), Stats.npuMemNow(), beside.map { it.id })
    }
    // Loaded after all: its window may show again another time.
    droppedShown.removeAll(models.filter { it.running }.map { it.id }.toSet())
    for (id in loadingBefore - loading) {
        val m = models.firstOrNull { it.id == id } ?: continue // deleted meanwhile
        // Fits learnt (5.8.84): a start that worked with as little free memory as one that failed clears that note.
        if (m.running) FitsLearnt.loaded(id, freeBefore[id])
        if (m.running || m.onNpu) continue
        if (AppStops.recent(id, now)) continue
        if (id in swapIds) continue // ↻ Make room is moving it: it reports its own outcome
        if (NpuGate.held || nasBusy) continue
        // Nearly full (5.8.55): said, with the way out. Before, it read as if the model couldn't run on this Tiiny.
        val began = loadStart.remove(id)
        val beside = models.filter { it.onNpu && it.id != id }
        val fill = began?.first ?: (beside.sumOf { it.npuUsage ?: 0.0 } + (m.npuUsage ?: 0.0))
        val mem = began?.second ?: Stats.npuMemNow()
        val before = NpuRoom.loadedBefore(app, (began?.third ?: beside.map { it.id }) + id)
        val reason = LoadStream.reason(id)
        // Fits learnt (5.8.84): a start that failed for lack of memory is kept with the free memory it had.
        if (LoadStream.shortOfMemory(id)) FitsLearnt.failed(id, freeBefore[id])
        val said = NpuRoom.dropped(m.name, fill, mem, before, reason)
        ApiLog.add(said, "Models", isProblem = true)
        // What the Tiiny's own model log says about it (5.8.73), a few seconds later, in the log.
        ModelLogs.afterDrop(DeviceClient(settings.tiinyUrl, settings.apiKey), id, LoadStream.startupOf(id))
        // The window with ↻ Make room (5.8.57): once per model until it has loaded, not at every retry of
        // Always ready. Else the short note, as before.
        if (NpuRoom.nearlyFull(fill, mem) && droppedShown.add(id) && _state.value.dropped == null) {
            val shares = models.filter { it.running && it.npuUsage != null }.associate { it.id to it.npuUsage!! }
            val way = NpuRoom.givesWay(shares, id, settings.helperModel)?.let { w -> models.firstOrNull { it.id == w } }
            _state.update { it.copy(dropped = DroppedLoad(m, said, way, fill, mem, reason)) }
        } else toast(NpuRoom.droppedShort(m.name, fill, mem, reason))
    }
    loadStart.keys.retainAll(loading)
    freeBefore.keys.retainAll(loading)
    memSeen = Stats.npuMemNow(now)?.let { it to now }
    loadingBefore = loading
}

/**
 * Load ahead on the phone (Automatic, when no NAS agent does it): a model usually used in the coming hour is
 * loaded if it fits beside what's loaded; nothing is unloaded for it. Tried once per hour and model.
 */
internal suspend fun MainViewModel.autoLoadAhead() {
    val s = _state.value
    if (s.settings.loadAhead != "auto" || s.device != DeviceState.ONLINE) return
    if (AutoStore(app).connectors().nasReady) return
    if (NpuGate.busy || NpuGate.held || s.working.isNotEmpty()) return
    // One after the other, each waited for (5.8.31), in the one load order (5.8.65): the small ones the largest
    // first, then the main chat model, the helper last.
    Tools.KeepLoaded.ids = keepIds()
    val found = LoadAhead.dueNow(app).mapNotNull { slot ->
        LoadAhead.dismiss(app, slot.model)
        s.models.firstOrNull { it.id == slot.model }
    }.filter { !it.onNpu }.distinctBy { it.id }
    val due = Tools.backOrder(found.map { it.id }, found.mapNotNull { m -> m.npuUsage?.let { m.id to it } }.toMap()).mapNotNull { id -> found.firstOrNull { it.id == id } }
    for (m in due) {
        try {
            val plan = withContext(Dispatchers.IO) { api().plan(m.id) }
            if (plan.unloadRequired) continue
            withContext(Dispatchers.IO) { api().launch(m.id) }
            ApiLog.add("Load ahead: loading ${m.name}, usually used now", "Models")
            if (due.size > 1) withContext(Dispatchers.IO) {
                Tools.waitLoaded(DeviceClient(s.settings.tiinyUrl, s.settings.apiKey), m.id, Progress({ _, _ -> }, { false }))
            }
        } catch (e: Exception) {
            ApiLog.add("Load ahead: ${m.name} not loaded (${e.message})", "Models")
        }
    }
}
