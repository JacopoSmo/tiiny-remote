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
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class DeviceState { NOT_CONFIGURED, CHECKING, ONLINE, LOCKED, UNAUTHORIZED, UNREACHABLE, ERROR }

/** A load that needs room: [victims] are the models to unload (chosen by the app; empty: the Tiiny's own suggestion). */
data class PendingSwap(val targetId: String, val targetName: String, val plan: Plan, val victims: List<ModelInfo> = emptyList())

/** [model] would join [other], with which the NPU faulted [count] times (the last at [last]). */
data class FaultWarn(val model: ModelInfo, val other: ModelInfo, val count: Int, val last: Long)

data class UiState(
    val settings: AppSettings,
    val device: DeviceState = DeviceState.CHECKING,
    val deviceMessage: String = "",
    val models: List<ModelInfo> = emptyList(),
    val npuUsed: Double = 0.0,
    /** Models with a load or unload request in flight. */
    val working: Set<String> = emptySet(),
    val swap: PendingSwap? = null,
    /** Loading this model beside one it faulted the NPU with before: asked first (FaultLog). */
    val faultWarn: FaultWarn? = null,
    /** Models the Tiiny lists but refuses to load ("not found"), remembered across app starts. */
    val unavailable: Set<String> = emptySet(),
    val unlocking: Boolean = false,
    val toast: String? = null,
    val vpn: VpnStatus = VpnStatus(),
    /** The Model Store (null until opened), downloads in progress, and what the store tab is busy with. */
    val store: List<StoreModel>? = null,
    val storeError: String? = null,
    val storeLoading: Boolean = false,
    val downloads: List<Download> = emptyList(),
    /** Downloads and updates waiting their turn: the app starts at most [MAX_DOWNLOADS] at a time (5.6.2). */
    val queued: List<QueuedDownload> = emptyList(),
)

/** A download (or an update, which deletes and downloads again) waiting in the app's queue. */
data class QueuedDownload(val id: String, val name: String, val update: Boolean)

/**
 * Downloads the app starts at a time. The Tiiny takes 5; with 8 started at once on 3 Dec it fetched about 20 GB in an
 * hour and then dropped off the network (Firewalla: offline; the NAS: no route to host). Fewer at a time is gentler.
 */
const val MAX_DOWNLOADS = 3

data class VpnStatus(
    val wireguardInstalled: Boolean = false,
    val permitted: Boolean = false,
    /** WireGuard's VPN is on (once its address is known; until then any VPN counts). */
    val active: Boolean = false,
    /** Another app's VPN is on instead (DuckDuckGo's App Tracking Protection, say): left alone. */
    val other: Boolean = false,
    /** WireGuard's address is known, so another VPN isn't mistaken for it. */
    val known: Boolean = false,
    /** True on the home network, false elsewhere, null when the app can't tell. */
    val onHome: Boolean? = null,
    val switching: Boolean = false,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)
    private val _state = MutableStateFlow(UiState(store.load(), unavailable = store.unavailable()))
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var lastAutoUnlock = 0L
    /** Automatic unlocks that failed in a row: each one doubles the wait (up to 15 min), so a wrong password doesn't retry forever. */
    private var autoUnlockFails = 0
    private var lastVpnSwitch = 0L
    /** After you switch the VPN yourself, automatic switching pauses for 10 minutes. */
    private var vpnPausedUntil = 0L
    private val app get() = getApplication<Application>()

    private val settings get() = _state.value.settings
    private fun api() = TiinyApi(settings.tiinyUrl, settings.apiKey)

    // ---------- live device stats (NPU, CPU/RAM, storage, and power/temperature from the :9109 dashboard) ----------

    private val _stats = MutableStateFlow<DeviceStats?>(null)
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
            val t = if (st.temps.isEmpty()) NasTempsCache.get { AutoStore(app).connectors() } else null
            if (t != null && t.state == "ready" && t.temps.isNotEmpty())
                st.copy(temps = t.temps, npuTempC = st.npuTempC ?: t.temps.first().second)
            else st
        }
    }

    /** Runs while the app is on screen, beside pollLoop. */
    suspend fun statsLoop() {
        var last = 0L
        while (true) {
            val every = if (statsOpen) 3_000L else 5_000L
            if (System.currentTimeMillis() - last >= every) {
                readStats()
                last = System.currentTimeMillis()
            }
            delay(1_000)
        }
    }

    /** Runs while the app is on screen (see MainActivity): checks the Tiiny every 15 s, every 5 s while something changes. */
    suspend fun pollLoop() {
        while (true) {
            refresh()
            val s = _state.value
            val fast = s.device == DeviceState.LOCKED || s.unlocking || s.working.isNotEmpty() || s.vpn.switching ||
                s.models.any { it.status == "loading" }
            delay(if (fast) 5_000 else 15_000)
        }
    }

    fun refreshNow() {
        viewModelScope.launch { refresh() }
    }

    /** When the Tiiny last answered the routine check. */
    @Volatile private var lastOnline = 0L

    private suspend fun refresh() {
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
            keepReady(cat.models)
            lastOnline = System.currentTimeMillis()
            _state.update {
                it.copy(
                    device = DeviceState.ONLINE,
                    deviceMessage = "",
                    models = withAliases(cat.models),
                    npuUsed = cat.npuUsed,
                )
            }
            // Away from home, the VPN that reaches the Tiiny is WireGuard: learn its address if it isn't known yet.
            _state.value.vpn.let { v -> if (wgAddrs.isEmpty() && v.onHome == false && v.active) learnWireGuard(Vpn.addresses(app), "as it reaches the Tiiny from away") }
            if (Background.visible) autoVpn(reachable = true) // switching opens WireGuard: only with the app on screen
            connectedNote()
        } catch (e: TiinyException) {
            // Busy (connected, slow to answer, during a NAS test say): still online for up to 2 minutes, the models as
            // they were; not a reason to switch the VPN.
            if (e.busy && _state.value.device == DeviceState.ONLINE && System.currentTimeMillis() - lastOnline < 120_000) return
            val ds = when (e.kind) {
                TiinyException.Kind.LOCKED -> DeviceState.LOCKED
                TiinyException.Kind.UNAUTHORIZED -> DeviceState.UNAUTHORIZED
                TiinyException.Kind.UNREACHABLE -> DeviceState.UNREACHABLE
                TiinyException.Kind.NOT_FOUND, TiinyException.Kind.HTTP -> DeviceState.ERROR
            }
            _state.update { it.copy(device = ds, deviceMessage = e.message ?: "") }
            if (Background.visible) autoVpn(reachable = ds != DeviceState.UNREACHABLE)
            if (ds == DeviceState.LOCKED) maybeAutoUnlock()
            connectedNote()
        }
    }

    private var readyTried = 0L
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
        if (now - readyTried < 60_000 || NpuGate.busy || NpuGate.testing || models.any { it.status == "loading" }) return
        // Not to the last percent: filled to exactly 100%, a load hangs (MOSS was tried every minute beside Arete).
        val free = 100 - NPU_MARGIN - models.filter { it.running }.sumOf { it.npuUsage ?: 0.0 }
        // What, its recommendation task (kept loaded: picked for a small NPU share), and which models are of its kind.
        val wanted = listOfNotNull(
            if (st.keepAsr) Triple("speech-to-text", "transcribe") { m: ModelInfo -> m.isAsr } else null,
            if (st.keepOcr) Triple("OCR", "ocr") { m: ModelInfo -> m.isOcr } else null,
            if (st.keepEmbed) Triple("projects' search", "embed") { m: ModelInfo -> m.isEmbedder } else null,
            if (st.keepRerank) Triple("projects' search order", "rerank") { m: ModelInfo -> m.isReranker } else null,
            if (st.keepTts) Triple("reading aloud", "speechfast") { m: ModelInfo -> m.isSpeech } else null,
            if (st.keepDecide) Triple("Thinking on Auto", "decide") { m: ModelInfo -> m.isDecider } else null,
        )
        for ((what, task, kind) in wanted) {
            if (models.any { it.running && kind(it) }) continue
            // Your choice for the slot, else the recommended one (picked for a small NPU share), else the smallest of its
            // kind, leaving the most room for the chat models.
            val mine = models.filter { kind(it) && it.id !in _state.value.unavailable }
            val m = keptModel(task, mine, st.keepPicks) ?: continue
            if ((m.npuUsage ?: 100.0) > free) {
                if (readyNoRoom.add(m.id)) {
                    ApiLog.add("Always ready: no room for ${m.name} (${m.npuUsage?.let { "${Math.round(it)}%" } ?: "an unknown share"} of the NPU) beside the loaded models; it loads once there is.", "Models")
                }
                continue
            }
            readyTried = now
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
                            else "Always ready: waiting, the NAS is running a job (${test.title})", "Models",
                        )
                        readyNasWait = test.id
                        return@launch
                    }
                    if (!away) readyNasWait = ""
                    ApiLog.add("Always ready: loading ${m.name} ($what)", "Models")
                    withContext(Dispatchers.IO) { api().launch(m.id) }
                } catch (e: Exception) {
                    ApiLog.add("Always ready: loading ${m.name} failed: ${e.message}", "Models")
                }
            }
            return
        }
    }

    private var lastOccupants: String? = null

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
            else -> "Connected · the Tiiny isn't reachable right now"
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
            unlock(automatic = true)
        }
    }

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
        viewModelScope.launch {
            setWorking(model.id, true)
            try {
                val plan = withContext(Dispatchers.IO) { api().plan(model.id) }
                if (plan.unloadRequired) {
                    val room = roomFor(model.id, plan)
                    if (plan.candidateId != null || room.isNotEmpty()) {
                        _state.update { it.copy(swap = PendingSwap(model.id, model.name, plan, room)) }
                        return@launch
                    }
                }
                if (NpuGate.busy) toast("${model.name} loads once the answer being written is finished")
                LoadAhead.note(getApplication(), model.id, model.name)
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
            } finally {
                setWorking(model.id, false)
                refresh()
            }
        }
    }

    /**
     * What to unload so [targetId] fits, from the loaded models' known shares: the smallest single model that frees
     * enough, else the fewest models together (largest first). The Tiiny's own suggestion is just one model, often too
     * small, so it took several questions and unloaded models for nothing. Empty when the shares aren't known.
     */
    private fun roomFor(targetId: String, plan: Plan): List<ModelInfo> {
        val need = (plan.npuRequired ?: return emptyList()) - (plan.npuAvailable ?: return emptyList())
        val loaded = _state.value.models.filter { it.running && it.id != targetId && it.npuUsage != null }
        val ids = Tools.pickRoom(loaded.associate { it.id to it.npuUsage!! }, need)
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
            try {
                withContext(Dispatchers.IO) { for (v in victims) api().stop(v) }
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

    fun unload(model: ModelInfo) {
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
                model.isAsr -> "speech-to-text"
                model.isOcr -> "OCR"
                model.isEmbedder -> "the embedding model"
                model.isSpeech -> "reading aloud"
                model.isDecider -> "the decision model"
                else -> "the reranker"
            }
            toast("Always ready: $what switched off")
        }
        viewModelScope.launch {
            setWorking(model.id, true)
            try {
                withContext(Dispatchers.IO) { api().stop(model.id) }
                // Said in the log too: a NAS test using it then fails, and the log should say why (4 Dec).
                ApiLog.add("${model.name} unloaded by you", "Models")
                toast("${model.name} unloaded")
            } catch (e: TiinyException) {
                ApiLog.add("Unloading ${model.id} failed: ${e.message}")
                toast(e.message ?: "Unloading failed")
            } finally {
                setWorking(model.id, false)
                refresh()
            }
        }
    }

    /** The NPU panel's "Unload all": every model off in one go; "Always ready" ones come back by themselves. */
    fun unloadAll() {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { api().unloadAll() }
                ApiLog.add("All models unloaded (asked from the app)", "Models")
                toast("All models unloaded")
            } catch (e: TiinyException) {
                ApiLog.add("Unloading all failed: ${e.message}", "Models", isProblem = true)
                toast(e.message ?: "Unloading all failed")
            } finally {
                refresh()
            }
        }
    }

    /** ⏳ → Interrupt: ends every task on the Tiiny (a stuck answer, say); the models stay loaded. */
    fun interruptAll() {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { api().interruptAll() }
                ApiLog.add("Everything the Tiiny was working on interrupted (asked from the app)", "Models")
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
                        (if (settings.autoUnlock && canUnlock(settings)) ", then the app unlocks it." else ". Then unlock it (Unlock screen).")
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

    private fun canUnlock(st: AppSettings) = st.directConfigured || st.nasConfigured

    /**
     * Unlocks the Tiiny after a restart: directly with its password when one is saved (the way "tiiny login" does it),
     * otherwise, or if that fails, through the NAS over SSH. Then waits until the Tiiny answers again.
     */
    fun unlock(automatic: Boolean = false) {
        if (_state.value.unlocking) return
        val st = settings
        if (!canUnlock(st)) {
            toast("Enter the Tiiny's password (or the NAS login) in Settings first.")
            return
        }
        viewModelScope.launch {
            try {
                unlockSteps(st, automatic)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                log("Unlock stopped: ${e.message}")
            } finally {
                // Never leave the app stuck in "Unlocking…".
                _state.update { it.copy(unlocking = false) }
            }
        }
    }

    private suspend fun unlockSteps(st: AppSettings, automatic: Boolean) {
        _state.update { it.copy(unlocking = true) }
        if (automatic) log("Tiiny is locked: unlocking automatically…")
        var ok = false

        if (st.directConfigured) {
            log("Unlocking directly with the Tiiny's password…")
            val r = withContext(Dispatchers.IO) {
                runCatching { DirectUnlock(st.tiinyUrl, store, st.tiinyPassword).unlock { line -> log("  $line") } }
            }
            r.onSuccess { ok = true }
            r.onFailure { e ->
                log("Direct unlock failed: ${e.message}")
                if (st.nasConfigured) log("Trying through the NAS instead…")
            }
        }

        if (!ok && st.nasConfigured) {
            log("Connecting to the NAS…")
            val res = withContext(Dispatchers.IO) { SshRunner.run(st, store, st.unlockCommand) }
            if (res.output.isNotBlank()) res.output.lines().filter { it.isNotBlank() }.forEach { log("  $it") }
            when {
                res.output.contains("Password:", ignoreCase = true) && res.error != null ->
                    log(
                        "Unlock through the NAS failed: \"tiiny login\" asked for the Tiiny's password, which it " +
                            "can't be given over this connection. Enter the Tiiny's password in Settings to unlock directly."
                    )
                res.error != null -> log("Unlock through the NAS failed: ${res.error}")
                else -> ok = true
            }
        }

        if (!ok) {
            _state.update { it.copy(unlocking = false) }
            if (automatic) {
                autoUnlockFails++
                if (autoUnlockFails == 3) log("Automatic unlocking keeps failing: it now tries less often (up to every 15 min). Check the password in Settings.")
            } else toast("Unlock failed: see the Activity tab")
            return
        }
        log("Login done. Waiting for the Tiiny's services (usually up to 2 minutes)…")
        val deadline = System.currentTimeMillis() + 4 * 60_000
        var back = false
        while (System.currentTimeMillis() < deadline) {
            delay(5_000)
            refresh()
            if (_state.value.device == DeviceState.ONLINE) {
                back = true
                break
            }
        }
        if (back) autoUnlockFails = 0 else if (automatic) autoUnlockFails++
        log(if (back) "Tiiny is unlocked. Load a model to start chatting." else "The Tiiny still doesn't answer after 4 minutes. Try again, or open TiinyOS on a computer.")
        _state.update { it.copy(unlocking = false) }
        toast(if (back) "Tiiny unlocked" else "Tiiny still locked")
    }

    /** Logs in to the NAS and checks that the Tiiny CLI is there, without unlocking anything. */
    fun testNas() {
        val st = settings
        if (!st.nasConfigured) {
            toast("Enter the NAS address, username and password first.")
            return
        }
        viewModelScope.launch {
            log("Testing the NAS login…")
            val cmd = ". ~/.profile >/dev/null 2>&1; export PATH=\"\$HOME/.local/bin:\$PATH\"; " +
                "echo SSH login OK; command -v tiiny >/dev/null && echo Tiiny CLI found || echo Tiiny CLI NOT found"
            val res = withContext(Dispatchers.IO) { SshRunner.run(st, store, cmd, timeoutSec = 30) }
            if (res.output.isNotBlank()) res.output.lines().filter { it.isNotBlank() }.forEach { log("  $it") }
            res.error?.let { log("Test failed: $it") }
            toast(
                when {
                    res.error != null -> "NAS test failed: see the Activity tab"
                    res.output.contains("NOT found") -> "SSH works, but the Tiiny CLI wasn't found"
                    else -> "NAS login works and the Tiiny CLI is there"
                }
            )
        }
    }

    /** Log → "Tiiny's request statistics": what the Tiiny itself counted, as one log entry. */
    fun logTiinyStats() {
        viewModelScope.launch {
            try {
                val (text, failures) = withContext(Dispatchers.IO) { TiinyInfo.requestStats(settings) }
                ApiLog.add(text, "Device", isProblem = failures)
            } catch (e: Exception) {
                ApiLog.add("Couldn't read the Tiiny's request statistics: ${e.message}", "Device")
            }
        }
    }

    fun clearLog() {
        ApiLog.clear()
    }

    private val vpnWords = Regex("VPN|WireGuard|tunnel", RegexOption.IGNORE_CASE)

    /** Unlock and VPN steps go into the app's one log, under VPN or Unlock. */
    private fun log(line: String) {
        ApiLog.add(line.trim(), if (vpnWords.containsMatchIn(line)) "VPN" else "Unlock")
    }

    // ---------- WireGuard VPN ----------

    private val vpnPrefs = app.getSharedPreferences("vpn", android.content.Context.MODE_PRIVATE)

    /** WireGuard's own address(es), learnt when it came up at the app's request, or when it's what reaches the Tiiny away from home. */
    private var wgAddrs: Set<String> = vpnPrefs.getStringSet("wg_addresses", null)?.toSet() ?: emptySet()

    /** Addresses of a VPN that stayed when WireGuard was asked to go off: another app's, until WireGuard's own is known. */
    private var otherAddrs: Set<String> = vpnPrefs.getStringSet("other_addresses", null)?.toSet() ?: emptySet()

    /** A VPN that once didn't go off when asked: if it happens again, it's taken for another app's. */
    private var stuckOnce: Set<String>? = null

    private fun learnWireGuard(addrs: Set<String>, how: String) {
        if (addrs.isEmpty() || addrs == wgAddrs) return
        wgAddrs = addrs
        otherAddrs = otherAddrs - addrs
        vpnPrefs.edit().putStringSet("wg_addresses", addrs).putStringSet("other_addresses", otherAddrs).apply()
        log("WireGuard recognised by its address (${addrs.joinToString(", ")}), $how: another app's VPN isn't taken for it any more.")
    }

    fun updateVpnStatus() {
        val ctx = app
        val st = settings
        val wg = Vpn.wireGuardOn(ctx, wgAddrs, otherAddrs)
        val status = VpnStatus(
            wireguardInstalled = Vpn.installed(ctx),
            permitted = Vpn.permitted(ctx),
            active = wg,
            other = !wg && Vpn.active(ctx),
            known = wgAddrs.isNotEmpty(),
            onHome = if (st.tiinyUrl.isBlank()) null else Vpn.onHomeNetwork(ctx, st.tiinyUrl),
            switching = _state.value.vpn.switching,
        )
        _state.update { it.copy(vpn = status) }
    }

    /** The one-tap button: switches the tunnel and pauses automatic switching for 10 minutes. */
    fun toggleVpn() {
        val v = _state.value.vpn
        if (v.switching) return // a second tap mid-switch would start a second, crossing switch
        vpnPausedUntil = System.currentTimeMillis() + 10 * 60_000
        switchVpn(!v.active, reason = null)
    }

    /**
     * Automatic VPN (only while the app is open): on when you're away from home (or, if the app can't tell, when the
     * Tiiny can't be reached), off again at home if you chose that. At most one switch a minute.
     */
    private fun autoVpn(reachable: Boolean) {
        val st = settings
        val v = _state.value.vpn
        val now = System.currentTimeMillis()
        if (!st.autoVpn || !st.vpnConfigured || !v.permitted || v.switching) return
        if (now < vpnPausedUntil || now - lastVpnSwitch < 60_000) return
        // "Find on my Wi-Fi" keeps the Wi-Fi busy: a missed answer then doesn't mean you've left home.
        if (Discover.busySince(20_000)) return
        // A new network (home, away, unknown) gives automatic switching a fresh try after it gave up.
        val net = v.onHome.toString()
        if (net != autoNet) {
            autoNet = net
            autoGaveUp = false
        }
        if (autoGaveUp) return
        when {
            v.onHome == true && v.active && st.vpnOffAtHome -> switchVpn(false, "you're on your home network")
            v.onHome == false && !v.active -> switchVpn(true, "you're away from your home network")
            v.onHome == null && !v.active && !reachable -> switchVpn(true, "the Tiiny isn't reachable directly")
        }
    }

    /** The network automatic switching last saw, and whether it gave up on it (so it doesn't retry every minute). */
    private var autoNet: String? = null
    private var autoGaveUp = false

    private fun switchVpn(up: Boolean, reason: String?) {
        val st = settings
        if (!st.vpnConfigured) {
            toast("Enter your WireGuard tunnel's name in Settings first.")
            return
        }
        if (!Vpn.installed(app)) {
            toast("The WireGuard app isn't installed.")
            return
        }
        if (!Vpn.permitted(app)) {
            toast("Allow Tiiny Remote to control WireGuard first (Settings → WireGuard VPN).")
            return
        }
        if (_state.value.vpn.switching) return
        lastVpnSwitch = System.currentTimeMillis()
        viewModelScope.launch {
            _state.update { it.copy(vpn = it.vpn.copy(switching = true)) }
            val what = if (up) "on" else "off"
            log("Switching the VPN $what" + (reason?.let { " because $it" } ?: "") + "…")
            // WireGuard asleep in the background may miss the first command: send it up to three times.
            var done = false
            val before = Vpn.addresses(app)
            for (attempt in 1..3) {
                if (attempt > 1) log("  No reaction from WireGuard yet, asking again ($attempt/3)…")
                Vpn.setTunnel(app, st.wgTunnel, up)
                done = waitForVpn(up, before, seconds = 5)
                if (done) break
            }
            // WireGuard is asleep: wake it by opening it, ask once more, then come back here.
            if (!done) {
                // Seen: a just-woken WireGuard ignored the first request after opening and took the next one. So ask
                // up to three times over about 25 seconds before giving up.
                log("  Opening WireGuard to wake it up, then asking again…")
                Vpn.openApp(app)
                delay(2_000)
                for (again in 1..3) {
                    Vpn.setTunnel(app, st.wgTunnel, up)
                    done = waitForVpn(up, before, seconds = 8)
                    if (done) break
                    if (again < 3) log("  WireGuard is open but hasn't switched yet, asking again…")
                }
                if (reason != null) Vpn.backToApp(app)
            }
            _state.update { it.copy(vpn = it.vpn.copy(switching = false)) }
            updateVpnStatus()
            if (done) {
                // Android runs one VPN at a time: what's up now at WireGuard's request is WireGuard (and what went away was).
                if (up) learnWireGuard(Vpn.addresses(app), "now that it came on")
                else if (wgAddrs.isEmpty() && Vpn.addresses(app).isEmpty()) learnWireGuard(before, "now that it went off")
                log("VPN is $what.")
                if (reason == null) toast("VPN $what")
                refresh()
            } else {
                log(
                    "WireGuard didn't switch the VPN $what. Check that the tunnel name \"${st.wgTunnel}\" matches the " +
                        "WireGuard app exactly and that \"Allow remote control apps\" is on in WireGuard's settings. " +
                        "If it works only sometimes, Android is putting WireGuard to sleep: in Android's settings, " +
                        "set WireGuard's battery use to \"Unrestricted\" (and allow Autostart, if your phone has it)."
                )
                // Asked to go off, and the same VPN is still there: it isn't WireGuard's (another app's VPN, DuckDuckGo's
                // App Tracking Protection, say). Remembered, so it's left alone from now on.
                val still = Vpn.addresses(app)
                // Twice, so a WireGuard that merely slept through it once isn't mistaken for another VPN.
                if (!up && wgAddrs.isEmpty() && still.isNotEmpty() && still == before && stuckOnce != still) stuckOnce = still
                else if (!up && wgAddrs.isEmpty() && still.isNotEmpty() && still == before) {
                    otherAddrs = otherAddrs + still
                    vpnPrefs.edit().putStringSet("other_addresses", otherAddrs).apply()
                    log("The VPN that's on (${still.joinToString(", ")}) didn't go off with WireGuard: it's probably another app's VPN, so it's left alone from now on.")
                    updateVpnStatus()
                }
                if (reason != null) {
                    // Don't keep trying every minute: wait until the network changes, or a tap on the VPN button.
                    autoGaveUp = true
                    log("Automatic VPN switching is paused until your network changes. Tap the VPN button to switch it yourself.")
                }
                toast("VPN didn't switch: see the Activity tab")
            }
        }
    }

    /**
     * Waits for WireGuard to come up or go down. With its address known, that's what's checked; until then, a change
     * of the VPN's addresses from [before] counts (so another app's VPN already on isn't taken for WireGuard coming up).
     */
    private suspend fun waitForVpn(up: Boolean, before: Set<String>, seconds: Int): Boolean {
        for (i in 0 until seconds * 2) {
            delay(500)
            val now = Vpn.addresses(app)
            val ok = if (wgAddrs.isNotEmpty()) Vpn.wireGuardOn(app, wgAddrs, otherAddrs) == up
            else if (up) now.isNotEmpty() && now != before else now.isEmpty() || now != before
            if (ok) return true
        }
        return false
    }

    fun openWireGuard() {
        Vpn.openApp(app)
    }

    fun permissionResult(granted: Boolean) {
        updateVpnStatus()
        toast(if (granted) "Tiiny Remote may now switch WireGuard tunnels" else "Permission not given: VPN control stays off")
    }

    // ---------- Model Store, downloads, updates, deleting ----------

    fun loadStore() {
        if (_state.value.storeLoading) return
        _state.update { it.copy(storeLoading = true, storeError = null) }
        viewModelScope.launch {
            try {
                val list = withContext(Dispatchers.IO) { api().store() }
                _state.update { it.copy(store = list.sortedBy { m -> m.name.lowercase() }) }
                readDownloads()
            } catch (e: Exception) {
                _state.update { it.copy(storeError = e.message ?: "The Model Store didn't answer.") }
            } finally {
                _state.update { it.copy(storeLoading = false) }
            }
        }
    }

    @Volatile
    private var watchDownloadsUntil = 0L

    /** Downloads you cancelled: when they leave the list, that's not "downloaded". */
    private val cancelledDownloads = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /**
     * Models being updated. The Tiiny's /update removes the installed copy first and then downloads the new one, so
     * cancelling an update leaves no copy at all: the Downloads card asks differently for these. Kept across restarts.
     */
    private val updatePrefs by lazy { getApplication<Application>().getSharedPreferences("model_updates", 0) }
    private val _updates = MutableStateFlow<Set<String>>(emptySet())
    val updates: StateFlow<Set<String>> = _updates
    /** Changed in one step (an update starting on one thread, finished ones leaving on another, at once). */
    private fun setUpdates(change: (Set<String>) -> Set<String>) {
        val ids = _updates.updateAndGet(change)
        updatePrefs.edit().putStringSet("ids", ids).apply()
    }

    // ---------- the download queue: at most MAX_DOWNLOADS at a time, the rest wait their turn ----------

    private val queuePrefs by lazy { getApplication<Application>().getSharedPreferences("download_queue", 0) }

    /** Started but not yet in the Tiiny's list (it shows a download a few seconds later): counted as running. */
    private val justStarted = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun saveQueue(q: List<QueuedDownload>) {
        _state.update { it.copy(queued = q) }
        queuePrefs.edit().putString("queue", org.json.JSONArray(q.map { org.json.JSONObject().put("id", it.id).put("name", it.name).put("update", it.update) }).toString()).apply()
    }

    private fun loadQueue() {
        val q = runCatching {
            org.json.JSONArray(queuePrefs.getString("queue", "[]") ?: "[]").let { a ->
                (0 until a.length()).map { a.getJSONObject(it) }.map { QueuedDownload(it.getString("id"), it.optString("name"), it.optBoolean("update")) }
            }
        }.getOrDefault(emptyList())
        _state.update { it.copy(queued = q) }
    }

    /** Downloads running on the Tiiny now (not paused, not stopped by an error), and those just started. */
    private fun running(): Int {
        val now = System.currentTimeMillis()
        justStarted.entries.removeIf { now - it.value > 60_000 }
        val listed = _state.value.downloads.filter { !it.paused && !it.failed }.map { it.id }.toSet()
        return listed.size + justStarted.keys.count { it !in listed }
    }

    /** Starts [q] if fewer than [MAX_DOWNLOADS] run, else puts it in the queue (once). */
    private fun startOrQueue(q: QueuedDownload) {
        val st = _state.value
        if (st.queued.any { it.id == q.id }) { toast("${q.name} is already waiting its turn."); return }
        // A second tap before the Tiiny lists it (a few seconds) mustn't start it twice.
        if (justStarted.containsKey(q.id) || st.downloads.any { it.id == q.id && !it.paused && !it.failed }) { toast("${q.name} is already downloading."); return }
        if (running() < MAX_DOWNLOADS) { start(q); return }
        saveQueue(st.queued + q)
        val n = st.queued.size + 1
        toast("${q.name} waits its turn: $MAX_DOWNLOADS downloads run at a time (number $n in line).")
        ApiLog.add("Download queue: ${q.id} waits (number $n; $MAX_DOWNLOADS run at a time)", "Models")
    }

    private fun start(q: QueuedDownload) {
        justStarted[q.id] = System.currentTimeMillis()
        // Refused (no room, the Tiiny away): its place is free again at once, not after a minute.
        val failed = { justStarted.remove(q.id); Unit }
        if (q.update) modelAction("Update", q.id, "Updating ${q.name} on the Tiiny…", failed) { this.update(q.id); setUpdates { it + q.id } }
        else modelAction("Download", q.id, "Downloading ${q.name} on the Tiiny…", failed) { this.download(q.id) }
    }

    /** The next ones in line, while there's room. */
    private fun pumpQueue() {
        var q = _state.value.queued
        while (q.isNotEmpty() && running() < MAX_DOWNLOADS) {
            val next = q.first()
            q = q.drop(1)
            saveQueue(q)
            ApiLog.add("Download queue: starting ${next.id} (${q.size} still waiting)", "Models")
            start(next)
        }
    }

    /** Takes a download out of the queue (nothing was downloaded for it yet). */
    fun unqueue(id: String) = saveQueue(_state.value.queued.filterNot { it.id == id })

    private suspend fun readDownloads() {
        val now = try {
            withContext(Dispatchers.IO) { api().downloads() }
        } catch (e: Exception) {
            return
        }
        // Read after the fetch (nothing suspends from here to the update): two reads at once see each finish only once.
        val before = _state.value.downloads.map { it.id }.toSet()
        _state.update { it.copy(downloads = now) }
        // Counted from the list once it runs there; a resumed one still listed as paused stays counted as just started.
        now.filter { !it.paused && !it.failed }.forEach { justStarted.remove(it.id) }
        pumpQueue()
        val active = now.count { !it.paused && !it.failed }
        Background.set(getApplication(), "downloads", if (active > 0) "Downloading ${if (active == 1) "a model" else "$active models"}" else null)
        val gone = before - now.map { it.id }.toSet()
        if (_updates.value.isEmpty()) _updates.value = updatePrefs.getStringSet("ids", null)?.toSet() ?: emptySet()
        if (gone.isNotEmpty() && _updates.value.any { it in gone }) setUpdates { it - gone }
        if (gone.isNotEmpty()) {
            refresh()
            // Gone from the list means finished only if it's now installed: a cancelled download is gone too.
            val installed = _state.value.models.map { it.id }.toSet()
            val finished = gone.filter { id -> val cancelled = cancelledDownloads.remove(id); id in installed && !cancelled }
            if (finished.isEmpty()) return
            val names = finished.map { id -> _state.value.store?.firstOrNull { it.id == id }?.name ?: id.substringAfterLast('/') }
            // A new chat model: the quick check gives a first impression in a minute or two (Test → Tasks: Quick check).
            val chat = finished.filter { id -> _state.value.models.firstOrNull { it.id == id }?.isChat == true }
            toast("Downloaded: ${names.joinToString(", ")}" + if (chat.isNotEmpty()) ". First impression: Test → Tasks: Quick check" else "")
            Notifier.done(getApplication(), "Download finished", names.joinToString(", "))
            ApiLog.add("Download finished: ${finished.joinToString(", ")}", "Models")
        }
    }

    private fun modelAction(what: String, id: String, done: String, failed: () -> Unit = {}, block: TiinyApi.() -> Unit) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { api().block() }
                ApiLog.add("$what $id: accepted", "Models")
                toast(done)
                watchDownloadsUntil = System.currentTimeMillis() + 60_000
                readDownloads()
                refresh()
            } catch (e: Exception) {
                ApiLog.add("$what $id failed: ${e.message}", "Models")
                toast("$what failed: ${e.message}")
                failed()
            }
        }
    }

    fun download(id: String, name: String) {
        cancelledDownloads.remove(id)
        startOrQueue(QueuedDownload(id, name, update = false))
    }

    fun updateModel(m: ModelInfo) {
        cancelledDownloads.remove(m.id)
        startOrQueue(QueuedDownload(m.id, m.name, update = true))
    }
    fun pauseDownload(d: Download) = modelAction("Pause download", d.id, "Paused ${d.name}") { this.pauseDownload(d.id) }
    fun resumeDownload(d: Download) {
        cancelledDownloads.remove(d.id)
        // Resuming counts like a new download: it waits its turn if MAX_DOWNLOADS already run.
        startOrQueue(QueuedDownload(d.id, d.name, update = false))
    }

    fun cancelDownload(d: Download) {
        // Cancelling deletes the model on the Tiiny. For a model that's installed (an update being fetched, or a
        // list that got it wrong), that would delete the installed copy too: pause instead and say why.
        val installed = _state.value.models.firstOrNull { it.id == d.id }
        unqueue(d.id) // a paused one waiting to resume mustn't start again
        if (installed != null) {
            toast("${installed.name} is installed: cancelling would delete it. Pausing instead; to remove it, use the bin on its card.")
            ApiLog.add("Cancel refused for ${d.id}: it's installed (status ${installed.status}); paused instead", "Models")
            if (!d.paused) pauseDownload(d)
            return
        }
        cancelledDownloads.add(d.id)
        modelAction("Cancel download", d.id, "Cancelled ${d.name}") { this.delete(d.id) }
    }
    fun deleteModel(m: ModelInfo) {
        if (m.protected) {
            toast("${m.name} can't be deleted: TiinyOS needs it for its file and chat search.")
            return
        }
        modelAction("Delete", m.id, "Deleted ${m.name} from the Tiiny") { this.delete(m.id) }
    }

    /**
     * ⓘ → Reinstall (idea from Tiiny Manager): deletes the model and downloads it again, for one that keeps failing to
     * load. Not while loaded, not for the protected one; the download only starts once the Tiiny lists it as gone.
     */
    fun reinstall(m: ModelInfo) {
        if (m.protected || m.status != "stopped") return
        cancelledDownloads.remove(m.id)
        modelAction("Reinstall", m.id, "Reinstalling ${m.name}: deleted, now downloading again…") {
            this.delete(m.id)
            var gone = false
            for (i in 0 until 30) {
                Thread.sleep(2000)
                if (catalog().models.none { it.id == m.id }) { gone = true; break }
            }
            if (!gone) throw TiinyException(TiinyException.Kind.HTTP, "the Tiiny still lists it after deleting; download it again from the Store")
            this.download(m.id)
        }
    }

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
            while (true) {
                delay(60_000)
                if (!Background.visible && settings.stayConnected) refresh()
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
                if (!Background.visible && s.settings.keepRunning && (s.downloads.any { !it.paused && !it.failed } || s.queued.isNotEmpty())) readDownloads()
            }
        }
    }

    /** Runs beside the polling: follows downloads every 5 s while there are any (or just after one was started). */
    suspend fun downloadLoop() {
        while (true) {
            val s = _state.value
            if (s.device == DeviceState.ONLINE && (s.downloads.isNotEmpty() || s.queued.isNotEmpty() || System.currentTimeMillis() < watchDownloadsUntil)) readDownloads()
            delay(5_000)
        }
    }

    // ---------- your own names for models (this app only) ----------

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
        if (s.nightShift != old.nightShift || s.nightFrom != old.nightFrom || s.nightTo != old.nightTo || s.loadAhead != old.loadAhead) pushToNas()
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
        if (NpuGate.busy || NpuGate.testing || s.working.isNotEmpty()) return
        for (slot in LoadAhead.dueNow(app)) {
            LoadAhead.dismiss(app, slot.model)
            val m = s.models.firstOrNull { it.id == slot.model } ?: continue
            if (m.onNpu) continue
            try {
                val plan = withContext(Dispatchers.IO) { api().plan(m.id) }
                if (plan.unloadRequired) continue
                withContext(Dispatchers.IO) { api().launch(m.id) }
                ApiLog.add("Load ahead: loading ${m.name}, usually used now", "Models")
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
            done()
        }
    }

    /** Settings → "Stay connected in the background": saved, and the notification shown or removed at once. */
    fun setStayConnected(on: Boolean) {
        setDisplay(settings.copy(stayConnected = on))
        connectedNote()
    }

    fun saveSettings(s: AppSettings) {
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
        val reconnect = s.tiinyUrl != old.tiinyUrl || s.apiKey != old.apiKey
        _state.update { if (reconnect) it.copy(settings = s, device = DeviceState.CHECKING, deviceMessage = "") else it.copy(settings = s) }
        lastAutoUnlock = 0L
        autoUnlockFails = 0
        vpnPausedUntil = 0L
        toast("Saved")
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

    private fun toast(msg: String) {
        _state.update { it.copy(toast = msg) }
    }

    fun toastShown() {
        _state.update { it.copy(toast = null) }
    }
}
