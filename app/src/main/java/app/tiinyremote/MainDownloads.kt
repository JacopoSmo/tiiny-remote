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


// MainViewModel: the Model Store, downloads, updates and deleting.

fun MainViewModel.loadStore() {
    if (_state.value.storeLoading) return
    _state.update { it.copy(storeLoading = true, storeError = null) }
    viewModelScope.launch {
        try {
            val list = withContext(Dispatchers.IO) { api().store() }
            _state.update { it.copy(store = list.sortedBy { m -> m.name.lowercase() }) }
            RealShare.fromStore(list) // the Store's newer shares are reckoned with (5.8.86)
            readDownloads()
        } catch (e: Exception) {
            _state.update { it.copy(storeError = e.message ?: "The Model Store didn't answer.") }
        } finally {
            _state.update { it.copy(storeLoading = false) }
        }
    }
}

/** Changed in one step (an update starting on one thread, finished ones leaving on another, at once). */
internal fun MainViewModel.setUpdates(change: (Set<String>) -> Set<String>) {
    val ids = _updates.updateAndGet(change)
    updatePrefs.edit().putStringSet("ids", ids).apply()
}

// ---------- the download queue: at most MAX_DOWNLOADS at a time, the rest wait their turn ----------

internal fun MainViewModel.saveQueue(q: List<QueuedDownload>) {
    _state.update { it.copy(queued = q) }
    queuePrefs.edit().putString("queue", org.json.JSONArray(q.map { org.json.JSONObject().put("id", it.id).put("name", it.name).put("update", it.update) }).toString()).apply()
}

internal fun MainViewModel.loadQueue() {
    val q = runCatching {
        org.json.JSONArray(queuePrefs.getString("queue", "[]") ?: "[]").let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }.map { QueuedDownload(it.getString("id"), it.optString("name"), it.optBoolean("update")) }
        }
    }.getOrDefault(emptyList())
    _state.update { it.copy(queued = q) }
}

/** Downloads running on the Tiiny now (not paused, not stopped by an error), and those just started. */
internal fun MainViewModel.running(): Int {
    val now = System.currentTimeMillis()
    justStarted.entries.removeIf { now - it.value > 60_000 }
    val listed = _state.value.downloads.filter { !it.paused && !it.failed }.map { it.id }.toSet()
    return listed.size + justStarted.keys.count { it !in listed }
}

/** Starts [q] if fewer than [MAX_DOWNLOADS] run, else puts it in the queue (once). */
internal fun MainViewModel.startOrQueue(q: QueuedDownload) {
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

internal fun MainViewModel.start(q: QueuedDownload) {
    justStarted[q.id] = System.currentTimeMillis()
    // Refused (no room, the Tiiny away): its place is free again at once, not after a minute.
    // A request that only timed out may well have been taken (5.8.28): then it keeps its place for the minute a new
    // one gets, and an update stays marked as one, so nothing else starts on top of it.
    val failed = { e: Exception ->
        if (!Regex("(?i)timed? ?out").containsMatchIn(e.message ?: "")) {
            justStarted.remove(q.id)
            if (q.update) setUpdates { it - q.id }
        }
    }
    if (q.update) setUpdates { it + q.id }
    if (q.update) modelAction("Update", q.id, "Updating ${q.name} on the Tiiny…", failed) { this.update(q.id) }
    else modelAction("Download", q.id, "Downloading ${q.name} on the Tiiny…", failed) { this.download(q.id) }
}

/** The next ones in line, while there's room. */
internal fun MainViewModel.pumpQueue() {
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
fun MainViewModel.unqueue(id: String) = saveQueue(_state.value.queued.filterNot { it.id == id })

internal suspend fun MainViewModel.readDownloads() {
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
    retryFailed(now)
    pumpQueue()
    val active = now.count { !it.paused && !it.failed }
    Background.set(getApplication(), "downloads", if (active > 0) "Downloading ${if (active == 1) "a model" else "$active models"}" else null)
    val gone = before - now.map { it.id }.toSet()
    if (_updates.value.isEmpty()) _updates.value = updatePrefs.getStringSet("ids", null)?.toSet() ?: emptySet()
    if (gone.isNotEmpty() && _updates.value.any { it in gone }) setUpdates { it - gone }
    // A mark for one the Tiiny never listed (its request was lost) goes once the minute for a new one is over.
    val listed = now.map { it.id }.toSet()
    if (_updates.value.any { it !in listed && !justStarted.containsKey(it) }) setUpdates { ids -> ids.filter { it in listed || justStarted.containsKey(it) }.toSet() }
    if (gone.isNotEmpty()) {
        refresh()
        // Gone from the list means finished only if it's now installed: a cancelled download is gone too.
        val installed = _state.value.models.map { it.id }.toSet()
        val finished = gone.filter { id -> val cancelled = cancelledDownloads.remove(id); id in installed && !cancelled }
        if (finished.isEmpty()) return
        val names = finished.map { id -> _state.value.store?.firstOrNull { it.id == id }?.name ?: id.substringAfterLast('/') }
        // A new chat model: the quick check gives a first impression in a minute or two (Tests → Quality test → Tasks: Quick check).
        val chat = finished.filter { id -> _state.value.models.firstOrNull { it.id == id }?.isChat == true }
        toast("Downloaded: ${names.joinToString(", ")}" + if (chat.isNotEmpty()) ". First impression: Tests → Quality test → Tasks: Quick check" else "")
        Notifier.done(getApplication(), "Download finished", names.joinToString(", "))
        ApiLog.add("Download finished: ${finished.joinToString(", ")}", "Models")
    }
}

/**
 * A download the Tiiny stopped with an error is tried again once, 5 minutes later (5.8.44: its Wi-Fi dropping for a
 * moment left a 40 GB download waiting for a tap). Fails again: it stays failed, with Try again as before. Not when
 * it can't fit in the room left. Runs wherever the downloads are read: with the app open, or kept working in the
 * background.
 */
internal fun MainViewModel.retryFailed(now: List<Download>) {
    val t = System.currentTimeMillis()
    val failed = now.filter { it.failed }
    val ids = now.map { it.id }.toSet()
    // Running again (you tapped Try again) or gone: nothing is due any more; gone for good may fail and retry anew.
    retryAt.keys.filter { id -> failed.none { it.id == id } }.forEach { retryAt.remove(it) }
    retried.filter { it !in ids }.forEach { retried.remove(it) }
    for (d in failed) {
        if (d.id in retried || d.id in cancelledDownloads) continue
        val due = retryAt[d.id]
        if (due == null) {
            val size = _state.value.store?.firstOrNull { it.id == d.id }?.sizeBytes ?: 0L
            if (DownloadRoom.fit(size, Stats.freeGb) == DownloadRoom.Fit.TOO_BIG) {
                retried += d.id
                ApiLog.add("Download of ${d.name} failed and isn't tried again by itself: it is bigger than the room left on the Tiiny", "Models")
                continue
            }
            retryAt[d.id] = t + RETRY_AFTER_MS
            ApiLog.add("Download of ${d.name} failed: tried again once by itself in 5 minutes", "Models")
        } else if (t >= due) {
            retryAt.remove(d.id)
            retried += d.id
            ApiLog.add("Download of ${d.name}: trying again (the one try by itself; if it fails again it stays failed, with Try again)", "Models")
            resumeDownload(d)
        }
    }
}

internal const val RETRY_AFTER_MS = 5 * 60_000L

internal fun MainViewModel.modelAction(what: String, id: String, done: String, failed: (Exception) -> Unit = {}, block: TiinyApi.() -> Unit) {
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
            failed(e)
        }
    }
}

fun MainViewModel.download(id: String, name: String) {
    cancelledDownloads.remove(id)
    startOrQueue(QueuedDownload(id, name, update = false))
}

fun MainViewModel.updateModel(m: ModelInfo) {
    cancelledDownloads.remove(m.id)
    startOrQueue(QueuedDownload(m.id, m.name, update = true))
}

fun MainViewModel.pauseDownload(d: Download) = modelAction("Pause download", d.id, "Paused ${d.name}") { this.pauseDownload(d.id) }

fun MainViewModel.resumeDownload(d: Download) {
    cancelledDownloads.remove(d.id)
    // Resuming counts like a new download: it waits its turn if MAX_DOWNLOADS already run.
    startOrQueue(QueuedDownload(d.id, d.name, update = false))
}

fun MainViewModel.cancelDownload(d: Download) {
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

fun MainViewModel.deleteModel(m: ModelInfo) {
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
fun MainViewModel.reinstall(m: ModelInfo) {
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

/** Runs beside the polling: follows downloads every 5 s while there are any (or just after one was started). */
suspend fun MainViewModel.downloadLoop() {
    while (true) {
        val s = _state.value
        if (s.device == DeviceState.ONLINE && (s.downloads.isNotEmpty() || s.queued.isNotEmpty() || System.currentTimeMillis() < watchDownloadsUntil)) readDownloads()
        delay(5_000)
    }
}

// ---------- your own names for models (this app only) ----------
