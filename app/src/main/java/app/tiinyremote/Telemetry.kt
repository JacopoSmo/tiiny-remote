@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.tiinyremote

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 📈 Telemetry (5.8.30, NAS agent 2.9.11): the Tiiny's heat and load as the NAS agent read them, kept there for 7 days:
 * once a minute, and every 15 s while the NPU is busy (agent 2.9.21). Read-only: one short status request to the
 * Tiiny per reading, and the temperatures it reads anyway.
 */
object Telemetry {
    /** One reading; NaN where the agent couldn't read it. */
    class Row(val at: Long, val hot: Double, val npu: Double, val npuMem: Double, val cpu: Double, val ram: Double, val models: Int,
        /** The NPU's power in watts (agent 2.9.12): NaN while the Tiiny's status doesn't give it (today's TiinyOS). */
        val w: Double = Double.NaN)

    /** One NPU fault (agent 2.9.15): the Tiiny's name for it ("backend_failure"; blank when only the phone noted it) and the models loaded then. */
    class Fault(val at: Long, val code: String, val message: String, val models: List<String>)

    /**
     * One alarm the NAS agent kept (agent 2.9.20, 🔔 Alerts): from [at] to [end] (null: still going on). [kind] is
     * "heat", "npu_above" or "npu_below"; [limit] the mark it crossed, [peak] the highest reading in it (NaN: none).
     * A "below" alarm lasts from the moment the NPU went quiet to the moment it was told.
     */
    class Alarm(val at: Long, val end: Long?, val kind: String, val limit: Double, val peak: Double)

    /** How long until an open graph reads again: the agent's own step for the span shown, between 30 s and 5 minutes. */
    fun refreshMs(everySec: Int): Long = everySec.coerceIn(30, 300) * 1000L

    class Data(val rows: List<Row>, val everySec: Int, val on: Boolean, val faults: List<Fault> = emptyList(), val alarms: List<Alarm> = emptyList(),
        /** The agent's pace while the NPU is busy, in seconds (agent 2.9.21); 0 from an older agent: a minute always. */
        val fastSec: Int = 0)

    /** How often the readings of [d] came, in words. */
    fun pace(d: Data): String = when {
        d.everySec > 60 -> "one every ${d.everySec / 60} minutes (of each stretch the highest)"
        d.fastSec in 1..59 -> "one every minute, every ${d.fastSec} seconds while the NPU is busy"
        else -> "one every minute"
    }

    /** The colour an alarm is marked in: its curve's (heat, NPU busy); grey for "the NPU went quiet". */
    fun alarmColour(kind: String): Long = when (kind) {
        "heat" -> 0xFFE5534B
        "npu_above" -> 0xFF4C8DF6
        else -> 0xFF8B949E
    }

    /**
     * An alarm in words: "19 Dec 10:12 to 10:14 · NPU above 80% (up to 99%)". [loc] (5.8.155): English for the shared
     * summary; on screen the phone's language, as every date there since 5.8.78.
     */
    fun alarmLine(a: Alarm, loc: java.util.Locale = java.util.Locale.ENGLISH): String {
        val day = java.text.SimpleDateFormat(DAY_TIME, loc)
        val clock = java.text.SimpleDateFormat("HH:mm", loc)
        val time = day.format(java.util.Date(a.at)) + (a.end?.let { " to " + (if (it - a.at < 20 * 3_600_000L) clock else day).format(java.util.Date(it)) } ?: ", still going on")
        // A whole number without ".0" ("80%", "78.5 °C").
        fun n(v: Double) = if (v == Math.rint(v)) String.format(java.util.Locale.ROOT, "%.0f", v) else SpeedMath.f(v)
        return time + " · " + when (a.kind) {
            "heat" -> "heat above ${n(a.limit)} °C" + (if (a.peak.isNaN()) "" else " (up to ${n(a.peak)} °C)")
            "npu_above" -> "NPU above ${n(a.limit)}%" + (if (a.peak.isNaN()) "" else " (up to ${n(a.peak)}%)")
            "npu_below" -> "NPU below ${n(a.limit)}%: it went quiet"
            else -> a.kind
        }
    }

    /** The agent's faults, with those only the phone noted (no agent one within two minutes) added without a name. */
    fun withPhone(agent: List<Fault>, phone: List<NpuFault>, from: Long): List<Fault> =
        (agent + phone.filter { p -> p.at >= from && agent.none { Math.abs(it.at - p.at) < 120_000 } }.map { Fault(it.at, "", "", it.models) }).sortedBy { it.at }

    /** A fault in words: "13 Dec 13:29 · NPU fault [backend_failure] · Sage". */
    fun faultLine(f: Fault, loc: java.util.Locale = java.util.Locale.ENGLISH): String = dayTime(f.at, loc) +
        " · NPU fault" + (if (f.code.isBlank()) "" else " [${f.code}]") + (if (f.models.isEmpty()) "" else " · " + f.models.joinToString(", "))

    /** What the agent sent, as [Data]; columns are found by name, so a later agent may add some. */
    fun parse(json: String): Data {
        val o = JSONObject(json)
        val cols = o.optJSONArray("cols")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
        fun at(name: String) = cols.indexOf(name)
        val rows = o.optJSONArray("rows") ?: org.json.JSONArray()
        fun num(r: org.json.JSONArray, i: Int) = if (i < 0 || r.isNull(i)) Double.NaN else r.optDouble(i, Double.NaN)
        val out = (0 until rows.length()).mapNotNull { n ->
            val r = rows.optJSONArray(n) ?: return@mapNotNull null
            val t = num(r, at("t"))
            if (t.isNaN()) null else Row(
                (t * 1000).toLong(), num(r, at("hot")), num(r, at("npu")), num(r, at("npu_mem")), num(r, at("cpu")), num(r, at("ram")),
                num(r, at("models")).let { if (it.isNaN()) 0 else it.toInt() }, num(r, at("w")),
            )
        }
        val faults = o.optJSONArray("faults")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val f = a.optJSONObject(i) ?: return@mapNotNull null
                val t = f.optDouble("t", Double.NaN)
                if (t.isNaN()) null else Fault((t * 1000).toLong(), f.optString("code"), f.optString("message"),
                    f.optJSONArray("models")?.let { m -> (0 until m.length()).map { m.optString(it) } } ?: emptyList())
            }
        } ?: emptyList()
        val alarms = o.optJSONArray("alarms")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val f = a.optJSONObject(i) ?: return@mapNotNull null
                val t = f.optDouble("t", Double.NaN)
                val end = if (f.isNull("end")) Double.NaN else f.optDouble("end", Double.NaN)
                if (t.isNaN()) null else Alarm((t * 1000).toLong(), end.takeIf { !it.isNaN() }?.let { (it * 1000).toLong() }, f.optString("kind"),
                    f.optDouble("limit", Double.NaN), if (f.isNull("peak")) Double.NaN else f.optDouble("peak", Double.NaN))
            }.sortedBy { it.at }
        } ?: emptyList()
        return Data(out, o.optInt("every_s", 60), o.optBoolean("on", true), faults, alarms, o.optInt("fast_s", 0))
    }

    /** Lowest, average and highest of [values] (NaN left out); null when there's none. */
    fun span(values: List<Double>): Triple<Double, Double, Double>? {
        val v = values.filter { !it.isNaN() }
        return if (v.isEmpty()) null else Triple(v.min(), v.average(), v.max())
    }

    /** One curve of the graph: its key (kept for the chips), name, unit, colour and what it reads from a row. */
    class Curve(val key: String, val title: String, val unit: String, val colour: Long, val of: (Row) -> Double)

    /** Hottest sensor and watts on the left scale (their own numbers), the shares on the right one (0 to 100%). */
    val CURVES = listOf(
        Curve("hot", "Hottest sensor", "°C", 0xFFE5534B) { it.hot },
        Curve("w", "NPU power", "W", 0xFFE0823D) { it.w },
        Curve("npu", "NPU busy", "%", 0xFF4C8DF6) { it.npu },
        Curve("npu_mem", "NPU memory used", "%", 0xFF9B6DE3) { it.npuMem },
        Curve("cpu", "CPU busy", "%", 0xFF3FB950) { it.cpu },
        Curve("ram", "RAM used", "%", 0xFFD29922) { it.ram },
    )

    /** The summary to share: per curve its lowest, average and highest in the time shown. */
    fun summary(d: Data, hours: Int, /** The faults the graph marks: the agent's and the phone's own (5.8.112: the summary listed only the agent's). */ marked: List<Fault> = d.faults): String {
        val fmt = java.text.SimpleDateFormat("d MMM yyyy HH:mm", java.util.Locale.ENGLISH)
        val head = "Tiiny telemetry, last " + (if (hours == 1) "hour" else if (hours == 168) "7 days" else "$hours hours") +
            (d.rows.firstOrNull()?.let { " (${fmt.format(java.util.Date(it.at))} to ${fmt.format(java.util.Date(d.rows.last().at))}, ${d.rows.size} readings)" } ?: "")
        val lines = CURVES.mapNotNull { c ->
            span(d.rows.map(c.of))?.let { (lo, avg, hi) -> "${c.title}: low ${SpeedMath.f(lo)}, average ${SpeedMath.f(avg)}, high ${SpeedMath.f(hi)} ${c.unit}" }
        }
        val most = d.rows.maxOfOrNull { it.models } ?: 0
        val faults = if (marked.isEmpty()) emptyList() else listOf("NPU faults: ${marked.size}") + marked.map { "  " + faultLine(it) }
        val alarms = if (d.alarms.isEmpty()) emptyList() else listOf("Alerts: ${d.alarms.size}") + d.alarms.map { "  " + alarmLine(it) }
        return (listOf(head) + lines + "Models loaded: up to $most" + faults + alarms).joinToString("\n")
    }

    /** The readings to share, one line each, as a table other programs read (CSV); empty where nothing was read. */
    fun readings(d: Data): String {
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.ROOT)
        fun n(v: Double) = if (v.isNaN()) "" else SpeedMath.f(v)
        return "time,hottest_c,npu_w,npu_percent,npu_memory_percent,cpu_percent,ram_percent,models_loaded\n" +
            d.rows.joinToString("\n") { r -> listOf(fmt.format(java.util.Date(r.at)), n(r.hot), n(r.w), n(r.npu), n(r.npuMem), n(r.cpu), n(r.ram), r.models.toString()).joinToString(",") } +
            // The faults after the readings, as a table of their own (no commas inside a field).
            (if (d.faults.isEmpty()) "" else "\n\nnpu_fault_time,name,models_loaded\n" + d.faults.joinToString("\n") { f ->
                listOf(fmt.format(java.util.Date(f.at)), f.code.replace(',', ' '), f.models.joinToString(" + ") { it.replace(',', ' ') }).joinToString(",") }) +
            // The alarms after them, the same way.
            (if (d.alarms.isEmpty()) "" else "\n\nalarm_start,alarm_end,kind,mark,highest\n" + d.alarms.joinToString("\n") { a ->
                listOf(fmt.format(java.util.Date(a.at)), a.end?.let { fmt.format(java.util.Date(it)) } ?: "", a.kind.replace(',', ' '), n(a.limit), n(a.peak)).joinToString(",") })
    }

    /** The curves hidden in the graph (your choice is kept). */
    fun hidden(ctx: android.content.Context): Set<String> =
        ctx.getSharedPreferences("tiiny_remote_studio", android.content.Context.MODE_PRIVATE).getStringSet("telemetry_hidden", emptySet())!!.toSet()
    fun setHidden(ctx: android.content.Context, keys: Set<String>) =
        ctx.getSharedPreferences("tiiny_remote_studio", android.content.Context.MODE_PRIVATE).edit().putStringSet("telemetry_hidden", keys).apply()

    fun on(ctx: android.content.Context) = ctx.getSharedPreferences("tiiny_remote_studio", android.content.Context.MODE_PRIVATE).getBoolean("telemetry_on", true)
    fun setOn(ctx: android.content.Context, on: Boolean) = ctx.getSharedPreferences("tiiny_remote_studio", android.content.Context.MODE_PRIVATE).edit().putBoolean("telemetry_on", on).apply()
}

@Composable
internal fun TelemetryDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    var hours by remember { mutableIntStateOf(24) }
    var data by remember { mutableStateOf<Telemetry.Data?>(null) }
    var why by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var on by remember { mutableStateOf(Telemetry.on(ctx)) }
    var hidden by remember { mutableStateOf(Telemetry.hidden(ctx)) }
    LaunchedEffect(hours, on) {
        loading = true
        why = null
        try {
            data = withContext(Dispatchers.IO) {
                val c = AutoStore(ctx).connectors()
                if (!c.nasReady) throw MediaException("Telemetry is read by the NAS agent: set it up under Automate → Connectors → Set up NAS.")
                val f = NasAgent.features(c)
                if (f != null && "telemetry" !in f) throw MediaException("This needs NAS agent 2.9.11 or newer. " + NasAgent.updateHow)
                NasAgent.telemetry(c, hours)
            }
        } catch (e: Exception) {
            data = null
            why = e.message ?: "The NAS agent didn't answer."
        }
        loading = false
        // While it is open, the graph follows the agent (5.8.76: it showed what was there when it opened): read again
        // at the pace the agent says it keeps for this span, 30 s at the least. A reading that fails changes nothing.
        while (data != null) {
            kotlinx.coroutines.delay(Telemetry.refreshMs(data?.everySec ?: 60))
            runCatching { withContext(Dispatchers.IO) { NasAgent.telemetry(AutoStore(ctx).connectors(), hours) } }.getOrNull()?.let { data = it }
        }
    }
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.94f).widthIn(max = 640.dp),
        title = { ClosableTitle(onClose) { Text("Telemetry") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalAlignment = Alignment.CenterVertically) {
                    // Shortest first.
                    for ((h, label) in listOf(1 to "1 hour", 24 to "24 hours", 168 to "7 days")) {
                        FilterChip(selected = hours == h, onClick = { hours = h }, label = { Text(label) }, modifier = Modifier.hint("Show the last $label"))
                    }
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                why?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                data?.let { d ->
                    if (d.rows.isEmpty()) Text(
                        if (on) "Nothing read yet in this time. The NAS agent reads once a minute (every 15 seconds while the NPU is busy, every 5 minutes with nothing loaded) while the Tiiny is on and unlocked." else "Telemetry is switched off.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    ) else {
                        // One graph (5.8.31; five before): each curve switched on or off by its chip, your choice kept.
                        val shown = Telemetry.CURVES.filter { c -> d.rows.any { !c.of(it).isNaN() } }
                        val faults = remember(d, hours) { Telemetry.withPhone(d.faults, FaultLog.all(ctx), System.currentTimeMillis() - hours * 3_600_000L) }
                        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                            for (c in shown) FilterChip(
                                selected = c.key !in hidden,
                                onClick = { hidden = if (c.key in hidden) hidden - c.key else hidden + c.key; Telemetry.setHidden(ctx, hidden) },
                                label = { Text(c.title, color = Color(c.colour)) }, modifier = Modifier.hint("This curve at full strength, or as a faint line"),
                            )
                            // NPU faults: ⚠ on the time scale where one happened (only when there is one in the time shown).
                            if (faults.isNotEmpty()) FilterChip(
                                selected = "faults" !in hidden,
                                onClick = { hidden = if ("faults" in hidden) hidden - "faults" else hidden + "faults"; Telemetry.setHidden(ctx, hidden) },
                                label = { SignText("⚠ NPU faults", color = FAULT_COLOUR) }, modifier = Modifier.hint("Show a ⚠ on the time scale at each NPU fault; tap one for the values then and the fault's name"),
                            )
                            // 🔔 Alarms (5.8.67): the time each lasted, marked on the graph (only when there is one in the time shown).
                            if (d.alarms.isNotEmpty()) FilterChip(
                                selected = "alarms" !in hidden,
                                onClick = { hidden = if ("alarms" in hidden) hidden - "alarms" else hidden + "alarms"; Telemetry.setHidden(ctx, hidden) },
                                label = { SignText("🔔 Alerts") }, modifier = Modifier.hint("Mark on the graph the time each alert lasted, and list the alerts below it"),
                            )
                        }
                        val alarms = if ("alarms" in hidden) emptyList() else d.alarms
                        // A finger on the graph: the values at that moment show below, in place of low, average and high.
                        var pick by remember(hours) { mutableStateOf<TelemetryPick?>(null) }
                        TelemetryGraph(d.rows, shown, hidden, hours, if ("faults" in hidden) emptyList() else faults, alarms) { pick = it }
                        Text("Hold a finger on the graph and move it: the values at that moment show below." + (if (faults.isNotEmpty() && "faults" !in hidden) " Tap a ⚠ for a fault; it stays until you touch the graph elsewhere." else ""),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        // The alarms in words, newest first (the bands on the graph are these; the colour says which kind).
                        if (alarms.isNotEmpty()) {
                            Text("🔔 Alerts: a band over the time each lasted, in the colour of its curve (red heat, blue NPU above its mark; grey: the NPU went quiet).",
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            for (a in alarms.asReversed().take(ALARMS_LISTED)) Text(Telemetry.alarmLine(a, SCREEN), style = MaterialTheme.typography.bodySmall, color = Color(Telemetry.alarmColour(a.kind)))
                            if (alarms.size > ALARMS_LISTED) Text("…and ${alarms.size - ALARMS_LISTED} earlier (Share summary lists them all).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        val at = pick
                        if (at != null) {
                            val stamp = java.text.SimpleDateFormat(DAY_TIME, SCREEN)
                            if (at.fault != null) SignText(Telemetry.faultLine(at.fault, SCREEN) + if (at.row == null) " · no reading then" else "", style = MaterialTheme.typography.bodySmall, color = FAULT_COLOUR)
                            else Text(stamp.format(java.util.Date(at.row?.at ?: at.at)) + if (at.row == null) " · no reading" else "", style = MaterialTheme.typography.bodySmall)
                            at.row?.let { r ->
                                for (c in shown.filter { it.key !in hidden }) c.of(r).takeIf { !it.isNaN() }?.let { v ->
                                    Text("${c.title}: ${SpeedMath.f(v)} ${c.unit}", style = MaterialTheme.typography.bodySmall, color = Color(c.colour))
                                }
                            }
                        } else for (c in shown.filter { it.key !in hidden }) Telemetry.span(d.rows.map(c.of))?.let { (lo, avg, hi) ->
                            Text("${c.title}: low ${SpeedMath.f(lo)} · average ${SpeedMath.f(avg)} · high ${SpeedMath.f(hi)} ${c.unit}",
                                style = MaterialTheme.typography.bodySmall, color = Color(c.colour))
                        }
                        if (d.rows.none { !it.w.isNaN() }) Text("NPU power (W) isn't shown: the Tiiny's status doesn't give it yet. It is recorded from the day it does.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        // A to Z: Share readings, Share summary.
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
                            fun share(text: String) = runCatching {
                                ctx.startActivity(android.content.Intent.createChooser(
                                    android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text), "Share"))
                            }
                            TextButton(onClick = { share(Telemetry.readings(d)) }) { BtnLabel("Share readings", symbol = "▤", note = "Every reading of the time shown, one line each, as a table (CSV)") }
                            TextButton(onClick = { share(Telemetry.summary(d, hours, faults)) }) { BtnLabel("Share summary", symbol = "📈", note = "Lowest, average and highest of each curve in the time shown") }
                        }
                        Text(
                            "${d.rows.size} readings, " + Telemetry.pace(d) + ".",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Record on the NAS", modifier = Modifier.weight(1f))
                    Switch(checked = on, onCheckedChange = {
                        on = it
                        Telemetry.setOn(ctx, it)
                        AppScope.launch(Dispatchers.IO) { runCatching { NasAgent.push(ctx) } }
                    }, modifier = Modifier.hint("Have the NAS agent read the Tiiny's status once a minute: every 15 seconds while the NPU is busy, every 5 minutes with nothing loaded"))
                }
                // What the agent itself says (it may not have got the phone's switch yet, e.g. when it was away).
                data?.let { d -> if (!loading && d.on != on) Explain("The NAS agent still has it ${if (d.on) "on" else "off"}: your change reaches it when it next answers. Close and open this to check.") }
                Explain("The NAS agent asks the Tiiny for its status once a minute (one short read-only request) and adds the hottest sensor from the temperatures it reads anyway. While the NPU is busy it does both every 15 seconds (agent 2.9.21; a minute always before). With nothing loaded and nothing running for 11 minutes it asks every 5 minutes (agent 2.9.23): each request wakes the NPU. It keeps 7 days on the NAS, nowhere else. While the Tiiny is off or locked those readings are missing, and the graph shows a gap. Off: nothing more is read; what is there stays until it is 7 days old.")
            }
        },
        // No Close at the foot (5.8.31): the ✕ in the title closes it.
        confirmButton = {},
    )
}

/**
 * All curves in one graph over the whole time asked for (5.8.31: the time line ran from the first reading to the
 * last, so an hour with ten minutes of readings looked like a full hour). Left scale: °C (and W), by their values;
 * right scale: 0 to 100%. A gap (the Tiiny off, or no reading) breaks a line.
 * 5.8.35: thinner curves, a faint grid with time marks, a curve switched off by its chip stays as a faint line, and a
 * finger on the graph picks a moment ([onPick]: the time and its reading, null when lifted).
 */
@Composable
private fun TelemetryGraph(rows: List<Telemetry.Row>, all: List<Telemetry.Curve>, hidden: Set<String>, hours: Int, faults: List<Telemetry.Fault>, alarms: List<Telemetry.Alarm> = emptyList(), onPick: (TelemetryPick?) -> Unit) {
    val grid = MaterialTheme.colorScheme.outlineVariant
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    val line = MaterialTheme.colorScheme.onSurface
    val curves = all.filter { it.key !in hidden }
    val t1 = remember(rows, hours) { maxOf(System.currentTimeMillis(), rows.lastOrNull()?.at ?: 0L) }
    val t0 = t1 - hours * 3_600_000L
    // The left scale by the curves that are on (by all of them when none is).
    val left = curves.filter { it.unit != "%" }.ifEmpty { all.filter { it.unit != "%" } }
    val leftVals = left.flatMap { c -> rows.filter { it.at >= t0 }.map(c.of) }.filter { !it.isNaN() }
    val lo = if (leftVals.isEmpty()) 0.0 else Math.floor(leftVals.min() - 1)
    val hi = if (leftVals.isEmpty()) 100.0 else Math.ceil(leftVals.max() + 1)
    val leftUnit = left.joinToString(" / ") { it.unit }
    val percent = all.any { it.unit == "%" }
    // More than 15 minutes (or three steps of a thinned week) without a reading: not drawn as measured, not picked.
    val gap = maxOf(15 * 60_000L, hours * 3_600_000L / 100)
    var picked by remember(rows, hours, faults) { mutableStateOf<Long?>(null) }
    val pick by androidx.compose.runtime.rememberUpdatedState(onPick)
    Column {
        Row {
            Text(if (left.isEmpty()) "" else "${SpeedMath.f(hi)} $leftUnit", style = MaterialTheme.typography.labelSmall, color = soft, modifier = Modifier.weight(1f))
            if (percent) Text("100%", style = MaterialTheme.typography.labelSmall, color = soft)
        }
        Canvas(
            Modifier.fillMaxWidth().height(190.dp).padding(vertical = 2.dp)
                .pointerInput(rows, hours, faults) {
                    awaitEachGesture {
                        var onFault = false
                        fun at(x: Float) {
                            val w = size.width.coerceAtLeast(1)
                            var t = t0 + ((x / w).coerceIn(0f, 1f) * (t1 - t0)).toLong()
                            // A finger within a marker's width of a ⚠ means that fault.
                            val f = faults.filter { it.at in t0..t1 }.minByOrNull { Math.abs(it.at - t) }
                                ?.takeIf { Math.abs((it.at - t0).toFloat() / (t1 - t0).coerceAtLeast(1L) * w - x) <= 14.dp.toPx() }
                            if (f != null) t = f.at
                            onFault = f != null
                            val near = rows.filter { it.at >= t0 }.minByOrNull { Math.abs(it.at - t) }?.takeIf { Math.abs(it.at - t) <= gap }
                            picked = if (f != null) t else near?.at ?: t
                            pick(TelemetryPick(t, near, f))
                        }
                        val down = awaitFirstDown(requireUnconsumed = false)
                        at(down.position.x)
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            at(c.position.x)
                            c.consume() // the window's own scrolling doesn't take the finger away
                        }
                        // Lifted on a ⚠: the fault stays shown until the graph is touched elsewhere.
                        if (!onFault) { picked = null; pick(null) }
                    }
                },
        ) {
            val faint = grid.copy(alpha = 0.6f)
            for (i in 0..4) {
                val y = size.height * i / 4f
                drawLine(faint, Offset(0f, y), Offset(size.width, y), 1.dp.toPx() / 2)
                val x = size.width * i / 4f
                drawLine(faint, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx() / 2)
            }
            // 🔔 Each alarm: a faint band over the time it lasted with a solid bar along the top, under the curves. At
            // least 2 dp wide, so a short one in a week's view still shows.
            for (a in alarms) {
                val from = maxOf(a.at, t0)
                val to = minOf(a.end ?: t1, t1)
                if (to < t0 || from > t1) continue
                val x0 = ((from - t0).toFloat() / (t1 - t0).coerceAtLeast(1L)) * size.width
                val w = maxOf(((to - from).toFloat() / (t1 - t0).coerceAtLeast(1L)) * size.width, 2.dp.toPx())
                val colour = Color(Telemetry.alarmColour(a.kind))
                drawRect(colour.copy(alpha = 0.14f), topLeft = Offset(x0, 0f), size = androidx.compose.ui.geometry.Size(w, size.height))
                drawRect(colour, topLeft = Offset(x0, 0f), size = androidx.compose.ui.geometry.Size(w, 3.dp.toPx()))
            }
            // Switched-off curves first, faint, so the ones that are on lie over them.
            for (c in all.sortedBy { it.key !in hidden }) {
                val off = c.key in hidden
                val (a, b) = if (c.unit == "%") 0.0 to 100.0 else lo to hi
                val path = Path()
                var pen = false
                var last = 0L
                for (r in rows) {
                    val v = c.of(r)
                    if (v.isNaN() || r.at < t0) { pen = false; continue }
                    val x = ((r.at - t0).toFloat() / (t1 - t0).coerceAtLeast(1L)) * size.width
                    val y = size.height - (((v - a) / (b - a)).coerceIn(0.0, 1.0).toFloat() * size.height)
                    if (pen && r.at - last < gap) path.lineTo(x, y) else path.moveTo(x, y)
                    pen = true
                    last = r.at
                }
                drawPath(path, Color(c.colour).copy(alpha = if (off) 0.22f else 1f), style = Stroke(width = (if (off) 1f else 1.25f).dp.toPx()))
            }
            // Each NPU fault: a thin orange upright line, and on the time scale a ⚠ (a triangle with its mark).
            for (f in faults) if (f.at in t0..t1) {
                val x = ((f.at - t0).toFloat() / (t1 - t0).coerceAtLeast(1L)) * size.width
                val s = 13.dp.toPx()
                drawLine(FAULT_COLOUR.copy(alpha = 0.7f), Offset(x, 0f), Offset(x, size.height - s), 1.dp.toPx())
                val tri = Path().apply { moveTo(x, size.height - s); lineTo(x + s * 0.58f, size.height); lineTo(x - s * 0.58f, size.height); close() }
                drawPath(tri, FAULT_COLOUR)
                drawLine(Color.Black, Offset(x, size.height - s * 0.62f), Offset(x, size.height - s * 0.30f), 1.5.dp.toPx())
                drawCircle(Color.Black, 0.9.dp.toPx(), Offset(x, size.height - s * 0.14f))
            }
            picked?.let { t ->
                val x = ((t - t0).toFloat() / (t1 - t0).coerceAtLeast(1L)) * size.width
                drawLine(line, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
            }
        }
        Row {
            Text(if (left.isEmpty()) "" else "${SpeedMath.f(lo)} $leftUnit", style = MaterialTheme.typography.labelSmall, color = soft, modifier = Modifier.weight(1f))
            if (percent) Text("0%", style = MaterialTheme.typography.labelSmall, color = soft)
        }
        // The time under each upright grid line. With a day or more shown, both ends carry the date (5.8.34 showed
        // "19:52" at both ends of 24 hours).
        val clock = java.text.SimpleDateFormat("HH:mm", SCREEN)
        val day = java.text.SimpleDateFormat("d MMM", SCREEN)
        val both = java.text.SimpleDateFormat(DAY_TIME, SCREEN)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for (i in 0..4) {
                val d = java.util.Date(t0 + (t1 - t0) * i / 4)
                val end = i == 0 || i == 4
                Text(if (hours < 24) clock.format(d) else if (end) both.format(d) else if (hours > 24) day.format(d) else clock.format(d),
                    style = MaterialTheme.typography.labelSmall, color = soft)
            }
        }
    }
}

/** The moment picked on the graph: its time, the reading there (null: none near it) and the NPU fault tapped (null: none). */
internal class TelemetryPick(val at: Long, val row: Telemetry.Row?, val fault: Telemetry.Fault?)

/** How many alarms are listed under the graph (the rest: Share summary). */
private const val ALARMS_LISTED = 6

/** The orange of ⚠ NPU faults in the graph. */
private val FAULT_COLOUR = Color(0xFFFB8C00)
