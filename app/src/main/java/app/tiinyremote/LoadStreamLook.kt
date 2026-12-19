package app.tiinyremote

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/** The sign of the load stream look (5.8.71). */
const val SIGN_LOOK = "📡"

/**
 * A look at the Tiiny's streaming load route (5.8.71), `POST /api/v1/models/{id}/launch/stream`: one model of your
 * choice is loaded by it, and what the Tiiny sends is written to the log as it came. Tiiny's own app uses the route;
 * what it sends isn't documented. The app loads with the plain route and can't say why the Tiiny dropped a load; if
 * the stream names the reason, the app could show it. Nothing else in the app uses the route.
 */
object LoadStreamLook {
    /** The most lines written out (a stream of progress steps repeats itself), and the most of one line. */
    const val LINES = 40
    const val LINE = 300

    data class State(val running: Boolean = false, val summary: String = "Not looked yet", val text: String = "")

    val state = MutableStateFlow(State())
    @Volatile private var stop = false

    fun stop() { stop = true }

    /** [line] as it goes into the log: cut to [LINE] characters, saying how many more there were. */
    fun shown(line: String): String = if (line.length <= LINE) line else line.take(LINE) + "… (${line.length - LINE} more)"

    /**
     * What was seen, as the log's entry: the answer's code and form, the first [LINES] lines as sent (empty ones
     * left out of the list and counted), how long it lasted, and whether the model was loaded at the end.
     */
    fun report(model: String, code: Int, type: String, error: String, lines: List<String>, seconds: Long, stopped: Boolean, loaded: Boolean?): String {
        val head = "Load stream look, $model: HTTP $code" + (if (type.isBlank()) "" else ", $type")
        if (code !in 200..299) return "$head. The Tiiny refused: ${error.ifBlank { "(no text)" }}. Nothing was loaded by this look."
        val full = lines.filter { it.isNotBlank() }
        val end = when (loaded) { true -> "the model is loaded"; false -> "the model is not loaded"; null -> "whether the model is loaded couldn't be asked" }
        return head + ". ${full.size} line(s) with text, ${lines.size - full.size} empty, in $seconds s" + (if (stopped) " (stopped by you)" else "") + "; at the end $end." +
            (if (full.isEmpty()) "" else "\n" + full.take(LINES).joinToString("\n") { shown(it) }) +
            (if (full.size > LINES) "\n… and ${full.size - LINES} more line(s); the last: ${shown(full.last())}" else "")
    }

    /** Loads [id] by the streaming route and writes what came to the log. One at a time. */
    fun run(st: StudioViewModel, id: String) {
        if (state.value.running) return
        stop = false
        val name = id.substringAfterLast('/')
        state.value = State(true, "Looking: $name is being loaded…")
        AppScope.launch(Dispatchers.IO) {
            val lines = ArrayList<String>()
            val t0 = System.currentTimeMillis()
            val text = try {
                val c = st.client()
                // Not into models being rearranged, nor while a model is writing: as every load of the app's.
                RoomHold.awaitSwap()
                NpuGate.awaitQuiet(id)
                val r = c.look("/api/v1/models/${c.quote(id)}/launch/stream", JSONObject().put("model_id", id), 420, { stop }) { line ->
                    lines.add(line)
                    state.value = State(true, "Looking: ${lines.count { it.isNotBlank() }} line(s) so far…")
                }
                TiinyApi.invalidate()
                val loaded = runCatching { id in Tools.readyIds(c) }.getOrNull()
                report(name, r.code, r.type, r.error, lines, (System.currentTimeMillis() - t0) / 1000, stop, loaded)
            } catch (e: Exception) {
                "Load stream look, $name: broke off after ${(System.currentTimeMillis() - t0) / 1000} s (${e.message ?: e.javaClass.simpleName}). " +
                    "${lines.count { it.isNotBlank() }} line(s) had come." + (if (lines.any { it.isNotBlank() }) "\n" + lines.filter { it.isNotBlank() }.take(LINES).joinToString("\n") { shown(it) } else "")
            }
            ApiLog.add(text, "Test")
            state.value = State(false, text.lineSequence().first().removePrefix("Load stream look, ").take(120), text)
        }
    }
}

/** Test → Load stream look: the model to load, the button, and what came. */
@Composable
internal fun LoadStreamSection(s: UiState, st: StudioViewModel) {
    val look by LoadStreamLook.state.collectAsState()
    Explain("Loads one model by the Tiiny's streaming load route and writes what the Tiiny sends to the log, as it came. The app doesn't use this route yet: what it sends isn't documented, and this look is how to find out. " +
        "Pick a small model that isn't loaded. It stays loaded afterwards; unload it in Models. Then share the log.")
    // Not loaded, the smallest first: a small one loads in seconds and takes little room.
    val choices = remember(s.models) { s.models.filter { !it.running && it.status != "loading" }.sortedWith(compareBy({ it.npuUsage ?: 100.0 }, { it.name.lowercase() })) }
    var picked by remember { mutableStateOf("") }
    val id = picked.takeIf { p -> choices.any { it.id == p } } ?: choices.firstOrNull()?.id.orEmpty()
    if (choices.isEmpty()) Text("Every installed model is loaded: unload one in Models to look.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    else SettingDropdown("Model", choices.map { it.id to (it.name + (it.npuUsage?.let { u -> " · ${u.toInt()}% NPU" } ?: "")) }, id) { picked = it }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        OutlinedButton(onClick = { LoadStreamLook.run(st, id) }, enabled = id.isNotEmpty() && !look.running && s.device == DeviceState.ONLINE,
            modifier = Modifier.whyOff(off((s.device != DeviceState.ONLINE) to WhyOff.TIINY, look.running to "The look is running: wait until it's done.", id.isEmpty() to "No model to load: every installed one is loaded."))) {
            BtnLabel(if (look.running) "Looking…" else "Look at the load stream", symbol = SIGN_LOOK, tag = if (look.running) "Looking" else null,
                note = "Loads the chosen model by the Tiiny's streaming route and writes what it sends to the log. The model stays loaded")
        }
        if (look.running) StopButton({ LoadStreamLook.stop() }, Modifier.padding(start = 8.dp), note = "Stops reading the stream; the log says what had come and whether the model got loaded")
    }
    if (look.running) Text(look.summary, style = MaterialTheme.typography.bodySmall)
    if (look.text.isNotBlank()) SelectionContainer {
        Column { Text(look.text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
    }
}
