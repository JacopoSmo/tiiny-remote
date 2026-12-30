package app.tiinyremote

import android.content.Context

/**
 * "Load automatically when useful" (Tests → Speed test, beside the helper): with a chat model loaded that the speed
 * test found the helper at least 25% faster than (SpeedMath.PAGE_RULE, the same rule as for web pages), the helper
 * is loaded beside it, if it fits without unloading anything; else a note, once. Not while the Tiiny is busy, nor
 * after you unloaded the helper yourself (until other chat models are loaded).
 */
internal fun MainViewModel.autoHelper() {
    val s = _state.value
    val st = s.settings
    if (!st.autoHelper || !st.helperOn || st.helperModel.isBlank() || s.device != DeviceState.ONLINE) return
    if (s.unlocking || s.working.isNotEmpty() || NpuGate.held || s.models.any { it.status == "loading" }) return
    // Not while a job of the app runs (5.8.66): a Translate step that took the helper out for its reading model puts
    // it back itself. On 18 Dec 23:57 and 19 Dec 00:03 this wrote "doesn't fit … not loaded" into the middle of one.
    if (Work.jobRunning()) return
    val helper = s.models.firstOrNull { it.id == st.helperModel && it.isChat } ?: return
    if (helper.running) { helperNoRoomFor = null; return }
    val chats = s.models.filter { it.running && it.isChat && it.id != helper.id }
    if (chats.isEmpty()) return
    helperPausedFor?.let { if (it == chats.map { c -> c.id }.toSet()) return else helperPausedFor = null }
    val prefs = getApplication<android.app.Application>().getSharedPreferences("tiiny_remote_studio", Context.MODE_PRIVATE)
    val h = prefs.getFloat("speed_${helper.id}", 0f)
    // Useful beside one of them: measured, and at least 25% faster.
    val main = chats.firstOrNull { c -> val m = prefs.getFloat("speed_${c.id}", 0f); h > 0f && m > 0f && h >= m * SpeedMath.PAGE_RULE } ?: return
    val used = s.models.filter { it.running }.sumOf { RealShare.of(it.id, it.npuUsage) ?: 0.0 }
    val need = helper.npuUsage ?: return
    if (used + need > 100 - NPU_MARGIN) {
        if (helperNoRoomFor != main.id) {
            helperNoRoomFor = main.id
            ApiLog.add("Helper: ${helper.name} (${Math.round(need)}%) doesn't fit beside ${main.name} (${Math.round(100 - used)}% free): not loaded. Nothing is unloaded for it.", "Models")
        }
        return
    }
    // Not beside a model it has faulted the NPU with: that's asked when you load it yourself.
    val app = getApplication<android.app.Application>()
    val loaded = s.models.filter { it.running && (it.npuUsage ?: 0.0) >= FaultMath.MIN_SHARE }.map { it.testKey }
    if (FaultMath.warn(FaultLog.all(app), helper.testKey, loaded, FaultLog.silenced(app)) != null) return
    // Tried once beside these chat models: a load that fails (or would need a swap) isn't tried every poll. While
    // the NAS runs a test or doesn't answer, asked again after a few minutes (not every poll).
    if (helperTriedFor == chats.map { it.id }.toSet()) return
    if (System.currentTimeMillis() < HelperNas.waitUntil) return
    helperTriedFor = chats.map { it.id }.toSet()
    helperNoRoomFor = null
    autoLoad(helper, main)
}


/**
 * Whether the NAS has the Tiiny for a test right now, asked before the helper loads by itself (a load would spoil the
 * test's times). A NAS that doesn't answer is asked again after 1, 3 and 5 minutes (5.8.31; 3, 5 and 8 before) and then taken as off (5.8.29;
 * before: once after 5 minutes by itself, and never before an answer, so with the NAS not answering the helper only
 * loaded after the first answer). While waiting, and while taken as off, it isn't asked at every answer: each ask
 * that isn't answered costs up to 15 seconds.
 */
internal object HelperNas {
    /** Minutes waited after the first, second and third time in a row the NAS didn't answer. */
    val STEPS = listOf(1, 3, 5)  // 5.8.31 (3, 5, 8 before: 16 minutes without the helper when the NAS was only slow to answer)
    @Volatile private var silent = 0
    /** Not asked again before this time. */
    @Volatile var waitUntil = 0L
        private set
    /** Taken as off (it didn't answer four times in a row): asked again at this time at the earliest. */
    @Volatile private var offUntil = 0L
    @Volatile private var off = false
    /** The line about a test on the NAS is in the log for this test. */
    @Volatile private var testSaid = false
    /** The helper is being loaded by the app right now (before an answer, or beside the main model). */
    val loading = java.util.concurrent.atomic.AtomicBoolean(false)
    /** What the chat shows while the helper waits; null: nothing to wait for. */
    val note = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    /** The minutes to wait after the NAS didn't answer [silentInRow] times in a row; null: taken as off. */
    fun minutesFor(silentInRow: Int): Int? = STEPS.getOrNull(silentInRow - 1)

    /** True: the helper doesn't load now (a test runs on the NAS, or the NAS is being waited for). */
    @Synchronized
    fun holds(app: android.app.Application, now: Long = System.currentTimeMillis()): Boolean {
        if (!NightShift.ready(app)) { clear(); return false }
        if (now < waitUntil) return true
        if (now < offUntil) return false
        val running = runCatching { NasAgent.jobs(NightShift.connectors(app), log = false).any { it.status == "running" } }
        val at = System.currentTimeMillis()
        running.onSuccess {
            val was = silent > 0 || off
            val said = testSaid
            clear()
            if (was) ApiLog.add("Helper: the NAS answers again", "Models")
            if (it) {
                waitUntil = at + 5 * 60_000L
                note.value = "Helper: waiting for the test on the NAS (asked again in 5 minutes)"
                // Said once for a test, not every 5 minutes of it.
                if (!said) ApiLog.add("Helper: waits while the NAS runs a test (asked again every 5 minutes)", "Models")
                testSaid = true
            }
            return it
        }
        // Taken as off and still silent: it stays off, asked again now and then, without a word.
        if (off) {
            offUntil = at + STEPS.last() * 60_000L
            return false
        }
        silent++
        val minutes = minutesFor(silent)
        if (minutes == null) {
            silent = 0
            waitUntil = 0L
            off = true
            offUntil = at + STEPS.last() * 60_000L
            note.value = null
            ApiLog.add("Helper: the NAS didn't answer four times in a row (over ${STEPS.sum()} minutes): taken as off, the helper loads without asking it. Asked again every ${STEPS.last()} minutes.", "Models")
            return false
        }
        waitUntil = at + minutes * 60_000L
        val mins = "${count(minutes, "minute")}"
        note.value = "Helper: waiting for the NAS, which doesn't answer (asked again in $mins)"
        ApiLog.add("Helper: the NAS doesn't answer, so it isn't known whether it runs a test: the helper waits (asked again in $mins; after ${STEPS.joinToString(", ")} minutes it's taken as off)", "Models")
        return true
    }

    private fun clear() { silent = 0; waitUntil = 0L; offUntil = 0L; off = false; testSaid = false; note.value = null }

    /**
     * A job on the NAS was stopped or removed, or its result came in (5.8.31): a wait for "the test on the NAS" ends at
     * once, and the next answer asks the NAS afresh (another test running there is waited for again). Before, the
     * helper sat out the rest of its 5 minutes though the test was gone.
     */
    @Synchronized
    fun jobGone() {
        if (!testSaid) return
        waitUntil = 0L
        testSaid = false
        note.value = null
    }
}

/** The chat models loaded when the helper was unloaded by hand: shared by the Models screen and the chat. */
internal object HelperPause {
    @Volatile var pausedFor: Set<String>? = null
}

/**
 * The helper first, then the answer (5.8.21): when the helper would be loaded by itself beside [mainId] ("Load
 * automatically when useful": measured faster, fits, not unloaded by you), it's loaded before the answer starts, not
 * during it (a load while a model writes may upset the NPU, so it waited up to 5 minutes and then loaded anyway).
 * Waits for the load; anything unclear (the Tiiny or the NAS not answering): the answer just starts. Returns the
 * helper's id when it was loaded here (so this answer can use it already).
 */
internal fun helperFirst(app: android.app.Application, c: DeviceClient, st: AppSettings, mainId: String, status: (String) -> Unit): String? {
    if (!st.autoHelper || !st.helperOn || st.helperModel.isBlank() || st.helperModel == mainId || NpuGate.held) return null
    // Not while a job of the app runs (5.8.157), as the other way it loads by itself ([autoHelper], 5.8.66): a
    // Translate or Create step, or an automation, may have taken the helper out for a model of its own.
    if (Work.jobRunning()) return null
    val models = runCatching { TiinyApi(st.tiinyUrl, st.apiKey).catalog().models }.getOrNull() ?: return null
    val helper = models.firstOrNull { it.id == st.helperModel && it.isChat } ?: return null
    if (helper.running || models.any { it.status == "loading" }) return null
    val main = models.firstOrNull { it.id == mainId && it.running } ?: return null
    val chats = models.filter { it.running && it.isChat && it.id != helper.id }
    if (HelperPause.pausedFor == chats.map { it.id }.toSet()) return null
    val prefs = app.getSharedPreferences("tiiny_remote_studio", Context.MODE_PRIVATE)
    val h = prefs.getFloat("speed_${helper.id}", 0f)
    val m = prefs.getFloat("speed_${main.id}", 0f)
    if (h <= 0f || m <= 0f || h < m * SpeedMath.PAGE_RULE) return null
    val used = models.filter { it.running }.sumOf { RealShare.of(it.id, it.npuUsage) ?: 0.0 }
    val need = helper.npuUsage ?: return null
    if (used + need > 100 - NPU_MARGIN) return null
    val loaded = models.filter { it.running && (it.npuUsage ?: 0.0) >= FaultMath.MIN_SHARE }.map { it.testKey }
    if (FaultMath.warn(FaultLog.all(app), helper.testKey, loaded, FaultLog.silenced(app)) != null) return null
    // Never while a test runs on the NAS; a NAS that doesn't answer is waited for (1, 3, 5 minutes), then taken as off.
    if (HelperNas.holds(app)) {
        HelperNas.note.value?.let { status("$it; the answer starts without it…") }
        return null
    }
    // One load at a time (5.8.30): the other way the helper loads by itself stands back while this one runs. In 5.8.29
    // both started in the same second, and the second wrote "would need another model unloaded" about a helper that
    // was loading fine.
    if (!HelperNas.loading.compareAndSet(false, true)) return null
    status("Loading the helper ${helper.name} first, then the answer…")
    ApiLog.add("Helper: loading ${helper.name} before the answer starts (beside ${main.name}: a load while it writes may upset the NPU)", "Models")
    return try {
        Tools.launch(c, helper.id, Progress({ _, _ -> }, { false }), wait = true)
        helper.id
    } catch (e: Exception) {
        ApiLog.add("Helper: couldn't load ${helper.name} first (${e.message}); the answer starts without it", "Models")
        null
    } finally {
        HelperNas.loading.set(false)
    }
}

/**
 * A supporting model loaded before its task, not during it (5.8.21): d3 before an answer on Auto, the embedding model
 * before a project search, the prompt helper before an image, the cut-out model before a 3D model. Only into free room
 * (nothing is unloaded for it), never while something loads or a test runs; waits for the load. Returns true when the
 * model is loaded now (it was already, or just loaded).
 */
internal fun loadFirst(c: DeviceClient, st: AppSettings, model: ModelInfo?, why: String, status: (String) -> Unit = {}): Boolean {
    if (model == null) return false
    if (model.running) return true
    if (NpuGate.held) return false
    val models = runCatching { TiinyApi(st.tiinyUrl, st.apiKey).catalog().models }.getOrNull() ?: return false
    val now = models.firstOrNull { it.id == model.id } ?: return false
    if (now.running) return true
    if (models.any { it.status == "loading" }) return false
    val used = models.filter { it.running }.sumOf { RealShare.of(it.id, it.npuUsage) ?: 0.0 }
    val need = now.npuUsage ?: return false
    if (used + need > 100 - NPU_MARGIN) {
        ApiLog.add("${now.name} isn't loaded and there's no free room for it, so $why goes without it", "Models")
        return false
    }
    status("Loading ${now.name} first ($why)…")
    ApiLog.add("Loading ${now.name} before $why (a load while a model writes may upset the NPU)", "Models")
    return try {
        Tools.launch(c, now.id, Progress({ _, _ -> }, { false }), wait = true)
        true
    } catch (e: Exception) {
        ApiLog.add("Couldn't load ${now.name} first (${e.message}); $why goes without it", "Models")
        false
    }
}
