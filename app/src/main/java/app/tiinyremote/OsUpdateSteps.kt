package app.tiinyremote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * The TiinyOS update by three buttons (5.8.145; his choice A of 28 Dec 2026): Download, Install and Restart, each by a
 * tap, with a word asked before Install and before Restart. Nothing here happens by itself.
 *
 * As the tiiny-control-panel's firmware.py does it (0xstian, MIT; read 28 and 29 Dec 2026): an update is two jobs of the
 * Tiiny's upgrade service in a row (POST /api/v2/jobs, type download, then install, with target_version), and the Tiiny
 * then waits for POST /api/v2/device/reboot. This app reaches that service under /upgrade on the Tiiny's usual port.
 * What is proved on a Tiiny (29 Dec 2026, TiinyOS 0.1.64): GET /upgrade/api/v2/device and /upgrade/api/v2/jobs/current
 * answer as that code expects (admission "ready", execution_gate "open", activity "idle", allowed_actions with
 * download, install and reboot; no job: data none). On 1 and 2 Jan 2027 (0.1.64 to 0.1.65) both jobs ran as asked from
 * here; the POST's answer names the job in "job_id". Installed after three minutes, the job waited for the restart, and
 * all that time every route but this service's answered 502, as on a locked Tiiny. This service itself starts only when
 * the data is unlocked (the Tiiny's journal of that day), so its answer behind a 502 tells the two apart ([behind502]).
 * NOT proved: that the restart asked from here is taken (the one of 2 Jan came from a computer, by the same request).
 * Every answer's shape goes into the log (names and states only, AskedOnce.shape).
 */
object OsUpdateSteps {
    const val DEVICE = "/upgrade/api/v2/device"
    const val JOBS = "/upgrade/api/v2/jobs"
    const val CURRENT = "/upgrade/api/v2/jobs/current"
    const val REBOOT = "/upgrade/api/v2/device/reboot"

    /** From this version on a Tiiny installs newer ones itself (Tiiny's word of 22 Dec 2026, as firmware.py has it). */
    const val SELF_UPDATE = "0.1.61"

    internal val ACTIVE = setOf("PENDING", "RUNNING", "PAUSING", "PAUSED", "CANCELING", "AWAITING_REBOOT")
    /** Steps before anything is installed: only there can a job be cancelled. */
    internal val CANCELLABLE = setOf("preparing", "resolving", "downloading", "verifying_resources", "waiting_network")
    internal val PHASES = mapOf(
        "preparing" to "Preparing the update",
        "resolving" to "Working out what to download",
        "downloading" to "Downloading the update",
        "verifying_resources" to "Checking the download",
        "waiting_network" to "Waiting for the network; it carries on by itself",
        "prechecking" to "Checking that the Tiiny is ready",
        "quiescing" to "Getting the Tiiny ready",
        "importing_images" to "Preparing services",
        "installing" to "Installing",
        "activating" to "Preparing to activate the update",
        "awaiting_reboot" to "Installed. Waiting for a restart to finish the update",
        "verifying_boot" to "Waiting for the Tiiny to restart",
        "verifying_service" to "Checking services",
        "confirming_boot" to "Making sure the Tiiny started properly",
        "committing" to "Finishing up",
        "maintaining" to "Maintaining the Tiiny",
        "settling" to "Saving the result",
    )

    /** A job of the upgrade service. [error]: the Tiiny's own words for a failure, cut short. */
    data class Job(val id: String, val type: String, val state: String, val phase: String, val percent: Double?, val target: String, val error: String) {
        val active get() = state in ACTIVE
        val done get() = state == "SUCCEEDED" || state == "SUCCESS"
        val canCancel get() = state in setOf("PENDING", "RUNNING", "PAUSED") && (phase in CANCELLABLE || phase.isEmpty())
        val awaitsRestart get() = state == "AWAITING_REBOOT"
    }

    /** What the Tiiny says of itself. [blocked]: why it can't update now, or blank. */
    data class Device(val blocked: String, val allowed: Set<String>, val pending: Boolean, val restartAsked: Boolean, val idle: Boolean, val current: String) {
        /** Installed and waiting: the Tiiny doesn't restart by itself. */
        val needsRestart get() = pending && "reboot" in allowed && !restartAsked
    }

    private fun data(answer: JSONObject?): JSONObject? = answer?.optJSONObject("data")
    private fun JSONObject.word(k: String): String = optString(k).takeIf { it != "null" }.orEmpty()

    /** The job in an answer of /jobs/current or /jobs/ID; null: none. */
    fun jobOf(answer: JSONObject?): Job? {
        val j = data(answer) ?: return null
        val state = j.word("state").ifEmpty { j.word("status") }.uppercase()
        if (state.isEmpty() && j.word("id").isEmpty() && j.word("job_id").isEmpty()) return null
        val ex = j.optJSONObject("execution")
        val prog = j.optJSONObject("progress")
        val percent = prog?.opt("percent")?.let { (it as? Number)?.toDouble() }?.takeIf { it in 0.0..100.0 }
        val target = j.word("target_version").ifEmpty { j.optJSONObject("target")?.word("version").orEmpty() }.ifEmpty { j.word("version") }
        val error = (j.optJSONObject("error")?.word("message") ?: j.word("error")).replace(Regex("\\s+"), " ").trim().take(200)
        return Job(j.word("id").ifEmpty { j.word("job_id") }, j.word("type").ifEmpty { j.word("kind") }.lowercase(), state, ex?.word("phase").orEmpty().ifEmpty { j.word("phase") }, percent, target, error)
    }

    /** The Tiiny's readiness in an answer of /device; null: no answer to read. */
    fun deviceOf(answer: JSONObject?): Device? {
        val d = data(answer) ?: return null
        val gate = d.optJSONObject("execution_gate")
        val admission = d.optJSONObject("admission")?.word("status").orEmpty()
        val blocked = when {
            gate?.word("status") == "blocked" -> gate.word("reason").replace(Regex("\\s+"), " ").trim().take(200).ifEmpty { "The Tiiny needs attention before it can update." }
            admission.isNotEmpty() && admission != "ready" -> "The Tiiny isn't ready to update right now. Try again in a minute."
            else -> ""
        }
        val allowed = d.optJSONArray("allowed_actions")?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } } }.orEmpty().toSet()
        // As firmware.py reads them: anything but nothing, false, 0 or an empty list or object counts.
        val pend = d.opt("pending_activation")
        val asked = has((pend as? JSONObject)?.opt("reboot_requests"))
        val activity = d.optJSONObject("activity")?.word("status").orEmpty()
        return Device(blocked, allowed, has(pend) || d.optBoolean("reboot_pending"), asked, activity.isEmpty() || activity == "idle", d.optJSONObject("versions")?.word("current").orEmpty())
    }

    private fun has(v: Any?): Boolean = when (v) {
        null, JSONObject.NULL, false -> false
        is Number -> v.toDouble() != 0.0
        is String -> v.isNotEmpty()
        is JSONObject -> v.length() > 0
        is org.json.JSONArray -> v.length() > 0
        else -> true
    }

    /** [version] is older than [than] (0.1.9 before 0.1.61). */
    fun older(version: String, than: String): Boolean = Versions.compare(version, than) < 0

    /** A job in words: its step, and how far it is where the Tiiny says. */
    fun said(j: Job): String {
        val what = when {
            j.state == "FAILED" -> "The update failed" + (if (j.error.isEmpty()) "" else ": " + j.error)
            j.state in setOf("CANCELED", "CANCELLED") -> "The update was cancelled"
            j.state == "CANCELING" -> "Cancelling"
            j.done -> if (j.type == "download") "Downloaded and checked" else "The update is done"
            j.awaitsRestart -> PHASES.getValue("awaiting_reboot")
            else -> PHASES[j.phase] ?: if (j.state == "PENDING") "Starting" else if (j.type == "download") "Downloading the update" else "Updating"
        }
        return what + (if (j.active && !j.awaitsRestart && j.percent != null) " · ${j.percent.toInt()}%" else "")
    }

    private val WORD = Regex("[A-Za-z_]{1,40}")
    private val VERSION = Regex("[\\w.-]{1,24}")

    /** A job for the log: its kind, version, state and step as plain words; the Tiiny's own sentences (an error's text) stay out. */
    fun logged(j: Job): String = (j.type.takeIf { WORD.matches(it) } ?: "job") + " of " + (j.target.takeIf { VERSION.matches(it) } ?: "?") + ": " +
        (j.state.takeIf { WORD.matches(it) } ?: "?") + (j.phase.takeIf { WORD.matches(it) }?.let { ", $it" }.orEmpty()) + (if (j.error.isEmpty()) "" else " (with an error text, shown on the page only)")

    /** What the page shows: one line, and for each button whether it can be tapped ([OK]) or why not. */
    data class View(val line: String, val download: String, val install: String, val restart: String, val cancel: Boolean, val busy: Boolean)

    const val OK = ""   // a button's "reason": none, it can be tapped
    const val NONE = "No newer TiinyOS is offered."
    const val NO_RESTART = "No installed update is waiting for a restart."

    /**
     * [offer]: the version on offer, or null. [downloaded]: the version this app saw downloaded and checked.
     * [nasJob]: a job the NAS runs on the Tiiny now (an install would break it), or null.
     * The three buttons always stand there (5.8.146, his wish of 29 Dec 2026); a button's value is [OK] or the sentence
     * that says why it is greyed.
     */
    fun view(offer: String?, dev: Device?, job: Job?, downloaded: String?, nasJob: String?): View {
        if (dev == null) return "The Tiiny's update service gave no answer.".let { View(it, it, it, it, cancel = false, busy = false) }
        if (job != null && job.active && !job.awaitsRestart) return "An update step is running.".let {
            View(said(job) + (if (job.target.isEmpty()) "" else " (TiinyOS ${job.target})") + ".", it, it, NO_RESTART, cancel = job.canCancel, busy = true)
        }
        if (dev.needsRestart || job?.awaitsRestart == true) return "The installed update waits for its restart.".let {
            View("The update is installed. The Tiiny finishes it when it restarts; it doesn't restart by itself.", it, it,
                // The job itself says it waits for the restart: asked then whatever the list of actions says (5.9.7). If
                // the Tiiny refuses, its reason shows.
                if (job?.awaitsRestart == true || "reboot" in dev.allowed) OK else "The Tiiny doesn't allow a restart right now.", cancel = false, busy = false)
        }
        if (dev.pending && dev.restartAsked) return "The Tiiny is restarting.".let {
            View("The restart to finish the update is asked for: the Tiiny is restarting.", it, it, it, cancel = false, busy = true)
        }
        if (offer == null) return View(if (dev.current.isEmpty()) "Nothing newer is offered." else "TiinyOS ${dev.current} is installed; nothing newer is offered.",
            NONE, NONE, NO_RESTART, cancel = false, busy = false)
        // After the restart the offer may still be the one known from before: the Tiiny has that version now.
        if (dev.current.isNotEmpty() && !older(dev.current, offer)) return View("TiinyOS ${dev.current} is installed: the update is done.", NONE, NONE, NO_RESTART, cancel = false, busy = false)
        val last = job?.takeIf { !it.active && !it.done && it.target == offer }?.let { said(it) + ". " }.orEmpty()
        val why = when {
            dev.blocked.isNotEmpty() -> dev.blocked
            dev.current.isNotEmpty() && older(dev.current, SELF_UPDATE) && !older(offer, SELF_UPDATE) ->
                "TiinyOS ${dev.current} can't install $offer by itself: Tiiny has a guide with an update script for this step (help.tiiny.ai)."
            !dev.allowed.containsAll(setOf("download", "install")) -> "The Tiiny doesn't allow an update right now."
            !dev.idle -> "The Tiiny's update service is busy. Try again in a minute."
            else -> OK
        }
        val have = downloaded == offer
        return View(
            last + if (why != OK) why else if (have) "TiinyOS $offer is downloaded and checked: it can be installed." else "TiinyOS $offer can be downloaded. Nothing is installed by that.",
            download = if (why != OK) why else if (have) "Downloaded already." else OK,
            install = if (why != OK) why else if (!have) "Download it first." else if (nasJob != null) "The NAS is running a job on the Tiiny ($nasJob): let it finish first." else OK,
            restart = NO_RESTART, cancel = false, busy = false,
        )
    }

    /**
     * What a Tiiny that answers 502 is doing, by its update service (5.9.7): null when that one gives no answer, so the
     * Tiiny is locked. On 2 Jan 2027 an install was taken for "locked": eight unlocks for nothing, and "Restart to
     * finish" greyed for as long as the Tiiny waited for that restart.
     */
    internal fun behind502(dev: Device?, job: Job?): Pair<DeviceState, String>? {
        if (dev == null) return null
        val version = job?.target?.takeIf { it.isNotEmpty() }?.let { "TiinyOS $it" } ?: "The new TiinyOS"
        return when {
            job?.awaitsRestart == true || dev.needsRestart ->
                DeviceState.RESTART_DUE to "$version is installed. Its services come back after a restart, and the Tiiny doesn't restart by itself: $FINISH."
            dev.pending && dev.restartAsked -> DeviceState.UPDATING to "The Tiiny restarts to finish the update."
            job != null && job.active && job.type != "download" -> DeviceState.UPDATING to said(job) + (if (job.target.isEmpty()) "" else " (${job.target})") + ". Its services are away meanwhile."
            else -> DeviceState.STARTING to "The Tiiny is unlocked; its services aren't up yet. That usually takes up to 2 minutes."
        }
    }

    /** So long the services may take to come up before "Starting" is taken for locked. */
    const val STARTING_MOST_MS = 5 * 60_000L

    internal fun startingTooLong(since: Long, now: Long): Boolean = since > 0 && now - since > STARTING_MOST_MS

    const val FINISH = "Settings → Tiiny → Restart to finish"

    /** [behind502], asked now; off the main thread. One request when the Tiiny is locked, for its update service is down then. */
    fun behind502(c: DeviceClient): Pair<DeviceState, String>? {
        val dev = runCatching { deviceOf(c.request("GET", DEVICE, null, 8, log = false, quiet = true).takeIf { it.ok }?.json()) }.getOrNull() ?: return null
        val job = lookJob(c)
        return behind502(dev, job)?.also { (state, _) -> if (state == DeviceState.RESTART_DUE) HomeGuard.app?.let { tell(it, job) } }
    }

    private val watching = java.util.concurrent.atomic.AtomicBoolean(false)
    private const val WATCH_MOST_MS = 60 * 60_000L

    /**
     * While TiinyOS installs: asked every 10 seconds with the app in the background too, until it waits for its restart
     * (told by a notification, [tell]), ended otherwise, or an hour has passed (5.9.7). One watch at a time.
     */
    fun watch(ctx: android.content.Context, c: DeviceClient) {
        if (!watching.compareAndSet(false, true)) return
        val app = ctx.applicationContext
        AppScope.launch {
            try {
                Background.set(app, "tiinyos", "The Tiiny installs TiinyOS")
                val until = System.currentTimeMillis() + WATCH_MOST_MS
                while (System.currentTimeMillis() < until) {
                    kotlinx.coroutines.delay(10_000)
                    val (d, j) = withContext(Dispatchers.IO) { look(c) }
                    if (d == null && j == null) continue // no answer now: asked again
                    if (d?.needsRestart == true || j?.awaitsRestart == true) { tell(app, j); break }
                    if (j == null || !j.active) { if (j?.state == "FAILED") Notifier.osStep(app, "TiinyOS wasn't installed", said(j) + "."); break }
                }
            } finally {
                Background.set(app, "tiinyos", null)
                watching.set(false)
            }
        }
    }

    /** "Installed: restart to finish", told once per job, and not while the app is on screen: there the status says it. */
    internal fun tell(ctx: android.content.Context, j: Job?) {
        val mark = j?.id?.ifEmpty { null } ?: "one" // an install asked from here starts anew ([start])
        val p = prefs() ?: return
        if (Background.visible || p.getString("restart_told", "") == mark) return
        p.edit().putString("restart_told", mark).apply()
        Notifier.osStep(ctx, "TiinyOS is installed: restart to finish", "The Tiiny waits for a restart, and its services are away until then. $FINISH.")
    }

    private fun prefs() = HomeGuard.app?.getSharedPreferences("tiiny_os_update", android.content.Context.MODE_PRIVATE)

    /**
     * What the buttons work on: the [offer], else a version [downloaded] and checked that is newer than the installed
     * one (5.9.1: after the download of 0.1.65 the card said "nothing newer is offered", and Install stayed grey).
     */
    fun target(offer: String?, downloaded: String?, current: String): String? =
        offer ?: downloaded?.takeIf { it.isNotBlank() && current.isNotEmpty() && older(current, it) }

    /** The Install question, for the version the step installs (5.9.4: for one no longer offered it read "Install TiinyOS ?"). */
    fun installAsk(version: String?): String = if (version.isNullOrBlank()) "Install the downloaded TiinyOS?" else "Install TiinyOS $version?"

    /** The version this app saw downloaded and checked on the Tiiny; null: none. */
    fun downloaded(): String? = prefs()?.getString("downloaded", null)

    /** The job this app started last (its id), to ask about once it is no longer the current one. */
    private fun lastJob(): String = prefs()?.getString("job", "").orEmpty()

    private fun shape(r: Reply): String = "HTTP ${r.code}" + (runCatching { AskedOnce.shape(r.json()).take(1200) }.getOrNull()?.takeIf { r.text.trim().startsWith("{") }?.let { ": $it" } ?: "")

    /** A finished job is noted: a download that ended well makes Install possible. */
    internal fun note(j: Job?) {
        if (j == null || j.active) return
        if (j.type == "download" && j.done && j.target.isNotEmpty()) prefs()?.edit()?.putString("downloaded", j.target)?.apply()
    }

    /** The Tiiny's readiness and its job (the current one, else the one this app started last). Off the main thread. */
    fun look(c: DeviceClient): Pair<Device?, Job?> {
        val dev = runCatching { deviceOf(c.request("GET", DEVICE, null, 8, log = false, quiet = true).takeIf { it.ok }?.json()) }.getOrNull()
        return dev to lookJob(c)
    }

    private fun lookJob(c: DeviceClient): Job? {
        var job = runCatching { jobOf(c.request("GET", CURRENT, null, 8, log = false, quiet = true).takeIf { it.ok }?.json()) }.getOrNull()
        val mine = lastJob()
        if (job == null && Regex("[\\w.:-]{1,80}").matches(mine))
            job = runCatching { jobOf(c.request("GET", "$JOBS/${c.quote(mine)}", null, 8, log = false, quiet = true).takeIf { it.ok }?.json()) }.getOrNull()
        note(job)
        return job
    }

    /** Download or install [version]: by a tap only. The words for the page; throws with the Tiiny's reason when it says no. */
    fun start(c: DeviceClient, kind: String, version: String): String {
        require(kind == "download" || kind == "install")
        val r = c.request("POST", JOBS, JSONObject().put("type", kind).put("target_version", version), 30, log = false, quiet = true)
        ApiLog.add("TiinyOS update: $kind of $version asked by you, POST $JOBS -> " + shape(r), "Device", isProblem = !r.ok)
        if (!r.ok) throw MediaException(r.error().replace(Regex("\\s+"), " ").take(200).ifEmpty { "HTTP ${r.code}" })
        val id = runCatching { jobOf(r.json()) }.getOrNull()?.id.orEmpty()
            .ifEmpty { runCatching { jobOf(c.request("GET", CURRENT, null, 8, log = false, quiet = true).json())?.takeIf { it.type == kind }?.id }.getOrNull().orEmpty() }
        if (id.isEmpty()) throw MediaException("the Tiiny didn't start the $kind")
        prefs()?.edit()?.putString("job", id)?.remove("restart_told")?.apply()
        return if (kind == "download") "The download of TiinyOS $version has started" else "The install of TiinyOS $version has started"
    }

    /** Stops the job [id] while it is still downloading. */
    fun cancel(c: DeviceClient, id: String) {
        val r = c.request("POST", "$JOBS/${c.quote(id)}/cancel", null, 20, log = false, quiet = true)
        ApiLog.add("TiinyOS update: cancel asked by you, POST $JOBS/…/cancel -> " + shape(r), "Device", isProblem = !r.ok)
        if (!r.ok) throw MediaException(r.error().replace(Regex("\\s+"), " ").take(200).ifEmpty { "HTTP ${r.code}" })
    }

    /** The one restart that activates an installed update. */
    fun restart(c: DeviceClient) {
        val r = c.request("POST", REBOOT, null, 20, log = false, quiet = true)
        ApiLog.add("TiinyOS update: restart to finish it asked by you, POST $REBOOT -> " + shape(r), "Device", isProblem = !r.ok)
        if (!r.ok) throw MediaException(r.error().replace(Regex("\\s+"), " ").take(200).ifEmpty { "HTTP ${r.code}" })
    }
}
