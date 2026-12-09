package app.tiinyremote

import android.content.Context

/**
 * "Load automatically when useful" (Test → Speed test, beside the helper): with a chat model loaded that the speed
 * test found the helper at least 25% faster than (SpeedMath.PAGE_RULE, the same rule as for web pages), the helper
 * is loaded beside it, if it fits without unloading anything; else a note, once. Not while the Tiiny is busy, nor
 * after you unloaded the helper yourself (until other chat models are loaded).
 */
internal fun MainViewModel.autoHelper() {
    val s = _state.value
    val st = s.settings
    if (!st.autoHelper || !st.helperOn || st.helperModel.isBlank() || s.device != DeviceState.ONLINE) return
    if (s.unlocking || s.working.isNotEmpty() || NpuGate.testing || s.models.any { it.status == "loading" }) return
    val helper = s.models.firstOrNull { it.id == st.helperModel && it.isChat } ?: return
    if (helper.running) { helperNoRoomFor = null; return }
    val chats = s.models.filter { it.running && it.isChat && it.id != helper.id }
    if (chats.isEmpty()) return
    helperPausedFor?.let { if (it == chats.map { c -> c.id }.toSet()) return else helperPausedFor = null }
    val prefs = getApplication<android.app.Application>().getSharedPreferences("tiiny_remote_studio", Context.MODE_PRIVATE)
    val h = prefs.getFloat("speed_${helper.id}", 0f)
    // Useful beside one of them: measured, and at least 25% faster.
    val main = chats.firstOrNull { c -> val m = prefs.getFloat("speed_${c.id}", 0f); h > 0f && m > 0f && h >= m * SpeedMath.PAGE_RULE } ?: return
    val used = s.models.filter { it.running }.sumOf { it.npuUsage ?: 0.0 }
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
    // the NAS runs a test, asked again every 5 minutes (not every poll).
    if (helperTriedFor == chats.map { it.id }.toSet()) return
    if (System.currentTimeMillis() < helperNasWaitUntil) return
    helperTriedFor = chats.map { it.id }.toSet()
    helperNoRoomFor = null
    autoLoad(helper, main)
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
    if (!st.autoHelper || !st.helperOn || st.helperModel.isBlank() || st.helperModel == mainId || NpuGate.testing) return null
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
    val used = models.filter { it.running }.sumOf { it.npuUsage ?: 0.0 }
    val need = helper.npuUsage ?: return null
    if (used + need > 100 - NPU_MARGIN) return null
    val loaded = models.filter { it.running && (it.npuUsage ?: 0.0) >= FaultMath.MIN_SHARE }.map { it.testKey }
    if (FaultMath.warn(FaultLog.all(app), helper.testKey, loaded, FaultLog.silenced(app)) != null) return null
    // Never while a test runs on the NAS; not sure: not now either (as when it loads by itself).
    val nasBusy = NightShift.ready(app) &&
        runCatching { NasAgent.jobs(NightShift.connectors(app), log = false).any { it.status == "running" } }.getOrDefault(true)
    if (nasBusy) return null
    status("Loading the helper ${helper.name} first, then the answer…")
    ApiLog.add("Helper: loading ${helper.name} before the answer starts (beside ${main.name}: a load while it writes may upset the NPU)", "Models")
    return try {
        Tools.launch(c, helper.id, Progress({ _, _ -> }, { false }), wait = true)
        helper.id
    } catch (e: Exception) {
        ApiLog.add("Helper: couldn't load ${helper.name} first (${e.message}); the answer starts without it", "Models")
        null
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
    if (NpuGate.testing) return false
    val models = runCatching { TiinyApi(st.tiinyUrl, st.apiKey).catalog().models }.getOrNull() ?: return false
    val now = models.firstOrNull { it.id == model.id } ?: return false
    if (now.running) return true
    if (models.any { it.status == "loading" }) return false
    val used = models.filter { it.running }.sumOf { it.npuUsage ?: 0.0 }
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
