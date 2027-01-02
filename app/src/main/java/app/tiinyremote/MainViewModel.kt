package app.tiinyremote

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class MainViewModel(app: Application) : AndroidViewModel(app) {
    internal val store = Store(app)
    internal val _state = MutableStateFlow(UiState(store.load(), unavailable = store.unavailable()))
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var lastAutoUnlock = 0L
    /** Automatic unlocks that failed in a row: each one doubles the wait (up to 15 min), so a wrong password doesn't retry forever. */
    internal var autoUnlockFails = 0
    internal var lastVpnSwitch = 0L
    /** After you switch the VPN yourself, automatic switching pauses for 10 minutes. */
    internal var vpnPausedUntil = 0L
    internal val app get() = getApplication<Application>()

    internal val settings get() = _state.value.settings

    /** The chat models loaded when the helper was unloaded by hand (auto-load waits until they change); null: none. */
    internal var helperPausedFor: Set<String>?
        get() = HelperPause.pausedFor
        set(v) { HelperPause.pausedFor = v }

    /** The chat model the helper didn't fit beside, said once. */
    @Volatile internal var helperNoRoomFor: String? = null

    /** The chat models the helper was last loaded beside by itself: tried once for them. */
    @Volatile internal var helperTriedFor: Set<String>? = null

    /** Loads [model] by itself (the helper beside [main]): only if it fits; never a swap offer nobody asked for. */
    internal fun autoLoad(model: ModelInfo, main: ModelInfo) {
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
    internal fun api() = TiinyApi(settings.tiinyUrl, settings.apiKey)

    // ---------- live device stats (NPU, CPU/RAM, storage, and power/temperature from the :9109 dashboard) ----------

    internal val _stats = MutableStateFlow<DeviceStats?>(null) // internal: the layout check shows sample figures
    val stats: StateFlow<DeviceStats?> = _stats.asStateFlow()

    @Volatile
    private var statsOpen = false

    /** The stats panel is open: read every 3 s instead of every 5 s. */
    fun statsPanel(open: Boolean) {
        statsOpen = open
        if (open) viewModelScope.launch { readStats() }
    }

    private suspend fun readStats() {
        val s = _state.value
        if (s.device != DeviceState.ONLINE || !s.settings.tiinyConfigured) {
            _stats.value = null // no old numbers while the Tiiny is away
            return
        }
        _stats.value = withContext(Dispatchers.IO) {
            val st = Stats.read(s.settings)
            // The Tiiny itself doesn't hand out its temperatures; the NAS agent (2.1+) reads them, once set up.
            val t = if (st.temps.isEmpty()) NasTempsCache.get(busy = (st.npuUtil ?: 0.0) >= 10) { AutoStore(app).connectors() } else null
            if (t != null && t.state == "ready" && t.temps.isNotEmpty())
                st.copy(temps = t.temps, npuTempC = st.npuTempC ?: t.temps.first().second)
            else st
        }
        HeatAlert.check(app, _stats.value?.npuTempC)
        // 🔔 The NPU's load above or below its mark (5.8.67): read here, so only while the app is open.
        if (Background.visible) Alerts.check(app, _stats.value?.npuUtil)
    }

    /** Runs while the app is on screen, beside pollLoop. */
    suspend fun statsLoop() {
        var last = 0L
        val loopStart = System.currentTimeMillis()
        // A change in the NPU's fault on the live feed is read at once, not at the next round.
        val kick = java.util.concurrent.atomic.AtomicBoolean(false)
        NpuFeed.onChange = { kick.set(true) }
        // A model loaded, unloaded or loading on the live models channel: the Tiiny is checked at once (at most every
        // 2 s, however many messages come: a chatty or hostile device can't start checks without end).
        val modelsKick = java.util.concurrent.atomic.AtomicBoolean(false)
        var modelsCheckedAt = 0L
        NpuFeed.models.onChange = { modelsKick.set(true) }
        try {
            while (true) {
                val s = _state.value
                if (s.device == DeviceState.LOCKED) OsSeen.askAgain()
                if (s.device == DeviceState.ONLINE && s.settings.tiinyConfigured) {
                    if (OsSeen.due()) withContext(Dispatchers.IO) { runCatching { OsSeen.ask(DeviceClient(s.settings.tiinyUrl, s.settings.apiKey)) } }
                    val base = TiinyApi.normalize(s.settings.tiinyUrl)
                    NpuFeed.keep(base, s.settings.apiKey)
                    // The WebSocket look waits half a minute (5.8.21): the start needs only the models and the status.
                    if (System.currentTimeMillis() - loopStart > 30_000) WsProbe.once(app, base, s.settings.apiKey)
                    // The Tiiny's own model log (5.8.73): twice a day at most, the loads that failed or were pushed out.
                    if (System.currentTimeMillis() - loopStart > 60_000) ModelLogs.review(app, base, s.settings.apiKey)
                }
                if (modelsKick.get() && System.currentTimeMillis() - modelsCheckedAt >= 2_000) {
                    modelsKick.set(false)
                    modelsCheckedAt = System.currentTimeMillis()
                    // A slow Tiiny doesn't hold up the live channels; and kicks don't pile up behind a check under way.
                    // The helper is looked at right then too (5.8.29), not at the next routine check up to a minute later.
                    if (!refreshing.isLocked) viewModelScope.launch { refresh(); autoHelper() }
                }
                // The live numbers: every 3 s with the details open, 5 s otherwise, 15 s on battery saver.
                val every = if (statsOpen) 3_000L else if (Pace.saver(app)) 15_000L else 5_000L
                if (kick.getAndSet(false) || System.currentTimeMillis() - last >= every) {
                    readStats()
                    last = System.currentTimeMillis()
                }
                delay(1_000)
            }
        } finally {
            NpuFeed.onChange = null
            NpuFeed.models.onChange = null
            NpuFeed.stop()
        }
    }

    /** Runs while the app is on screen (see MainActivity): checks the Tiiny every 15 s, every 5 s while something changes. */
    suspend fun pollLoop() {
        while (true) {
            refresh()
            Tools.KeepLoaded.ids = keepIds()
            autoHelper()
            val s = _state.value
            val fast = s.device == DeviceState.LOCKED || s.unlocking || s.working.isNotEmpty() || s.vpn.switching ||
                s.models.any { it.status == "loading" }
            // With the live models channel open, a change is checked the moment it happens (refreshNow): once a minute is enough.
            val live = s.settings.tiinyConfigured && NpuFeed.models.live(TiinyApi.normalize(s.settings.tiinyUrl))
            // Not reached for 2 minutes: every 30 s (the VPN or the Tiiny may take a while); battery saver: 3 times slower.
            val away = s.device == DeviceState.UNREACHABLE && System.currentTimeMillis() - lastSeen() > 120_000
            // Away longer (switched off, say): every 2 minutes after 10 minutes (5.8.21), no wasted battery or log lines.
            val longAway = away && System.currentTimeMillis() - lastSeen() > 10 * 60_000
            val base = if (live) 60_000L else if (longAway) 120_000L else if (away) 30_000L else 15_000L
            delay(if (fast) 5_000L else if (Pace.saver(app)) base * 3 else base)
        }
    }

    fun refreshNow() {
        if (!refreshing.isLocked) viewModelScope.launch { refresh() }
    }

    /** When the Tiiny last answered the routine check. */
    @Volatile private var lastOnline = 0L
    /** Since when the Tiiny wasn't reached when it never was (polling slows down then too, 5.8.22). */
    private val since = System.currentTimeMillis()
    private fun lastSeen() = if (lastOnline > 0) lastOnline else since

    /** One check at a time (5.8.22): a slow one ending after a newer one can't turn ONLINE back to UNREACHABLE. */
    private val refreshing = kotlinx.coroutines.sync.Mutex()

    internal suspend fun refresh() = refreshing.withLock { refreshOnce() }

    private suspend fun refreshOnce() {
        updateVpnStatus()
        val st = settings
        if (!st.tiinyConfigured) {
            _state.update {
                it.copy(
                    device = DeviceState.NOT_CONFIGURED,
                    deviceMessage = "Enter the Tiiny's address and API key in Settings.",
                )
            }
            return
        }
        try {
            val cat = withContext(Dispatchers.IO) { api().catalog() }
            // A model that is running after all (loaded from TiinyOS, say) is no longer marked unavailable.
            val nowRunning = cat.models.filter { it.running }.map { it.id }.toSet()
            if (_state.value.unavailable.any { it in nowRunning }) setUnavailable(_state.value.unavailable - nowRunning)
            logOccupants(cat.models)
            noteLoads(cat.models)
            keepReady(cat.models)
            // The status widget and the VPN tile: what the app sees now.
            StatusWidget.push(app, true, cat.models.filter { it.running && it.isChat }.joinToString(", ") { it.name },
                Math.round(RealShare.taken(cat.models)).toInt(), loaded = cat.models.count { it.running })
            lastOnline = System.currentTimeMillis()
            _state.update {
                it.copy(
                    device = DeviceState.ONLINE,
                    deviceMessage = "",
                    models = withAliases(cat.models),
                )
            }
            // Away from home, the VPN that reaches the Tiiny is WireGuard: learn its address if it isn't known yet.
            // WireGuard's address is learnt only when the app switches it on or off itself (5.8.22): another VPN that
            // happened to reach the Tiiny's address was taken for it before, and a tunnel counts for unlocking.
            // Home is learnt here (5.8.28): the Tiiny answered with your key accepted and listed its models, with the
            // app on screen. Unlocking by itself later needs this, the NAS agent's proof, or WireGuard.
            if (Background.visible && cat.models.isNotEmpty()) withContext(Dispatchers.IO) { runCatching { Vpn.rememberHome(app, st.tiinyUrl, st.tiinyUrlAlt) } }
            if (Background.visible) autoVpn(reachable = true) // switching opens WireGuard: only with the app on screen
            connectedNote()
            backToPreferred(st)
        } catch (e: TiinyException) {
            // Busy (connected, slow to answer, during a NAS test say): still online for up to 2 minutes, the models as
            // they were; not a reason to switch the VPN.
            if (e.busy && _state.value.device == DeviceState.ONLINE && System.currentTimeMillis() - lastOnline < 120_000) return
            // Locked or refusing the key is still the Tiiny answering: counted as seen (polling stays brisk).
            if (e.kind != TiinyException.Kind.UNREACHABLE) lastOnline = System.currentTimeMillis()
            val ds = when (e.kind) {
                TiinyException.Kind.LOCKED -> DeviceState.LOCKED
                TiinyException.Kind.UNAUTHORIZED -> DeviceState.UNAUTHORIZED
                TiinyException.Kind.UNREACHABLE -> DeviceState.UNREACHABLE
                TiinyException.Kind.NOT_FOUND, TiinyException.Kind.HTTP -> DeviceState.ERROR
            }
            if (ds == DeviceState.UNREACHABLE && otherAddress(st)) return
            _state.update { it.copy(device = ds, deviceMessage = e.message ?: "") }
            StatusWidget.push(app, false, "", 0, when (ds) {
                DeviceState.LOCKED -> "locked"
                DeviceState.UNAUTHORIZED -> "refused the key"
                DeviceState.UNREACHABLE -> "not reached"
                else -> "answered with an error"
            })
            if (Background.visible) autoVpn(reachable = ds != DeviceState.UNREACHABLE)
            if (ds == DeviceState.LOCKED) maybeAutoUnlock()
            connectedNote()
        }
    }

    internal var otherTried = 0L
    private var preferTried = 0L

    private fun hostOf(url: String): String? = runCatching { java.net.URL(TiinyApi.normalize(url)).host }.getOrNull()

    /** The Tiiny is at [url]: it lists its models, or says "locked" (5.8.31: locked after a power cut is there too). */
    private suspend fun answers(url: String, key: String): Boolean = withContext(Dispatchers.IO) {
        runCatching { TiinyApi(url, key).catalog() }.let { it.isSuccess || (it.exceptionOrNull() as? TiinyException)?.kind == TiinyException.Kind.LOCKED }
    }

    /**
     * The Tiiny didn't answer at its address (5.8.30): if a second one is set and the Tiiny answers there with the same
     * API key, the two change places and everything goes on at the one that works. Then (5.8.44), while a VPN is on and
     * this Wi-Fi holds one of the two addresses, the same over the Wi-Fi itself, past the VPN ([Direct]). Asked at most
     * every 2 minutes (away from home without the VPN nothing answers, and each try waits its 8 seconds); at once
     * again when the VPN or the network changes ([updateVpnStatus]). Unlocking keeps its own rule. True: go on.
     */
    private suspend fun otherAddress(st: AppSettings): Boolean {
        val alt = st.tiinyUrlAlt.trim().takeIf { it.isNotEmpty() && TiinyApi.normalize(it) != TiinyApi.normalize(st.tiinyUrl) }
        // Over the Wi-Fi itself and no answer any more: the usual way is tried again from the next check on.
        hostOf(st.tiinyUrl)?.let { h ->
            if (Direct.uses(h)) {
                Direct.set(h, false)
                ApiLog.add("The Tiiny stopped answering over this Wi-Fi past the VPN: asking the usual way again", "Device")
            }
        }
        val now = System.currentTimeMillis()
        if (now - otherTried < 120_000) return false
        otherTried = now
        if (alt != null && answers(alt, st.apiKey)) {
            if (settings.tiinyUrl != st.tiinyUrl) return false
            ApiLog.add("The Tiiny didn't answer at ${TiinyApi.normalize(st.tiinyUrl)}; it answers at ${TiinyApi.normalize(alt)}, its second address: using that one now (the two changed places in Settings → Tiiny)", "Device")
            saveSettings(settings.copy(tiinyUrl = alt, tiinyUrlAlt = st.tiinyUrl), said = "The Tiiny answers at its second address: using that one")
            return true
        }
        for (u in listOfNotNull(st.tiinyUrl, alt)) {
            val host = hostOf(u) ?: continue
            if (Direct.uses(host) || withContext(Dispatchers.IO) { runCatching { Direct.network(host) }.getOrNull() } == null) continue
            Direct.set(host, true)
            if (answers(u, st.apiKey) && settings.tiinyUrl == st.tiinyUrl) {
                ApiLog.add("The Tiiny didn't answer through the VPN; it answers at ${TiinyApi.normalize(u)} over this Wi-Fi itself: using that now, past the VPN, for as long as the VPN is on here", "Device")
                if (u != st.tiinyUrl) saveSettings(settings.copy(tiinyUrl = u, tiinyUrlAlt = st.tiinyUrl), said = "The Tiiny answers over this Wi-Fi, past the VPN")
                return true
            }
            Direct.set(host, false)
        }
        return false
    }

    /**
     * Back to the preferred address (5.8.44): the app is at the other one and nothing is being made. Asked every
     * 5 minutes; when the preferred one answers, the two change places again.
     */
    private suspend fun backToPreferred(st: AppSettings) {
        val want = st.tiinyPrefer.trim()
        if (want.isEmpty() || st.tiinyUrlAlt.isBlank()) return
        if (TiinyApi.normalize(want) != TiinyApi.normalize(st.tiinyUrlAlt) || _state.value.working.isNotEmpty()) return
        val now = System.currentTimeMillis()
        if (now - preferTried < 300_000) return
        preferTried = now
        if (!answers(st.tiinyUrlAlt, st.apiKey) || settings.tiinyUrl != st.tiinyUrl) return
        ApiLog.add("The Tiiny answers again at ${TiinyApi.normalize(st.tiinyUrlAlt)}, the address you prefer: back to that one (the two changed places in Settings → Tiiny)", "Device")
        saveSettings(settings.copy(tiinyUrl = st.tiinyUrlAlt, tiinyUrlAlt = st.tiinyUrl), said = "Back at the Tiiny's preferred address")
    }

    private var readyTried = 0L
    /** The model Always ready last asked to load: once it's running, the next one follows at once (5.8.22). */
    private var readyLastId: String? = null
    /** After Unload all: Always ready leaves the NPU alone until you load a model, or 10 minutes at most (5.8.22). */
    @Volatile private var readyPausedUntil = 0L
    /**
     * Loads Always ready started that never finished (the model showed "loading", then was gone: 9 Dec, d3-lite was
     * started every 3 minutes for half an hour with the NPU memory nearly full). After 2 in a row it waits 30 minutes,
     * or until something is unloaded.
     */
    private val readyFails = HashMap<String, Int>()
    private val readyFailAt = HashMap<String, Long>()
    /** How often a model went through two failed loads in a row: after the second such round it waits until something changes. */
    private val readyRounds = HashMap<String, Int>()
    /** A start that failed for lack of memory: when, beside which loaded models, with how much free NPU memory. */
    private class StartFailed(val at: Long, val beside: Set<String>, val freeGb: Double?, var said: Boolean = false)
    private val startFailed = HashMap<String, StartFailed>()
    private var readyFailedBeside = emptySet<String>()
    /** The models "no room" was said for: once each, until there's room for it again (not every minute). */
    private val readyNoRoom = HashSet<String>()
    @Volatile private var readyNasWait = ""
    /** Since when the NAS hasn't answered Always ready's check (0: it answers). After [NAS_UNSURE_MAX], loading goes on. */
    @Volatile private var nasUnsureSince = 0L
    private val NAS_UNSURE_MAX = 15 * 60_000L

    /**
     * Settings → Always ready: a speech-to-text and/or OCR model loaded whenever there's room on the NPU, so dictation,
     * Translate and OCR start at once. Never unloads anything for it; one load at a time, at most once a minute, and not
     * while a model is writing or loading.
     */
    private fun keepReady(models: List<ModelInfo>) {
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

    private var lastOccupants: String? = null
    private var memNote: kotlinx.coroutines.Job? = null
    private val MEM_SETTLE_MS = 6_000L
    private val MEM_WAIT_MS = 30_000L
    private val MEM_CONFIRM_MS = 3_000L

    /**
     * Which models are on the NPU, logged each time that changes (also when Tiiny Studio loads or stops one), so the log
     * shows what ran side by side, and an NPU fault can be matched to it.
     */
    private fun logOccupants(models: List<ModelInfo>) {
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

    /** What [id] and the loaded models take beyond what they register (see [RealShare]), for a plan to load [id]. */
    private fun realExtra(id: String, plan: Plan): Double =
        RealShare.extra(id, plan.npuRequired) +
            RealShare.extra(_state.value.models.filter { it.running && it.id != id && it.npuUsage != null }.associate { it.id to it.npuUsage!! })

    private var loadingBefore: Set<String> = emptySet()

    /**
     * A load the Tiiny gave up (5.8.41): it accepts the load, shows the model as loading, then drops it without a
     * word (14 Dec: one model six times, each after about 40 s, with room to spare). The app only saw the model
     * vanish and said nothing. Not said for what the app unloaded itself, nor while the NAS runs a job or a speed
     * test runs (they load and unload their own models).
     */
    private fun noteLoads(models: List<ModelInfo>) {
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

    /** The NPU memory (used, total) as read at the last check, and when. */
    private var memSeen: Pair<Pair<Double, Double>, Long>? = null
    /** id → free NPU memory in GB just before its load began; null when not known. */
    private val freeBefore = HashMap<String, Double?>()
    /** id → (the registered fill with it, the measured memory, the models beside it) when its load began. */
    private val loadStart = HashMap<String, Triple<Double, Pair<Double, Double>?, List<String>>>()
    /** Models whose dropped load has shown its window and that haven't loaded since. */
    private val droppedShown = HashSet<String>()
    /** The two models ↻ Make room is moving right now. */
    @Volatile private var swapIds: Set<String> = emptySet()

    fun dismissDropped() {
        _state.update { it.copy(dropped = null) }
    }

    /**
     * ↻ Make room (5.8.57): the model that gives way is unloaded, the dropped one loaded and waited for, then
     * the first loaded back. What the user did by hand on 17 Dec, eleven times in an afternoon. Nothing loads by itself
     * meanwhile (RoomHold). If the dropped one is dropped again, the other still comes back, and that is said.
     */
    fun makeRoomAndLoad() {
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
    private fun loadedOrDropped(id: String): Boolean {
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

    /** The NPU fault the status bar blinks for, once tapped: it stops blinking (the fault stays in the panel). */
    private val _faultSeen = MutableStateFlow<String?>(null)
    val faultSeen: StateFlow<String?> = _faultSeen.asStateFlow()
    fun sawFault(f: String?) {
        _faultSeen.value = f
    }

    /** Settings → "Stay connected in the background": the silent notification, with the Tiiny's state in it. */
    private fun connectedNote() {
        val s = _state.value
        val label = if (!s.settings.stayConnected) null else when (s.device) {
            DeviceState.ONLINE -> "Connected to the Tiiny · " + s.models.count { it.running }.let { if (it == 0) "no model loaded" else "$it loaded" }
            DeviceState.LOCKED -> "Connected · the Tiiny is locked" + if (s.settings.autoUnlock) ", unlocking" else ""
            else -> "Connected · the Tiiny can't be reached right now"
        }
        Background.set(app, Background.CONNECTED, label)
    }

    private fun maybeAutoUnlock() {
        val s = _state.value
        val now = System.currentTimeMillis()
        // Direct unlocking is one quick request to the Tiiny: retry every 30 s. Through the NAS only, at most
        // every 5 minutes, so a wrong NAS password doesn't hammer it.
        val base = if (s.settings.directConfigured) 30_000L else 5 * 60_000L
        val gap = minOf(base shl minOf(autoUnlockFails, 5), 15 * 60_000L)
        if (s.settings.autoUnlock && canUnlock(s.settings) && !s.unlocking && now - lastAutoUnlock > gap) {
            lastAutoUnlock = now
            // Where it may go is decided in unlockSteps (one rule, said once while held).
            unlock(automatic = true)
        }
    }
    /** The unlock under way: the 15-minute background check waits for it. */
    internal var unlockJob: kotlinx.coroutines.Job? = null
    /** The running unlock is the automatic one (a tap by hand takes its place, 5.8.22). */
    @Volatile internal var unlockAuto = false

    /**
     * Where unlocking may send the login key (5.8.22: one rule for every unlock, the automatic one, the nightly test,
     * Stay connected): on the home network, or through WireGuard once its address is known (another app's VPN, or one not
     * yet told apart, doesn't count). On another Wi-Fi (a hotel, say) a device at the same address could answer "locked"
     * to get the key and the password. Returns (trusted, on the home network: true, false or unknown).
     */
    internal fun unlockPlace(): Pair<Boolean, Boolean?> {
        val s = _state.value
        val home = runCatching { Vpn.onHomeNetwork(getApplication(), s.settings.tiinyUrl, s.settings.tiinyUrlAlt) }.getOrNull()
        return (home == true || unlockTunnel()) to home
    }

    /** WireGuard itself is on: its address learnt, so no other VPN is mistaken for it. */
    internal fun unlockTunnel(): Boolean = _state.value.vpn.let { it.known && it.active && !it.other } &&
        // Not while the Tiiny is reached over the Wi-Fi itself, past the tunnel (5.8.44): then only home counts.
        !Direct.uses(runCatching { java.net.URL(TiinyApi.normalize(_state.value.settings.tiinyUrl)).host }.getOrNull())

    // ---------- models ----------

    fun load(model: ModelInfo, force: Boolean = false) {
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
    private fun keepIds(): Set<String> {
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
    private fun roomFor(targetId: String, plan: Plan): List<ModelInfo> {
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
    fun answerFaultWarn(choice: String) {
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
    fun confirmSwap() {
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

    fun cancelSwap() {
        _state.update { it.copy(swap = null) }
    }

    /**
     * "Wait" in "Not enough NPU room" (5.8.86): the models still loading are waited for (up to 4 minutes in all),
     * then the load is tried again from the start; nothing is unloaded meanwhile.
     */
    fun waitThenLoad() {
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

    private val unloadingAll = java.util.concurrent.atomic.AtomicBoolean(false)

    fun unload(model: ModelInfo, sure: Boolean = false) {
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
    fun answerNasUnload(yes: Boolean) {
        val ask = _state.value.nasUnload ?: return
        _state.update { it.copy(nasUnload = null) }
        if (yes) { if (ask.model != null) unload(ask.model, sure = true) else unloadAll(sure = true) }
    }

    /** The NPU panel's "Unload all": every model off in one go; "Always ready" ones come back after you load one, or in 10 minutes. */
    fun unloadAll(sure: Boolean = false) {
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
    fun interruptAll() {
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
    fun power(restart: Boolean) {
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
    fun retry(model: ModelInfo) {
        setUnavailable(_state.value.unavailable - model.id)
        load(model)
    }

    private fun setUnavailable(ids: Set<String>) {
        store.setUnavailable(ids)
        _state.update { it.copy(unavailable = ids) }
    }

    private fun setWorking(id: String, on: Boolean) {
        _state.update { it.copy(working = if (on) it.working + id else it.working - id) }
    }

    // ---------- unlocking: directly with the Tiiny's password, or through the NAS over SSH ----------

    internal val vpnWords = Regex("VPN|WireGuard|tunnel", RegexOption.IGNORE_CASE)

    internal val vpnPrefs = app.getSharedPreferences("vpn", android.content.Context.MODE_PRIVATE)

    /** WireGuard's own address(es), learnt when it came up at the app's request, or when it's what reaches the Tiiny away from home. */
    internal var wgAddrs: Set<String> = vpnPrefs.getStringSet("wg_addresses", null)?.toSet() ?: emptySet()

    /** Addresses of a VPN that stayed when WireGuard was asked to go off: another app's, until WireGuard's own is known. */
    internal var otherAddrs: Set<String> = vpnPrefs.getStringSet("other_addresses", null)?.toSet() ?: emptySet()

    /** A VPN that once didn't go off when asked: if it happens again, it's taken for another app's. */
    internal var stuckOnce: Set<String>? = null

    /** The network automatic switching last saw, and whether it gave up on it (so it doesn't retry every minute). */
    internal var autoNet: String? = null
    internal var autoGaveUp = false

    /** The watch over a primary VPN just switched on, and the change-over to the secondary (5.8.140, [watchPrimary]). */
    internal var changeJob: kotlinx.coroutines.Job? = null
    /** When the app itself last opened WireGuard to wake it (5.9.5): that takes the app off the screen, which must not end the change-over. */
    internal var wgOpenedAt = 0L

    @Volatile
    internal var watchDownloadsUntil = 0L

    /** Downloads you cancelled: when they leave the list, that's not "downloaded". */
    internal val cancelledDownloads = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /**
     * Models being updated. The Tiiny's /update removes the installed copy first and then downloads the new one, so
     * cancelling an update leaves no copy at all: the Downloads card asks differently for these. Kept across restarts.
     */
    internal val updatePrefs by lazy { getApplication<Application>().getSharedPreferences("model_updates", 0) }
    internal val _updates = MutableStateFlow<Set<String>>(emptySet())
    val updates: StateFlow<Set<String>> = _updates
    internal val queuePrefs by lazy { getApplication<Application>().getSharedPreferences("download_queue", 0) }

    /** Started but not yet in the Tiiny's list (it shows a download a few seconds later): counted as running. */
    internal val justStarted = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** A failed download is tried again once, 5 minutes later (5.8.44): when it is due, and those already tried. */
    internal val retryAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    internal val retried = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    init {
        // Downloads waiting from before (the app was closed, or the Tiiny away): they start once it answers.
        loadQueue()
    }

    init {
        // An NPU fault seen in the status: remembered with the models on the NPU then (Activity → NPU faults).
        val app = getApplication<Application>()
        Stats.faultSeen = { at, models -> FaultLog.record(app, at, models, NasTempsCache.hottest()) }
    }

    init {
        // Load ahead (Automatic) checks once a minute; the plan goes to the NAS agent now and then (it learns daily).
        viewModelScope.launch {
            var pushed = 0L
            while (true) {
                delay(60_000)
                autoLoadAhead()
                if (settings.loadAhead == "auto" && System.currentTimeMillis() - pushed > 6 * 3_600_000L) {
                    pushed = System.currentTimeMillis()
                    pushToNas()
                }
            }
        }
    }

    init {
        // "Stay connected": while the app is away, the Tiiny is still checked every minute (status, auto-unlock).
        viewModelScope.launch {
            // Started with no screen (Android started the app again, or the 15-minute check): said, and checked at once.
            delay(3_000)
            if (!Background.visible && settings.stayConnected) {
                ApiLog.add("Stay connected: checks running with no screen open (the app was started in the background)", "Device")
                refresh()
            }
            connectedNote()
            var tick = 0
            while (true) {
                delay(60_000)
                tick++
                // With the screen off, every 5 minutes is enough; on battery saver every 15 (5.8.21). A locked Tiiny is
                // still unlocked within a minute.
                val locked = _state.value.device == DeviceState.LOCKED
                // Not reached for 10 minutes or more (switched off, say): every 5 minutes at most (5.8.21).
                val gone = _state.value.device == DeviceState.UNREACHABLE && System.currentTimeMillis() - lastSeen() > 10 * 60_000
                val every = if (locked) 1 else if (Pace.saver(app)) 15 else if (gone || !Pace.screenOn(app)) 5 else 1
                if (!Background.visible && settings.stayConnected && tick % every == 0) refresh()
                // 🌡 Heat alert while the app is away: the temperatures every 5 minutes.
                // Not when the NAS agent tells the alerts (5.8.67): it reads the heat itself, also with the app closed.
                // The agent is asked first (5.8.76): one that doesn't answer for 3 minutes no longer tells them, and the phone does.
                if (!Background.visible && settings.stayConnected && tick % 5 == 0 && HeatAlert.on(app)) {
                    withContext(Dispatchers.IO) { runCatching { Alerts.askAgent(app) } }
                    if (!Alerts.agentTells(app)) readStats()
                }
            }
        }
    }

    init {
        // 🔔 Whether the NAS agent tells the alerts is learnt once after the start (until then the phone tells them).
        // While the app has work on the Tiiny, the NAS agent is told so every 20 s (only when it watches the NPU's
        // load and "also for my own work" is off): its alerts leave that work alone.
        viewModelScope.launch {
            while (true) {
                delay(20_000)
                runCatching { Alerts.learnAgent(app) }
                runCatching { Alerts.sayMine(app) }
            }
        }
    }

    init {
        // With "Keep working in the background" on, downloads are still followed while the app is away (the loop
        // below runs only while it's on screen), so the finish is noticed and notified.
        viewModelScope.launch {
            while (true) {
                delay(15_000)
                val s = _state.value
                if (!Background.visible && s.settings.keepRunning && (s.downloads.any { !it.paused && !it.failed } || s.queued.isNotEmpty() || retryAt.isNotEmpty())) readDownloads()
            }
        }
    }

    private val aliasPrefs = app.getSharedPreferences("model_names", android.content.Context.MODE_PRIVATE)

    private fun withAliases(list: List<ModelInfo>): List<ModelInfo> = list.map { m ->
        val full = m.fullName.ifBlank { m.name }
        aliasPrefs.getString(m.id, null)?.takeIf { it.isNotBlank() }?.let { m.copy(name = it, fullName = full) } ?: m.copy(fullName = full)
    }

    /** Gives a model a shorter name in this app; blank goes back to the Tiiny's name. */
    fun renameModel(id: String, name: String) {
        aliasPrefs.edit().apply { if (name.isBlank()) remove(id) else putString(id, name.trim().take(60)) }.apply()
        _state.update { st ->
            st.copy(models = withAliases(st.models.map { it.copy(name = it.fullName.ifBlank { it.name }) }))
        }
    }

    /** Display settings apply at once, without re-checking the Tiiny. */
    fun setDisplay(s: AppSettings) {
        val old = settings
        store.save(s)
        _state.update { it.copy(settings = s) }
        // The night shift's hours and load ahead are the NAS agent's to act on: it gets them at once.
        if (s.nightShift != old.nightShift || s.nightFrom != old.nightFrom || s.nightTo != old.nightTo || s.loadAhead != old.loadAhead ||
            // What a NAS job unloads last: the helper while on, the decision model kept ready.
            s.helperOn != old.helperOn || s.helperModel != old.helperModel || s.keepDecide != old.keepDecide || s.decisionModel != old.decisionModel
        ) pushToNas()
    }

    /** Sends the NAS agent the current setup (when it's set up); a failure is only logged. */
    fun pushToNas() {
        if (!AutoStore(app).connectors().nasReady) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                NasAgent.push(app)
            } catch (e: Exception) {
                ApiLog.add("Couldn't update the NAS agent: ${e.message}", "Automate")
            }
        }
    }

    /**
     * Load ahead on the phone (Automatic, when no NAS agent does it): a model usually used in the coming hour is
     * loaded if it fits beside what's loaded; nothing is unloaded for it. Tried once per hour and model.
     */
    private suspend fun autoLoadAhead() {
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

    /**
     * The sidebar's ⏻: unloads [unload] (if any), stops the background service and its notification, then [done]
     * closes the app. Stay connected keeps its setting, so it's back the next time the app is opened.
     */
    fun quitApp(unload: List<ModelInfo>, done: () -> Unit) {
        viewModelScope.launch {
            for (m in unload) {
                try {
                    withContext(Dispatchers.IO) { api().stop(m.id) }
                    ApiLog.add("Unloaded ${m.name} before closing the app", "Models")
                } catch (e: Exception) {
                    ApiLog.add("Couldn't unload ${m.name} before closing: ${e.message}", "Models")
                }
            }
            Background.stopAll(app)
            // Closed on purpose: Stay connected doesn't start the app again by itself until it's next opened (5.8.22).
            StayConnected.quit(app)
            done()
        }
    }

    /** Settings → "Stay connected in the background": saved, and the notification shown or removed at once. */
    fun setStayConnected(on: Boolean) {
        setDisplay(settings.copy(stayConnected = on))
        connectedNote()
        StayConnected.schedule(app)
    }


    /** Stay connected's fallback check (5.8.22): with no screen open, the status read now (and unlocked if locked). */
    suspend fun backgroundCheck() {
        if (Background.visible) return
        // The start itself is logged once by the checks' own loop (init): not twice.
        refresh()
        // An unlock it started: waited for (up to 3 minutes), so Android doesn't end the app in the middle of it.
        kotlinx.coroutines.withTimeoutOrNull(180_000) { unlockJob?.join() }
        connectedNote()
    }

    fun saveSettings(s: AppSettings, said: String? = "Saved") {
        store.save(s)
        // The NAS agent works with the Tiiny's address and key: it gets the new ones (when it's set up).
        if (AutoStore(app).connectors().nasReady) viewModelScope.launch(Dispatchers.IO) {
            try {
                NasAgent.push(app)
            } catch (e: Exception) {
                ApiLog.add("Couldn't update the NAS agent: ${e.message}", "Automate")
            }
        }
        // Only a new address or key makes the Tiiny's state unknown again; other settings keep "Online" as it is.
        val old = _state.value.settings
        // Another tunnel has another address: the learnt one would make the new tunnel "another VPN".
        if (s.wgTunnel.trim() != old.wgTunnel.trim()) forgetWireGuard("the tunnel name changed")
        val reconnect = s.tiinyUrl != old.tiinyUrl || s.apiKey != old.apiKey
        // A new address is another place until shown otherwise. The Tiiny's two addresses changing places isn't one.
        val exchanged = old.tiinyUrlAlt.isNotBlank() && TiinyApi.normalize(s.tiinyUrl) == TiinyApi.normalize(old.tiinyUrlAlt)
        if (TiinyApi.normalize(s.tiinyUrl) != TiinyApi.normalize(old.tiinyUrl) && !exchanged) Vpn.forgetHome(getApplication())
        _state.update { if (reconnect) it.copy(settings = s, device = DeviceState.CHECKING, deviceMessage = "") else it.copy(settings = s) }
        lastAutoUnlock = 0L
        autoUnlockFails = 0
        vpnPausedUntil = 0L
        said?.let { toast(it) }
        refreshNow()
    }

    fun forgetTiinyLogin() {
        store.setAuthKey(null)
        toast("Saved Tiiny login key forgotten. The next unlock logs in with the password again.")
    }

    fun forgetHostKey() {
        store.clearHostKeys()
        toast("Saved NAS key forgotten. The next connection saves the new one.")
    }

    internal fun toast(msg: String) {
        _state.update { it.copy(toast = msg) }
    }

    fun toastShown() {
        _state.update { it.copy(toast = null) }
    }

}

/** The models Always ready couldn't load and is waiting with (Settings → Always ready says so on their row). */
object ReadyWaiting {
    val ids = kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(emptySet())
}
