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
import androidx.compose.material.icons.filled.Close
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
    class Row(val at: Long, val hot: Double, val npu: Double, val npuMem: Double, val cpu: Double, val ram: Double, val models: Int)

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
                num(r, at("models")).let { if (it.isNaN()) 0 else it.toInt() },
            )
        }
        return Data(out, o.optInt("every_s", 60), o.optBoolean("on", true))
    }

    /** Lowest, average and highest of [values] (NaN left out); null when there's none. */
    fun span(values: List<Double>): Triple<Double, Double, Double>? {
        val v = values.filter { !it.isNaN() }
        return if (v.isEmpty()) null else Triple(v.min(), v.average(), v.max())
    }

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
                        TelemetryChart("Hottest sensor", "°C", d.rows.map { it.at to it.hot }, Color(0xFFE5534B), null)
                        TelemetryChart("NPU busy", "%", d.rows.map { it.at to it.npu }, Color(0xFF4C8DF6), 100.0)
                        TelemetryChart("NPU memory used", "%", d.rows.map { it.at to it.npuMem }, Color(0xFF9B6DE3), 100.0)
                        TelemetryChart("CPU busy", "%", d.rows.map { it.at to it.cpu }, Color(0xFF3FB950), 100.0)
                        TelemetryChart("RAM used", "%", d.rows.map { it.at to it.ram }, Color(0xFFD29922), 100.0)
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
                Explain("The NAS agent asks the Tiiny for its status once a minute (one short read-only request) and adds the hottest sensor from the temperatures it reads anyway. It keeps 7 days on the NAS, nowhere else. After three misses in a row (the Tiiny off or locked) it rests for an hour. Off: nothing more is read; what is there stays until it is 7 days old.")
            }
        },
        confirmButton = { TextButton(onClick = onClose) { BtnLabel("Close", androidx.compose.material.icons.Icons.Filled.Close, note = "Close the telemetry") } },
    )
}

/** One line over time with its lowest, average and highest; [top]: the scale's fixed top (100 for a share), null: by the values. */
@Composable
private fun TelemetryChart(title: String, unit: String, points: List<Pair<Long, Double>>, colour: Color, top: Double?) {
    val span = Telemetry.span(points.map { it.second })
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(
                span?.let { (lo, avg, hi) -> "low ${SpeedMath.f(lo)} · average ${SpeedMath.f(avg)} · high ${SpeedMath.f(hi)} $unit" } ?: "not read",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (span != null) {
            val grid = MaterialTheme.colorScheme.outlineVariant
            val lo = if (top != null) 0.0 else Math.floor(span.first - 1)
            val hi = top ?: Math.ceil(span.third + 1)
            val t0 = points.first().first
            val t1 = maxOf(points.last().first, t0 + 1)
            Canvas(Modifier.fillMaxWidth().height(72.dp).padding(vertical = 2.dp)) {
                drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), 1f)
                drawLine(grid, Offset(0f, 0f), Offset(size.width, 0f), 1f)
                val path = Path()
                var pen = false
                var last = 0L
                for ((at, v) in points) {
                    // A gap (the Tiiny off, or no reading) breaks the line, so missing time isn't drawn as measured.
                    if (v.isNaN()) { pen = false; continue }
                    val x = ((at - t0).toFloat() / (t1 - t0)) * size.width
                    val y = size.height - (((v - lo) / (hi - lo)).coerceIn(0.0, 1.0).toFloat() * size.height)
                    if (pen && at - last < 15 * 60_000L) path.lineTo(x, y) else path.moveTo(x, y)
                    pen = true
                    last = at
                }
                drawPath(path, colour, style = Stroke(width = 2.dp.toPx()))
            }
            val fmt = java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.ENGLISH)
            Row {
                Text(fmt.format(java.util.Date(t0)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Text(fmt.format(java.util.Date(points.last().first)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
