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
