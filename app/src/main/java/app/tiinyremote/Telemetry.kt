@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.tiinyremote

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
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
 * 📈 Telemetry (5.8.30, NAS agent 2.9.11): the Tiiny's heat and load as the NAS agent read them once a minute, kept
 * there for 7 days. Read-only: one short status request to the Tiiny a minute, and the temperatures it reads anyway.
 */
object Telemetry {
    /** One reading; NaN where the agent couldn't read it. */
    class Row(val at: Long, val hot: Double, val npu: Double, val npuMem: Double, val cpu: Double, val ram: Double, val models: Int,
        /** The NPU's power in watts (agent 2.9.12): NaN while the Tiiny's status doesn't give it (today's TiinyOS). */
        val w: Double = Double.NaN)

    class Data(val rows: List<Row>, val everySec: Int, val on: Boolean)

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
        return Data(out, o.optInt("every_s", 60), o.optBoolean("on", true))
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
    fun summary(d: Data, hours: Int): String {
        val fmt = java.text.SimpleDateFormat("d MMM yyyy HH:mm", java.util.Locale.ENGLISH)
        val head = "Tiiny telemetry, last " + (if (hours == 1) "hour" else if (hours == 168) "7 days" else "$hours hours") +
            (d.rows.firstOrNull()?.let { " (${fmt.format(java.util.Date(it.at))} to ${fmt.format(java.util.Date(d.rows.last().at))}, ${d.rows.size} readings)" } ?: "")
        val lines = CURVES.mapNotNull { c ->
            span(d.rows.map(c.of))?.let { (lo, avg, hi) -> "${c.title}: low ${SpeedMath.f(lo)}, average ${SpeedMath.f(avg)}, high ${SpeedMath.f(hi)} ${c.unit}" }
        }
        val most = d.rows.maxOfOrNull { it.models } ?: 0
        return (listOf(head) + lines + "Models loaded: up to $most").joinToString("\n")
    }

    /** The readings to share, one line each, as a table other programs read (CSV); empty where nothing was read. */
    fun readings(d: Data): String {
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.ROOT)
        fun n(v: Double) = if (v.isNaN()) "" else SpeedMath.f(v)
        return "time,hottest_c,npu_w,npu_percent,npu_memory_percent,cpu_percent,ram_percent,models_loaded\n" +
            d.rows.joinToString("\n") { r -> listOf(fmt.format(java.util.Date(r.at)), n(r.hot), n(r.w), n(r.npu), n(r.npuMem), n(r.cpu), n(r.ram), r.models.toString()).joinToString(",") }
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
    }
    ScaledAlertDialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.94f).widthIn(max = 640.dp),
        title = { ClosableTitle(onClose) { Text("Telemetry") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Shortest first.
                    for ((h, label) in listOf(1 to "1 hour", 24 to "24 hours", 168 to "7 days")) {
                        FilterChip(selected = hours == h, onClick = { hours = h }, label = { Text(label) }, modifier = Modifier.hint("Show the last $label"))
                    }
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                why?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                data?.let { d ->
                    if (d.rows.isEmpty()) Text(
                        if (on) "Nothing read yet in this time. The NAS agent reads once a minute while the Tiiny is on and unlocked." else "Telemetry is switched off.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    ) else {
                        // One graph (5.8.31; five before): each curve switched on or off by its chip, your choice kept.
                        val shown = Telemetry.CURVES.filter { c -> d.rows.any { !c.of(it).isNaN() } }
                        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (c in shown) FilterChip(
                                selected = c.key !in hidden,
                                onClick = { hidden = if (c.key in hidden) hidden - c.key else hidden + c.key; Telemetry.setHidden(ctx, hidden) },
                                label = { Text(c.title, color = Color(c.colour)) }, modifier = Modifier.hint("Show or hide this curve"),
                            )
                        }
                        TelemetryGraph(d.rows, shown.filter { it.key !in hidden }, hours)
                        for (c in shown.filter { it.key !in hidden }) Telemetry.span(d.rows.map(c.of))?.let { (lo, avg, hi) ->
                            Text("${c.title}: low ${SpeedMath.f(lo)} · average ${SpeedMath.f(avg)} · high ${SpeedMath.f(hi)} ${c.unit}",
                                style = MaterialTheme.typography.bodySmall, color = Color(c.colour))
                        }
                        if (d.rows.none { !it.w.isNaN() }) Text("NPU power (W) isn't shown: the Tiiny's status doesn't give it yet. It is recorded from the day it does.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        // A to Z: Share readings, Share summary.
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            fun share(text: String) = runCatching {
                                ctx.startActivity(android.content.Intent.createChooser(
                                    android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text), "Share"))
                            }
                            TextButton(onClick = { share(Telemetry.readings(d)) }) { BtnLabel("Share readings", symbol = "▤", note = "Every reading of the time shown, one line each, as a table (CSV)") }
                            TextButton(onClick = { share(Telemetry.summary(d, hours)) }) { BtnLabel("Share summary", symbol = "📈", note = "Lowest, average and highest of each curve in the time shown") }
                        }
                        Text(
                            "${d.rows.size} readings, one every " + (if (d.everySec <= 60) "minute" else "${d.everySec / 60} minutes (of each stretch the highest)") + ".",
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
                    }, modifier = Modifier.hint("Have the NAS agent read the Tiiny's status once a minute"))
                }
                // What the agent itself says (it may not have got the phone's switch yet, e.g. when it was away).
                data?.let { d -> if (!loading && d.on != on) Explain("The NAS agent still has it ${if (d.on) "on" else "off"}: your change reaches it when it next answers. Close and open this to check.") }
                Explain("The NAS agent asks the Tiiny for its status once a minute (one short read-only request) and adds the hottest sensor from the temperatures it reads anyway. It keeps 7 days on the NAS, nowhere else. After three misses in a row (the Tiiny off or locked) it rests for an hour. Off: nothing more is read; what is there stays until it is 7 days old.")
            }
        },
        // No Close at the foot (5.8.31): the ✕ in the title closes it.
        confirmButton = {},
    )
}

/**
 * All shown curves in one graph over the whole time asked for (5.8.31: the time line ran from the first reading to the
 * last, so an hour with ten minutes of readings looked like a full hour). Left scale: °C (and W), by their values;
 * right scale: 0 to 100%. A gap (the Tiiny off, or no reading) breaks a line.
 */
@Composable
private fun TelemetryGraph(rows: List<Telemetry.Row>, curves: List<Telemetry.Curve>, hours: Int) {
    val grid = MaterialTheme.colorScheme.outlineVariant
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    val t1 = maxOf(System.currentTimeMillis(), rows.lastOrNull()?.at ?: 0L)
    val t0 = t1 - hours * 3_600_000L
    val left = curves.filter { it.unit != "%" }
    val leftVals = left.flatMap { c -> rows.map(c.of) }.filter { !it.isNaN() }
    val lo = if (leftVals.isEmpty()) 0.0 else Math.floor(leftVals.min() - 1)
    val hi = if (leftVals.isEmpty()) 100.0 else Math.ceil(leftVals.max() + 1)
    val leftUnit = left.joinToString(" / ") { it.unit }
    Column {
        Row {
            Text(if (left.isEmpty()) "" else "${SpeedMath.f(hi)} $leftUnit", style = MaterialTheme.typography.labelSmall, color = soft, modifier = Modifier.weight(1f))
            if (curves.any { it.unit == "%" }) Text("100%", style = MaterialTheme.typography.labelSmall, color = soft)
        }
        Canvas(Modifier.fillMaxWidth().height(190.dp).padding(vertical = 2.dp)) {
            for (i in 0..4) { val y = size.height * i / 4f; drawLine(grid, Offset(0f, y), Offset(size.width, y), 1f) }
            for (c in curves) {
                val (a, b) = if (c.unit == "%") 0.0 to 100.0 else lo to hi
                val path = Path()
                var pen = false
                var last = 0L
                for (r in rows) {
                    val v = c.of(r)
                    if (v.isNaN() || r.at < t0) { pen = false; continue }
                    val x = ((r.at - t0).toFloat() / (t1 - t0).coerceAtLeast(1L)) * size.width
                    val y = size.height - (((v - a) / (b - a)).coerceIn(0.0, 1.0).toFloat() * size.height)
                    // More than 15 minutes (or three steps of a thinned week) without a reading: not drawn as measured.
                    if (pen && r.at - last < maxOf(15 * 60_000L, hours * 3_600_000L / 100)) path.lineTo(x, y) else path.moveTo(x, y)
                    pen = true
                    last = r.at
                }
                drawPath(path, Color(c.colour), style = Stroke(width = 2.dp.toPx()))
            }
        }
        val fmt = java.text.SimpleDateFormat(if (hours <= 24) "HH:mm" else "d MMM HH:mm", java.util.Locale.ENGLISH)
        Row {
            Text((if (left.isEmpty()) "" else "${SpeedMath.f(lo)} $leftUnit · ") + fmt.format(java.util.Date(t0)), style = MaterialTheme.typography.labelSmall, color = soft, modifier = Modifier.weight(1f))
            Text(fmt.format(java.util.Date(t1)) + if (curves.any { it.unit == "%" }) " · 0%" else "", style = MaterialTheme.typography.labelSmall, color = soft)
        }
    }
}
