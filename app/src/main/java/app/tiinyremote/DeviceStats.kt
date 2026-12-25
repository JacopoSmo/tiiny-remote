package app.tiinyremote

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Live device numbers, read like Tiiny Studio does: the gateway's /api/v1/npu/status (NPU busy, memory, CPU, RAM),
 * /api/v1/sys/status (storage), and the optional on-device dashboard at :9109/api/stats for board power and
 * temperatures (a community add-on, not part of TiinyOS; when it isn't running those stay empty).
 */
data class DeviceStats(
    val npuUtil: Double? = null,
    val npuMemUsedMb: Double? = null,
    val npuMemTotalMb: Double? = null,
    val npuTempC: Double? = null,
    val npuPowerW: Double? = null,
    val cpuPct: Double? = null,
    val memPct: Double? = null,
    /** The Tiiny's RAM in GB: used and total (the total from the device if it says, else its 80 GB). */
    val ramUsedGb: Double? = null,
    val ramTotalGb: Double? = null,
    val diskFreeGb: Double? = null,
    val diskTotalGb: Double? = null,
    /** Every temperature sensor the dashboard reports, hottest first. */
    val temps: List<Pair<String, Double>> = emptyList(),
    /** A fault the NPU reported (e.g. a PCIe transfer timeout), with when it happened, while the Tiiny reports it. */
    val npuIssue: String? = null,
    /** A fault that happened while the app was watching (not an old one still in the status): the status bar blinks for it. */
    val npuFaultNew: String? = null,
    /** [npuIssue] is an earlier fault the Tiiny keeps in its status until it restarts, not one happening now (5.8.86). */
    val npuIssueOld: Boolean = false,
    /** The NPU's state in plain words while it isn't ready ([NpuState], 5.8.110); null: ready, or not said. */
    val npuState: String? = null,
    val gateway: Boolean = false,
    val dashboard: Boolean = false,
    val time: Long = System.currentTimeMillis(),
)

object Stats {
    /** The Tiiny's free storage as last read (GB), or null: jobs need room for their results there. */
    @Volatile
    var freeGb: Double? = null

    /** The NPU's memory as the Tiiny last measured it (used, total; MB), or null: beside the registered shares in the log. */
    @Volatile
    var npuMem: Pair<Double, Double>? = null

    /**
     * When [npuMem] was measured (ms), 0 never (5.8.80). The figure stays when nothing reads the Tiiny (the app in the
     * background, the Tiiny restarting): on 20 Dec the log said "44.1 of 47.9 GB used" for six small models 17 minutes
     * after the two large ones were unloaded, and "30.7 GB with no model loaded" right after a restart.
     */
    @Volatile
    var npuMemAt: Long = 0L

    /** [npuMem] if it was measured at [since] or later, else null. */
    fun npuMemSince(since: Long): Pair<Double, Double>? = NpuRoom.since(npuMem, npuMemAt, since)

    /** [npuMem] if it is no older than a minute: what a decision may lean on. */
    fun npuMemNow(now: Long = System.currentTimeMillis()): Pair<Double, Double>? = npuMemSince(now - NpuRoom.MEM_FRESH_MS)

    /** The models on the NPU as the app last saw them ("A 49% + B 29%"), for the log when a fault happens. */
    @Volatile
    var onNpu: String = ""

    /** The models on the NPU big enough to count for faults (FaultMath.MIN_SHARE), by name. */
    @Volatile
    var onNpuBig: List<String> = emptyList()

    /** Told of each new fault: (when, the models on the NPU then). */
    @Volatile
    var faultSeen: ((Long, List<String>) -> Unit)? = null

    /** A fault seen happening, kept until the NPU restarts cleanly, so the status bar keeps blinking until it's looked at. */
    @Volatile
    private var newFault: String? = null

    /** The last NPU fault logged, so each one is logged once. */
    @Volatile
    private var lastIssue: String? = null

    /** Whether [lastIssue] is an earlier fault, kept in the status (5.8.86). */
    @Volatile
    private var lastIssueOld = false
    private var lastState: String? = null

    /** The status was read without a fault since the app started: a fault that shows up after that is a new one. */
    @Volatile
    private var sawClean = false

    /**
     * Is a fault in the Tiiny's status an earlier one (5.8.86)? Tiiny support, 21 Dec: the status keeps the last
     * recovery's reason until the Tiiny restarts, so the PCIe fault of 16 Dec 13:11 still showed on 21 Dec. New is one
     * that shows up after the status was read clean, or one whose time is under 10 minutes ago. A time in the future
     * (the Tiiny's clock has been 8 hours ahead) says nothing, so then it counts as earlier.
     */
    internal fun faultIsOld(ageMin: Double?, sawCleanBefore: Boolean): Boolean =
        if (sawCleanBefore) false else ageMin == null || ageMin !in 0.0..10.0

    private fun JSONObject.num(k: String): Double? = if (has(k) && !isNull(k)) optDouble(k).takeIf { !it.isNaN() } else null

    @Volatile
    private var logged = false

    /** A size in GB from whichever field the device uses (…_bytes, …_mb, …_gb, or bytes with no suffix). */
    private fun JSONObject.gb(name: String): Double? =
        num("${name}_bytes")?.let { it / 1e9 } ?: num("${name}_mb")?.let { it / 1024 } ?: num("${name}_gb")
            ?: num(name)?.let { if (it > 1e6) it / 1e9 else null }

    @Volatile
    private var ramTotal: Double? = null

    @Volatile
    private var disk: Pair<Long, Pair<Double, Double>?>? = null

    /** The Tiiny the cached values above belong to: another address starts afresh. */
    @Volatile
    private var cachedFor = ""

    /** When the on-device dashboard last didn't answer: it's an optional add-on, so it's only retried once a minute. */
    @Volatile
    private var dashboardMissingAt = 0L
    /** When /api/v1/sys/status last answered 404 (gone in TiinyOS 1.1.0): asked again only after an hour. */
    private var sysMissingAt = 0L

    /** The dashboard answered at least once: then it's asked every time, and a busy moment doesn't hide it for a minute. */
    @Volatile
    private var dashboardSeen = false

    /**
     * The time ("20:37") of an NPU fault the Tiiny reports from the last [minutes] minutes, or null: asked when a chat
     * answer broke off, to tell a fault on the Tiiny from a network problem. Quick (5 s) and silent in the log.
     */
    fun recentFault(c: DeviceClient, minutes: Int = 15): String? = try {
        val r = c.request("GET", "/api/v1/npu/status", null, 5, log = false)
        val npu = if (r.ok) r.json().optJSONObject("npu") else null
        val faulted = npu != null && (npu.optJSONObject("reason") ?: npu.optJSONObject("failure")) != null
        val at = npu?.num("started_at")?.let { (it * 1000).toLong() }
        if (faulted && at != null && System.currentTimeMillis() - at in 0..minutes * 60_000L) {
            java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm", java.util.Locale.ENGLISH))
        } else null
    } catch (e: Exception) {
        null
    }

    /**
     * The mark of the NPU fault the Tiiny reports now (its own start time, by the Tiiny's clock), or null: none, or no
     * answer. A mark that differs from the one seen before is a new fault; the times themselves aren't compared with
     * the phone's clock (the Tiiny's has been hours off). The Tiiny reports a fault only once its NPU is up again.
     * For the Quality test (5.8.44): an answer lost to a fault isn't the model's.
     */
    fun faultMark(c: DeviceClient): Long? = try {
        val r = c.request("GET", "/api/v1/npu/status", null, 5, log = false)
        val npu = if (r.ok) r.json().optJSONObject("npu") else null
        val faulted = npu != null && (npu.optJSONObject("reason") ?: npu.optJSONObject("failure")) != null
        npu?.num("started_at")?.let { (it * 1000).toLong() }?.takeIf { faulted }
    } catch (e: Exception) {
        null
    }

    /**
     * The system's own RAM when nothing reports it: the Tiiny's 80 GB less the NPU's 48 GB (sys/status said 33 GB
     * before TiinyOS 1.1.0 removed it; 80 here showed "14 / 80 GB").
     */
    private const val RAM_GB = 33.0

    fun read(settings: AppSettings): DeviceStats {
        var s = DeviceStats()
        val c = DeviceClient(settings.tiinyUrl, settings.apiKey)
        if (c.base != cachedFor) {
            cachedFor = c.base
            ramTotal = null
            disk = null
            dashboardMissingAt = 0L
            dashboardSeen = false
            sysMissingAt = 0L
        }
        // /api/v1/sys/status is read at most once per round, for the RAM total and the storage.
        var sys: JSONObject? = null
        var sysRead = false
        fun sysStatus(): JSONObject? {
            if (!sysRead) {
                sysRead = true
                if (System.currentTimeMillis() - sysMissingAt < 3_600_000L) return null
                if (Tools.newTiinyOs(c)) return null // removed in TiinyOS service 0.1.60: not asked at all
                sys = try {
                    val r = c.request("GET", "/api/v1/sys/status", null, 5, log = false)
                    if (r.code == 404) sysMissingAt = System.currentTimeMillis()
                    r.takeIf { it.ok }?.json()
                } catch (e: Exception) {
                    null
                }
            }
            return sys
        }
        try {
            // The live feed's last message when it's open (TiinyOS service 0.1.61), else asked now.
            val liveAt = NpuFeed.freshAt(c.base)
            val live = liveAt?.first
            // Quiet, logged here once per answer: while the Tiiny restarts it answers 502 every 5 s, which filled the log.
            val r = if (live == null) c.request("GET", "/api/v1/npu/status", null, 5, log = false, quiet = true) else null
            if (r != null && !r.ok && LogKeep.changed("npu_status_err", r.code, "GET /api/v1/npu/status -> HTTP "))
                ApiLog.add("GET /api/v1/npu/status -> HTTP ${r.code}: ${r.text.take(300)}", "Device")
            if (live != null || r!!.ok) {
                LogKeep.forget("npu_status_err") // a later outage with the same code is a new one (5.8.28)
                val o = live ?: r!!.json()
                if (!logged) {
                    logged = true
                    // Once, and again only when the NPU's kind or state differs from the last time logged.
                    val dev0 = o.optJSONArray("devices")?.optJSONObject(0)
                    val what = listOf(dev0?.optString("model"), dev0?.optInt("mem_total_mb"), o.optJSONObject("npu")?.optString("status"), o.optBoolean("hm_smi_available"))
                    if (LogKeep.changed("npu_status", what.hashCode(), "npu/status: ")) ApiLog.add("npu/status: ${o.toString().take(600)}")
                }
                val dev = o.optJSONArray("devices")?.optJSONObject(0) ?: JSONObject()
                // A fault reported by the NPU: logged once each time it happens (it's kept in the status afterwards).
                val npu = o.optJSONObject("npu")
                val reason = npu?.optJSONObject("reason") ?: npu?.optJSONObject("failure")
                // Besides a reason, a status that itself says error or failure counts as a fault.
                val bad = npu?.optString("status").orEmpty().lowercase().let { "error" in it || "fail" in it || "fault" in it }
                val issue = (if (reason == null && bad) npu?.optString("status_message")?.takeIf { it.isNotBlank() && it != "null" } ?: "NPU status: ${npu?.optString("status")}" else null) ?: reason?.let { r ->
                    val msg = r.optString("message").takeIf { it.isNotBlank() && it != "null" } ?: r.optString("code")
                    val at = npu?.num("started_at")?.let { t ->
                        java.time.Instant.ofEpochMilli((t * 1000).toLong()).atZone(java.time.ZoneId.systemDefault())
                            .format(java.time.format.DateTimeFormatter.ofPattern("d MMM HH:mm", java.util.Locale.ENGLISH)) // "21 Nov 08:18"
                    }
                    msg.takeIf { it.isNotBlank() && it != "null" }?.let { m -> if (at != null) "$m (on $at; the NPU restarted then)" else m }
                }
                if (issue != null && issue != lastIssue) {
                    lastIssue = issue
                    // TiinyOS keeps the last fault in its status until it restarts: one already there when the app
                    // first read the status is an earlier one unless its time is recent (5.8.86), and the log says so.
                    val ageMin = npu?.num("started_at")?.let { (System.currentTimeMillis() / 1000.0 - it) / 60 }
                    val code = reason?.optString("code")?.takeIf { it.isNotBlank() }?.let { " [$it]" } ?: ""
                    val old = faultIsOld(ageMin, sawClean)
                    lastIssueOld = old
                    if (!old) {
                        newFault = issue
                        val at = npu?.num("started_at")?.let { (it * 1000).toLong() } ?: System.currentTimeMillis()
                        faultSeen?.invoke(at, onNpuBig)
                    }
                    ApiLog.add(
                        if (old) "Earlier NPU fault, kept in the Tiiny's status until it restarts (nothing new): $issue$code"
                        else "NPU fault reported by the Tiiny: $issue$code. On the NPU at the time: ${onNpu.ifBlank { "no model" }}.",
                        "Device",
                        isProblem = !old,
                    )
                }
                // Gone from the status: the same words coming back are a new fault (5.8.28: said only once ever).
                if (issue == null) { newFault = null; lastIssue = null; lastIssueOld = false; sawClean = true }
                // The NPU's state while it isn't ready (5.8.110): shown, and logged when it changes.
                val state = NpuState.words(npu?.optString("status"))
                if (state != lastState) {
                    ApiLog.add(state ?: NpuState.READY, "Device")
                    lastState = state
                }
                s = s.copy(
                    npuIssue = issue,
                    npuState = state,
                    npuFaultNew = newFault,
                    npuIssueOld = issue != null && lastIssueOld,
                    gateway = true,
                    npuUtil = dev.num("util_percent"),
                    npuMemUsedMb = dev.num("mem_used_mb"),
                    npuMemTotalMb = dev.num("mem_total_mb"),
                    npuTempC = dev.num("temp_c"),
                    npuPowerW = dev.num("power_w"),
                    cpuPct = o.optJSONObject("cpu")?.num("total_percent"),
                    memPct = o.optJSONObject("memory")?.num("usage_percent"),
                    ramUsedGb = o.optJSONObject("memory")?.gb("used"),
                    ramTotalGb = o.optJSONObject("memory")?.gb("total"),
                )
                Stats.npuMem = s.npuMemUsedMb?.let { u -> s.npuMemTotalMb?.takeIf { it > 0 }?.let { u to it } }
                // When it was measured (5.8.80): the live message's arrival, or this answer's. Set after the figure, so a
                // reader in between sees the new figure as old (and leaves it), never an old one as new.
                Stats.npuMemAt = liveAt?.second ?: System.currentTimeMillis()
                Stats.npuMem?.first?.let { MemLearn.reading(it) }
            }
        } catch (e: Exception) {
        }
        // RAM: the sizes if the status has them; the total otherwise from /api/v1/sys/status, else RAM_GB.
        if (s.ramTotalGb != null) ramTotal = s.ramTotalGb
        if (ramTotal == null && s.gateway) {
            ramTotal = sysStatus()?.let { o ->
                (o.optJSONObject("memory") ?: o.optJSONObject("mem") ?: o.optJSONObject("ram"))?.gb("total")
            } ?: try {
                // TiinyOS 1.1.0: the system's RAM from the upgrade service (memory_total_bytes).
                c.request("GET", "/upgrade/api/v2/metrics", null, 5, log = false).takeIf { it.ok }?.json()
                    ?.optJSONObject("data")?.optJSONObject("system")?.optDouble("memory_total_bytes")?.takeIf { !it.isNaN() && it > 0 }?.let { it / 1e9 }
            } catch (e: Exception) {
                null
            } ?: RAM_GB
        }
        val total = s.ramTotalGb ?: ramTotal
        if (total != null) s = s.copy(ramTotalGb = total, ramUsedGb = s.ramUsedGb ?: s.memPct?.let { it / 100 * total })

        // Storage changes slowly: read it once a minute. Since TiinyOS 1.1.0 from /api/v1/sys/storage.
        val d = disk
        if (d == null || System.currentTimeMillis() - d.first > 60_000) {
            val dk = sysStatus()?.optJSONObject("disk")
            val dTotal = dk?.num("total_bytes")
            val dUsed = dk?.num("used_bytes")
            val v = if (dTotal != null && dUsed != null && dTotal > 0) (dTotal - dUsed).coerceAtLeast(0.0) / 1e9 to dTotal / 1e9
            else if (s.gateway) try {
                val r = c.request("GET", "/api/v1/sys/storage", null, 5, log = false)
                if (r.ok) StorageMath.freeAndTotalGb(r.json()) else null
            } catch (e: Exception) {
                null
            } else null
            disk = System.currentTimeMillis() to v
        }
        disk?.second?.let { (f, t) ->
            s = s.copy(diskFreeGb = f, diskTotalGb = t)
            freeGb = f
        }

        // The on-device dashboard (port 9109), when installed: board power, NPU load and every temperature.
        val host = try {
            URL(TiinyApi.normalize(settings.tiinyUrl)).host
        } catch (e: Exception) {
            ""
        }
        val now = System.currentTimeMillis()
        // Plain http: only to a private address, as every other plain request (5.8.28: this one wasn't checked).
        // Not on a look-alike Wi-Fi before you answered (5.8.85: this request wasn't behind that question), and over the
        // Wi-Fi itself where the Tiiny is reached so.
        if (host.isNotEmpty() && (dashboardSeen || now - dashboardMissingAt > 60_000) && Net.plainOk(URL("http://$host:9109/")) &&
            HomeGuard.refusal(URL("http://$host:9109/")) == null
        ) try {
            val conn = Direct.open(URL("http://$host:9109/api/stats")) as HttpURLConnection
            conn.connectTimeout = 1500
            conn.readTimeout = 2000
            try {
                if (conn.responseCode == 200) {
                    val o = JSONObject(conn.inputStream.bufferedReader().readText())
                    val npu = o.optJSONObject("npu") ?: JSONObject()
                    val t = npu.optJSONObject("temps")
                    val temps = t?.keys()?.asSequence()?.mapNotNull { k -> t.num(k)?.let { k to it } }?.sortedByDescending { it.second }?.toList().orEmpty()
                    dashboardSeen = true
                    s = s.copy(
                        dashboard = true,
                        npuPowerW = npu.num("board_power_w") ?: s.npuPowerW,
                        npuUtil = npu.num("avg_util") ?: s.npuUtil,
                        npuTempC = temps.firstOrNull()?.second ?: s.npuTempC,
                        temps = temps,
                    )
                } else {
                    dashboardMissingAt = now
                }
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            dashboardMissingAt = now
        }
        return s
    }
}

/** What the Tiiny says about itself (Settings → About) and its own request statistics (Log). */
object TiinyInfo {
    /** TiinyOS, service and hardware lines for About, in order; empty when the Tiiny can't be asked. No device name. */
    fun about(settings: AppSettings): List<Pair<String, String>> {
        if (!settings.tiinyConfigured) return emptyList()
        val c = DeviceClient(settings.tiinyUrl, settings.apiKey)
        val o = try {
            c.request("GET", "/api/v1/sys/device_info", null, 8, log = false).takeIf { it.ok }?.json()
        } catch (e: Exception) {
            null
        } ?: return emptyList()
        fun v(k: String) = o.optString(k).takeIf { it.isNotBlank() && it != "null" }
        // Since TiinyOS 1.1.0 the version is no longer in device_info: the upgrade service has it, and knows of updates.
        val dev = runCatching { c.request("GET", "/upgrade/api/v2/device", null, 8, log = false).takeIf { it.ok }?.json()?.optJSONObject("data") }.getOrNull()
        val current = dev?.optJSONObject("versions")?.optString("current")?.takeIf { it.isNotBlank() && it != "null" }
        (current ?: v("tiiny_os"))?.let { OsSeen.learn(it) } // the same source as the System test's first
        val upd = runCatching { c.request("GET", "/services/hardware-upgrade/status", null, 8, log = false).takeIf { it.ok }?.json()?.optJSONObject("data") }.getOrNull()
        val newer = upd?.takeIf { it.optBoolean("update_available") }?.optString("available_version")?.takeIf { it.isNotBlank() && it != "null" }
        return listOfNotNull(
            v("tiiny_os")?.let { "TiinyOS" to it },
            (v("version") ?: current)?.let { "TiinyOS service" to it },
            newer?.let { "Update" to "$it available: install it from the TiinyOS app on your PC" },
            listOfNotNull(v("device_model_name"), v("device_model_version")).joinToString(" ").ifBlank { null }?.let { "Model" to it },
            v("dnpu")?.let { "NPU" to it },
            v("cpu")?.let { "CPU" to it },
            v("ram")?.let { "RAM" to it },
            v("storage")?.let { "Storage" to it },
        )
    }

    /**
     * The tokens the Tiiny counted itself (/api/v1/statistics/): chat requests only, whoever asked, per model today and
     * per app (the name a request carries; this app: "Tiiny Remote", the NAS agent: "Tiiny Remote NAS") over 7 days
     * and in total. Null when this TiinyOS has no such statistics (404).
     */
    fun tokenStats(c: DeviceClient): String? {
        fun get(path: String): org.json.JSONObject? {
            val r = c.request("GET", "/api/v1/statistics/$path", null, 20, log = false)
            return if (r.ok) r.json() else if (r.code == 404) null else throw MediaException(r.error())
        }
        val today = get("today_usage_all") ?: return null
        val start = java.time.LocalDate.now().minusDays(6).toString()
        val week = runCatching { get("app_week_usage?start_date=$start") }.getOrNull()
        val total = runCatching { get("app_total") }.getOrNull()
        return TokenText.of(today, week, total)
    }

    /**
     * The Tiiny's own statistics of the requests it served (/api/v1/sys/performance), as one readable text: totals, the
     * endpoints that had errors (with their HTTP codes), and the slowest. For finding what failed around a fault.
     */
    fun requestStats(settings: AppSettings): Pair<String, Boolean> {
        val c = DeviceClient(settings.tiinyUrl, settings.apiKey)
        // The token counts first (per model and per app); then, on TiinyOS before 1.1.0, the system service's requests.
        val tokens = try {
            tokenStats(c)
        } catch (e: Exception) {
            null
        }
        // Removed in TiinyOS service 0.1.60: the token counts alone, without asking.
        if (Tools.newTiinyOs(c) && tokens != null) return tokens to false
        val r = c.request("GET", "/api/v1/sys/performance?limit=200&sort_by=error_count", null, 10, log = false)
        if (!r.ok) {
            if (tokens != null) return tokens to false
            throw MediaException(if (r.code == 404) "This TiinyOS has no request statistics." else r.error())
        }
        if (tokens != null) ApiLog.add(tokens, "Device")
        val o = r.json()
        fun ms(v: Double) = if (v >= 1000) String.format(java.util.Locale.ROOT, "%.1f s", v / 1000) else "${Math.round(v)} ms"
        val sum = o.optJSONObject("summary") ?: org.json.JSONObject()
        val eps = o.optJSONArray("endpoints") ?: org.json.JSONArray()
        val list = (0 until eps.length()).mapNotNull { eps.optJSONObject(it) }
        fun line(e: org.json.JSONObject): String {
            val codes = e.optJSONObject("status_code_counts")?.let { cc ->
                cc.keys().asSequence().filter { !it.startsWith("2") }.joinToString(", ") { "HTTP $it ×${cc.optInt(it)}" }
            }.orEmpty()
            // "2026-11-21T21:26:11.5+00:00" (UTC) → "22:26:11" in the phone's time zone.
            val last = e.optString("last_seen_at").takeIf { it.isNotBlank() && it != "null" }?.let { t ->
                " · last " + try {
                    java.time.OffsetDateTime.parse(t).atZoneSameInstant(java.time.ZoneId.systemDefault())
                        .format(java.time.format.DateTimeFormatter.ofPattern("d MMM HH:mm:ss", java.util.Locale.ENGLISH))
                } catch (x: Exception) {
                    t
                }
            } ?: ""
            return "${e.optString("method")} ${e.optString("path")}: ${e.optInt("count")}×" +
                (if (e.optInt("error_count") > 0) ", ${e.optInt("error_count")} failed" + (if (codes.isNotBlank()) " ($codes)" else "") else "") +
                " · typical ${ms(e.optDouble("p50_ms"))}, slowest ${ms(e.optDouble("max_ms"))}$last"
        }
        val withErrors = list.filter { it.optInt("error_count") > 0 }.take(10)
        val slowest = list.sortedByDescending { it.optDouble("p95_ms") }.filter { it !in withErrors }.take(3)
        val errors = sum.optInt("total_errors")
        return buildString {
            // It counts only what its system service answers itself (status, settings…), not chats or models.
            append("The Tiiny's request statistics for its system service (status, device info, settings; chats and models aren't counted there): ")
            append("${sum.optInt("total_requests")} request${if (sum.optInt("total_requests") == 1) "" else "s"}, ")
            val total = sum.optInt("total_requests")
            append(if (errors == 0) "none failed" else "$errors failed" + if (total > 0) String.format(java.util.Locale.ROOT, " (%.1f%%)", errors * 100.0 / total) else "")
            append(".")
            if (withErrors.isNotEmpty()) append("\nFailed requests:\n").append(withErrors.joinToString("\n") { "• " + line(it) })
            if (slowest.isNotEmpty()) append("\nSlowest:\n").append(slowest.joinToString("\n") { "• " + line(it) })
        } to (errors > 0)
    }
}

/**
 * The NPU's state in plain words (5.8.110). Tiiny's developer pages name four: ready, scheduled, resetting, verifying.
 * What "scheduled" stands for isn't said there, so it is shown as the Tiiny says it, like any state not known here.
 */
object NpuState {
    const val READY = "The NPU is ready again."

    /** What to show for [status]; null: ready, nothing said, or a fault (that has its own line). */
    fun words(status: String?): String? {
        val s = status?.trim()?.lowercase().orEmpty()
        return when {
            s.isEmpty() || s == "null" || s == "ready" -> null
            "error" in s || "fail" in s || "fault" in s -> null
            s == "resetting" -> "The NPU is restarting (the Tiiny says: resetting)."
            s == "verifying" -> "The NPU is being checked (the Tiiny says: verifying)."
            else -> "NPU state, as the Tiiny says it: ${s.filter { it.isLetterOrDigit() || it == '_' || it == '-' || it == ' ' }.take(40)}."
        }
    }
}
