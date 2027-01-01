package app.tiinyremote
import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import app.tiinyremote.StudioViewModel.Undo
import app.tiinyremote.StudioViewModel.ToChat
import app.tiinyremote.StudioViewModel.ChatSpeed

// StudioViewModel: the recommendations, reviewed by the Tiiny's own AI.

fun StudioViewModel.stopReview() { recStop = true }

/** The NPU shares of the models on the Tiiny, as it reports them (for the review's budget). */
/**
 * The decision model for the project search's check (5.8.116): loaded, the switch on (Tests → Decision test), and its
 * newest result passed the project-search set. Null: the passages go as found.
 */
internal fun StudioViewModel.passageDecider(models: List<ModelInfo>): ModelInfo? {
    if (!Store(getApplication()).load().passageCheck) return null
    val d = models.firstOrNull { it.isDecider && it.running } ?: return null
    val newest = tests.decisionHistory.value.filter { it.id == d.id }.maxByOrNull { it.at }
    return d.takeIf { PassageCheck.whyNot(newest) == null }
}

/** The decision model for "Web and files only when needed" (5.8.116): loaded, the switch on, the web-and-files set passed. */
internal fun StudioViewModel.routeDecider(models: List<ModelInfo>): ModelInfo? {
    if (!Store(getApplication()).load().routeCheck) return null
    val d = models.firstOrNull { it.isDecider && it.running } ?: return null
    val newest = tests.decisionHistory.value.filter { it.id == d.id }.maxByOrNull { it.at }
    return d.takeIf { RouteCheck.whyNot(newest) == null }
}

internal fun StudioViewModel.shares(models: List<ModelInfo>): Map<String, Double> =
    models.mapNotNull { m -> m.npuUsage?.let { m.id to it } }.toMap()

/** What Always ready keeps besides the recommended picks: the decision model (with Thinking on Auto), when on. */
internal fun StudioViewModel.alsoKept(models: List<ModelInfo>): List<String> =
    Store(getApplication()).load().let { st ->
        if (!st.keepDecide) emptyList() else listOfNotNull(keptModel("decide", models.filter { it.isDecider }, st.keepPicks)?.id)
    }

/** The models measured on this Tiiny (speed or quality), by their short names: looked up on the web first. */
internal fun StudioViewModel.measuredNames(): Set<String> =
    (tests.speedHistory.value.flatMap { listOf(it.big, it.small) } + forReview(tests.qualityHistory.value).map { it.model }).toSet()

/**
 * The results the review is told of ([Measured.summary] leaves the Truth test's out): only those make a model
 * "measured" for it and a test "newer" than it (5.8.165: a Truth result did both, though the review never sees it).
 */
internal fun forReview(quality: List<QualityRecord>): List<QualityRecord> = quality.filter { !QualityMath.isTruth(it.set) }

/**
 * The Store reviewed by the most capable chat model on the Tiiny (loaded for it, others put back afterwards), in
 * the background: it goes on when you leave the page, and a notice says when it's done.
 */
/** The newest test result's time: the review looks at the functions the tests rank again when one is newer than it. */
internal fun StudioViewModel.newestTest(): Long =
    listOfNotNull(tests.speedHistory.value.maxOfOrNull { it.at }, forReview(tests.qualityHistory.value).maxOfOrNull { it.at }).maxOrNull() ?: 0L

/** "Nothing new since the last review": said instead of a review that would ask nothing. */
internal const val RECS_NOTHING_NEW = "Nothing is new since the last review (no Store model, test result or mark of yours): the picks stand."

fun StudioViewModel.reviewRecommendations(store: List<StoreModel>, models: List<ModelInfo>) {
    if (_recBusy.value != null) return
    // 5.8.115: up to three reviewers, one after the other; what two agree on, with evidence, is proposed to you.
    val ms = Recs.reviewers(models).ifEmpty { _recResult.value = "No chat model on the Tiiny to do the review."; return }
    if (store.isEmpty()) { _recResult.value = "Open the Store first, so the list can be read."; return }
    val scope = Recs.reviewScope(getApplication(), store, newestTest(), Ratings.total(getApplication()))
    if (scope.isEmpty()) { _recResult.value = RECS_NOTHING_NEW; return }
    if (!deviceBusy.compareAndSet(false, true)) { _recResult.value = "Something else is using the Tiiny's models. Try again when it's done."; return }
    _recBusy.value = "Starting…"
    _recResult.value = null
    Recs.nasNote.value = null
    // Kept going with the app in the background ("Keep working in the background").
    Background.set(getApplication(), "recs", "Reviewing the recommended models")
    viewModelScope.launch {
        try {
            val summary = withContext(Dispatchers.IO) {
                val c = client()
                recStop = false
                Recs.beginReview(getApplication(), ms.map { it.name }, store.map { it.id }.toSet(), Ratings.total(getApplication()), scope)
                var last = "" // what the last reviewer's answer came to: with all answers in, that is the review's end
                for ((i, m) in ms.withIndex()) {
                    if (recStop) throw MediaException("Stopped")
                    val who = if (ms.size > 1) "Reviewer ${i + 1} of ${ms.size}, ${m.name}: " else ""
                    val p = Progress(update = { msg, _ -> _recBusy.value = who + msg }, cancelled = { recStop })
                    val unloaded = Tools.makeRoom(c, m.id, p)
                    try {
                        last = Recs.update(getApplication(), c, m, store, p, Measured.summary(tests.speedHistory.value, tests.qualityHistory.value, chatSpeeds.value),
                            measuredNames(), Store(getApplication()).load(), alsoKept(models), shares(models), scope, Ratings.lines(getApplication()))
                    } catch (e: Exception) {
                        // One reviewer that fails costs its vote, not the review (the others' answers stand).
                        if (recStop || e is kotlinx.coroutines.CancellationException) throw e
                        ApiLog.add("Recommendation review: ${m.name} gave no answer (${e.message}); the other reviewers go on", "Models", isProblem = true)
                    } finally {
                        Tools.putBack(c, m.id, unloaded, Progress({ msg, _ -> _recBusy.value = who + msg }, { false }))
                    }
                }
                // A reviewer that failed leaves the review open: settled now with those who answered.
                Recs.settle(getApplication(), force = true).takeIf { it != Recs.NO_REVIEW } ?: last.ifBlank { "No reviewer answered: the recommendations stay as they are." }
            }
            _recResult.value = summary
            Notifier.done(getApplication(), "Recommendations reviewed", summary)
        } catch (e: Exception) {
            // A stopped or failed review leaves no half-answered one behind (it would be settled later by itself).
            Recs.dropReview(getApplication())
            val msg = if (recStop) "Stopped: the recommendations are unchanged." else e.message ?: e.toString()
            ApiLog.add(if (recStop) "Recommendation review stopped" else "Recommendation review failed: $msg", "Models", isProblem = !recStop)
            _recResult.value = msg
            Notifier.done(getApplication(), "Recommendations not updated", msg)
        } finally {
            _recBusy.value = null
            deviceBusy.set(false)
            Background.set(getApplication(), "recs", null)
        }
    }
}

/**
 * The review on the NAS (🌙 Tonight): the rounds are written now, with what's measured so far, and the NAS asks
 * them in the night shift; the answers are read into the recommendations when the job comes back.
 */
fun StudioViewModel.reviewRecommendationsTonight(store: List<StoreModel>, models: List<ModelInfo>) {
    val ms = Recs.reviewers(models).ifEmpty { _recResult.value = "No chat model on the Tiiny to do the review."; return }
    if (store.isEmpty()) { _recResult.value = "Open the Store first, so the list can be read."; return }
    val scope = Recs.reviewScope(getApplication(), store, newestTest(), Ratings.total(getApplication()))
    if (scope.isEmpty()) { _recResult.value = RECS_NOTHING_NEW; return }
    viewModelScope.launch {
        _recResult.value = try {
            withContext(Dispatchers.IO) {
                val rs = Recs.rounds(store, Measured.summary(tests.speedHistory.value, tests.qualityHistory.value, chatSpeeds.value), measuredNames(), alsoKept(models), shares(models),
                    scope, Ratings.lines(getApplication()))
                // One job per reviewer (5.8.115); each answer is that reviewer's vote, and the changes are proposed when all are back.
                Recs.beginReview(getApplication(), ms.map { it.name }, store.map { it.id }.toSet(), Ratings.total(getApplication()), scope)
                for (m in ms) {
                    val job = NightShift.submit(getApplication(), "chat", "night", "$RECS_TITLE · reviewed by ${m.name}", NightShift.recsSpec(m, rs))
                    Recs.sent(getApplication(), job.id, rs, store.map { it.id }.toSet())
                }
                // Shown while it waits; once it runs, the queue's line shows its round, and when it's back, the outcome.
                Recs.nasNote.value = NightShift.queuedText(getApplication(), ms.joinToString(", ") { it.name } + (if (ms.size == 1) " reviews" else " review") + " the recommended models",
                    "", always = "Their changes are put to you when all are done.")
            }
            null
        } catch (e: Exception) {
            "Couldn't queue the review on the NAS: ${e.message}"
        }
        syncNas()
    }
}

/** A job's line for ⏳: its task and the start of what it's made from ("Image: Singing cat on a sofa…"). */
internal fun workTitle(task: String, about: String): String {
    val a = about.trim().replace(Regex("\\s+"), " ")
    return if (a.isEmpty()) task else "$task: " + if (a.length > 40) a.take(40).trimEnd() + "…" else a
}

/**
 * Runs a tool in the background; its result lands in the library.
 * [about]: what it's made from (the start of the prompt or text), said when ⏳ is tapped.
 */
fun StudioViewModel.run(tool: String, about: String = "", block: (DeviceClient, ResultStore, Progress, RemoteJob) -> ResultEntry) {
    // A job writes its result on the Tiiny first: under 2 GB free it can fail half-way (as Tiiny Studio checks).
    Stats.freeGb?.let { free ->
        if (free < 2.0) {
            note("The Tiiny has only ${"%.1f".format(java.util.Locale.ENGLISH, free)} GB free; a job needs about 2 GB. Delete a model you don't use (Models) first.")
            return
        }
    }
    if (_job.value?.running == true) {
        note("Something is already running on the Tiiny. Wait for it, or stop it.")
        return
    }
    if (!deviceBusy.compareAndSet(false, true)) {
        note("A chat or a helper is using the Tiiny's models right now. Wait for it to finish.")
        return
    }
    cancelled.set(false)
    val rj = RemoteJob()
    remote = rj
    _job.value = JobUi(tool, true, "Starting…")
    viewModelScope.launch {
        val progress = Progress(
            update = { m, pct ->
                Work.step(if (pct != null) "$m, $pct%" else m)
                _job.update { it?.copy(message = m, percent = pct ?: it.percent) }
            },
            cancelled = { cancelled.get() },
        )
        try {
            // The result is stored right where it's made, so it's kept even if the screen goes away meanwhile.
            val entry = withContext(Dispatchers.IO) {
                // Stop is heard while a request waits out a "busy" answer too (5.8.83).
                Work.job("", workTitle(toolTitle(tool), about), "create") { block(client().also { it.stopCheck = { cancelled.get() } }, store, progress, rj).also { store.add(it) } }
            }
            LoadAhead.note(getApplication(), entry.model, entry.model.substringAfterLast('/'))
            _results.value = store.all()
            _job.value = JobUi(tool, false, "Done", 100, null, entry)
            Notifier.done(getApplication(), "${toolTitle(tool)} is ready", "It's in the Gallery in Tiiny Remote.")
        } catch (e: Throwable) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            // Out of memory (a huge picture or file) ends this job, not the app.
            // Said by what ran out of room (5.8.115): for a 3D model it was the Tiiny's result, not what was sent.
            val msg = if (e is OutOfMemoryError) (if (tool == "mesh") "The phone ran out of memory while taking in the 3D result. Try it with a polygon budget (Simplify) or with Texture on."
                else "Not enough memory on the phone for this. Try a smaller file or size.") else e.message ?: e.toString()
            // A job you stopped isn't a failure, and the log names the tool by its title, not its id (5.8.41).
            ApiLog.add(if (cancelled.get()) "${toolTitle(tool)}: stopped by you" else "${toolTitle(tool)} failed: $msg", "Create")
            // A stop is shown as a stop (5.8.77): the page had it as an error, in red, with "Try again".
            _job.value = if (cancelled.get()) JobUi(tool, false, "Stopped by you.", stopped = true) else JobUi(tool, false, error = msg)
            if (!cancelled.get()) Notifier.done(getApplication(), "${toolTitle(tool)} failed", msg)
        } finally {
            deviceBusy.set(false)
        }
    }
}

fun StudioViewModel.cancel() {
    cancelled.set(true)
    _job.update { it?.copy(message = "Stopping…") }
    // An image under way (5.8.86): its model is unloaded, as only that ends the image on the Tiiny, and loaded again.
    ImageNow.model?.let { model ->
        viewModelScope.launch(Dispatchers.IO) {
            val c = client()
            val name = model.substringAfterLast('/')
            if (runCatching { Tools.stop(c, model) }.getOrDefault(false)) {
                ApiLog.add("■ Stop: $name unloaded, as an image only ends on the Tiiny that way; loading it again", "Create")
                kotlinx.coroutines.delay(2_000)
                runCatching { Tools.launch(c, model, Progress({ _, _ -> }, { false }), wait = false) }
                    .onFailure { ApiLog.add("■ Stop: loading $name again failed (${it.message}); load it in Models", "Create", isProblem = true) }
            } else ApiLog.add("■ Stop: unloading $name to end its image failed; the Tiiny may finish it first", "Create", isProblem = true)
        }
    }
    val cp = remote.cancelPath ?: return
    viewModelScope.launch(Dispatchers.IO) {
        try {
            client().request(cp.first, cp.second, null, 30)
        } catch (e: Exception) {
        }
    }
    if (_job.value?.tool == "video") prefs.edit().remove("pending_video").apply()
}

// ---------- video: survives the app being closed ----------
