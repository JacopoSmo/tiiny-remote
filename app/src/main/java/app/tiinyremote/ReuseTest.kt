package app.tiinyremote

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Tests → Reuse check (5.8.89): how much of a long prompt the Tiiny doesn't read again when the next request begins
 * the same. A long chat, a project's files or a big document are sent again with every question; where the Tiiny
 * reuses what it read, the answer starts sooner. The measurement is the Temperature test's (its notes of about 20,000
 * characters, and the Tiiny's own count "cached of prompt tokens"), run alone: two short requests without thinking,
 * the same beginning, another question. A stamp of its own before the notes makes the first request a fresh one.
 */
object ReuseTest {
    const val Q1 = "Which day does the delivery for stand 7 come on? Answer with the number only."
    const val Q2 = "How many crates come for stand 12? Answer with the number only."

    /** One model measured on the phone (it must be loaded). */
    fun measure(c: DeviceClient, m: ModelInfo, stopped: () -> Boolean, step: (String) -> Unit): ReuseRecord {
        val began = System.currentTimeMillis()
        val head = "Run $began. " + TempTest.filler() + "\n\n"
        step("the first request")
        val a = TempTest.plain(c, m, head + Q1, stopped)
        if (a.why != null) throw MediaException(a.why)
        if (stopped()) throw MediaException("stopped")
        step("the second request")
        val b = TempTest.plain(c, m, head + Q2, stopped)
        if (b.why != null) throw MediaException(b.why)
        return ReuseRecord(System.currentTimeMillis(), m.id, m.name, StateLine.tiinyOs.orEmpty(), "phone", b.prompt, b.cached, a.seconds, b.seconds, (System.currentTimeMillis() - began) / 1000.0)
    }

    /** What the NAS agent needs to ask exactly as the app does (agent 2.9.32). */
    fun spec(models: List<ModelInfo>): JSONObject = JSONObject()
        .put("models", JSONArray(models.map { JSONObject().put("id", it.id).put("name", it.name) }))
        .put("filler", TempTest.filler()).put("q1", Q1).put("q2", Q2)

    fun fromNas(res: JSONObject, at: Long): List<ReuseRecord> {
        val a = res.optJSONArray("results") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optString("error").isBlank() }.map { o ->
            ReuseRecord(at, o.optString("id"), o.optString("name"), OsSeen.of(res, at), "nas", o.optInt("prompt"), o.optInt("cached"),
                o.optDouble("cold_s"), o.optDouble("warm_s"), o.optDouble("took"))
        }
    }

    fun failedOnNas(res: JSONObject): String {
        val a = res.optJSONArray("results") ?: return ""
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optString("error").isNotBlank() }
            .joinToString("; ") { "${it.optString("name")}: ${it.optString("error")}" }
    }

    fun summary(list: List<ReuseRecord>): String = if (list.isEmpty()) "Reuse check: no model was checked." else
        "Reuse check of ${count(list.size, "model")}:\n" + list.joinToString("\n") { it.line() }
}

/** One model's reuse: of [prompt] tokens the second request read, [cached] were reused; the two requests' seconds. */
data class ReuseRecord(
    val at: Long, val id: String, val name: String, val os: String, val by: String,
    val prompt: Int, val cached: Int, val coldS: Double, val warmS: Double, val took: Double = Double.NaN,
) {
    /** Percent of the second request's prompt that wasn't read again; NaN: the Tiiny gave no count. */
    val pct: Double get() = if (prompt <= 0) Double.NaN else cached * 100.0 / prompt

    /** Seconds the second request was quicker than the first (negative: slower). */
    val saved: Double get() = coldS - warmS

    fun line(): String = "$name: " + (if (pct.isNaN()) "the Tiiny gave no count of reused tokens" else "${Math.round(pct)}% of the prompt reused ($cached of $prompt tokens)") +
        (if (coldS.isNaN() || warmS.isNaN()) "" else "; first request ${Math.round(coldS)} s, again ${Math.round(warmS)} s")

    fun json(): JSONObject = JSONObject().put("at", at).put("id", id).put("name", name).put("os", os).put("by", by).put("prompt", prompt).put("cached", cached)
        .putNum("cold_s", coldS).putNum("warm_s", warmS).putNum("took", took)

    companion object {
        fun from(o: JSONObject) = ReuseRecord(
            o.optLong("at"), o.optString("id"), o.optString("name"), o.optString("os"), o.optString("by", "phone").ifBlank { "phone" },
            o.optInt("prompt"), o.optInt("cached"), o.optDouble("cold_s"), o.optDouble("warm_s"), o.optDouble("took"),
        )
    }
}

@Composable
internal fun ReuseSection(s: UiState, st: StudioViewModel) {
    val ctx = LocalContext.current
    val t = st.tests
    val nasReady = remember(s.settings) { NightShift.ready(ctx) }
    val nas = TestWhere.nas("reuse", nasReady) // "Runs on" (5.8.90): the NAS agent unless the phone was chosen
    val running by t.reuse.collectAsState()
    val history by t.reuseHistory.collectAsState()
    val testing = isRunning(running)
    val candidates = s.models.filter { it.isChat }.sortedBy { it.name.lowercase() }
    val osNow = StateLine.tiinyOs.orEmpty()
    val tested = remember(history, osNow) { history.filter { it.os == osNow }.map { it.id }.toSet() }
    Explain("A long chat, a project's files or a big document go to the model again with every question. Where the Tiiny reuses what " +
        "it has read, the answer starts sooner. This asks each ticked model twice with the same long beginning and says how " +
        "much of it wasn't read again, and what that saved.")
    val pick = rememberPicked(t, "reuse", candidates) { candidates.filter { it.running }.take(1) }
    val chosen = candidates.filter { it.id in pick.ids }
    RunsOnChoice("reuse", "Reuse check", nasReady)
    PickModels(
        pick, candidates, "Models to check", "Choose which models are checked", locked = testing && !nas,
        marks = listOf("✓" to "checked on this TiinyOS", "?" to "not yet", "☑" to "chosen", "●" to "loaded"),
        ways = listOf(PickWay("Not checked on this TiinyOS yet") { candidates.filter { it.id !in tested } }),
    ) { m, on -> MarkedModel(m.id in tested, on, (if (m.running) "● " else "") + m.name) }
    StaleNote(s, t, "reuse")
    Text(
        if (chosen.isEmpty()) "Pick the models to check. Each is loaded in turn; your models are loaded back at the end."
        else (if (nas) "On the NAS: each" else "Each") + " model is loaded in turn; your models are loaded back at the end. " +
            TestTime.models(ctx, "reuse", chosen.map { it.id }).said() + ".",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    var stats by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    TestStart(
        "Reuse check: " + count(chosen.size, "model"), testing, off((!nas && s.device != DeviceState.ONLINE) to WhyOff.TIINY, chosen.isEmpty() to "Pick models first."), "Asks each model twice with the same long beginning and reads how much the Tiiny reused",
        onStart = { if (nas) t.reuseOnNas(chosen, night = false) else t.phoneStart("The reuse check") { t.reuseBatch(chosen) } },
        what = "the reuse check", stop = "Models already through stay in 📊 Statistics; the one it is on isn't kept. Models loaded before are loaded back.", onStop = { t.stopReuseTest() },
        stats = "All reuse results so far, by model", onStats = { stats = true }, info = "What the reuse check does", onInfo = { info = true },
    ) { TonightButton(onClick = { t.reuseOnNas(chosen, night = true) }, enabled = chosen.isNotEmpty(), whyNot = "Pick models first.") }
    TestLine(running, st, "reuse", bar = true)
    if (stats) ReuseStatsDialog(st) { stats = false }
    if (info) ReuseInfo { info = false }
}

/** 📊 Reuse statistics: each model's newest result per TiinyOS service version. */
@Composable
internal fun ReuseStatsDialog(st: StudioViewModel, onClose: () -> Unit) {
    val all0 by st.tests.reuseHistory.collectAsState()
    val shown = shownModels(st)
    val all = all0.filter { shown.shows(it.id, it.name) }
    val rows = all.groupBy { it.id to it.os }.values.map { l -> l.maxBy { it.at } }.sortedWith(compareBy<ReuseRecord> { it.name.lowercase() }.thenByDescending { it.at })
    val fmt = java.time.format.DateTimeFormatter.ofPattern(DAY_TIME, SCREEN)
    fun secs(v: Double) = if (v.isNaN()) "—" else "${Math.round(v)} s"
    StatsWindow("Reuse statistics", st, shown, onClose, all.isNotEmpty(), { rows.joinToString("\n") { it.line() } }, { st.tests.clearReuseHistory() }) {
        if (all.isEmpty()) Text("No reuse check yet: pick models above and tap Reuse check.", style = MaterialTheme.typography.bodyMedium)
        else StatsTable(
            "By model and TiinyOS service version", rows,
            listOf(
                StatCol<ReuseRecord>("Model", { it.name }, cap = NAME_CAP),
                StatCol("Reused", { if (it.pct.isNaN()) "—" else "${Math.round(it.pct)}%" }, { it.pct.takeIf { v -> !v.isNaN() } }),
                StatCol("Tokens", { if (it.prompt <= 0) "—" else "${it.cached}/${it.prompt}" }),
                StatCol("First", { secs(it.coldS) }, { it.coldS.takeIf { v -> !v.isNaN() } }, higherBetter = false),
                StatCol("Again", { secs(it.warmS) }, { it.warmS.takeIf { v -> !v.isNaN() } }, higherBetter = false),
                StatCol("Saved", { secs(it.saved) }, { it.saved.takeIf { v -> !v.isNaN() } }),
                StatCol("Took", { TestTime.took(it.took) }),
                StatCol("Service", { it.os.ifBlank { "?" } }),
                StatCol("When", { java.time.Instant.ofEpochMilli(it.at).atZone(java.time.ZoneId.systemDefault()).format(fmt) }),
                StatCol("Where", { if (it.by == "nas") "NAS" else "Phone" }),
            ),
            listOf(
                StatSort("Model", compareBy<ReuseRecord> { it.name.lowercase() }.thenByDescending { it.at }),
                StatSort("Newest", compareByDescending<ReuseRecord> { it.at }),
            ),
        )
        MarksKey("🏆" to "the best of a column", "—" to "not measured", "?" to "TiinyOS service version not known")
        Explain("One row per model and TiinyOS service version. Reused: the share of the second request's prompt the Tiiny didn't " +
            "read again (Tokens: reused of all). First and Again: the seconds of the first request and of the second with " +
            "the same beginning. Saved: the difference. Reuse depends on the Tiiny's software, so check again after a " +
            "TiinyOS update.")
    }
}

/** ⓘ What the reuse check does. */
@Composable
internal fun ReuseInfo(onClose: () -> Unit) {
    InfoWindow("What the reuse check does", onClose) {
        Text("Why", style = MaterialTheme.typography.titleSmall)
        Text("Every question in a long chat sends the whole chat again, and a project sends its files again. A model reads " +
            "that before it writes a word. Where the Tiiny keeps what it read for the same beginning, only the new part " +
            "is read, and the answer starts sooner.", style = MaterialTheme.typography.bodyMedium)
        Text("What each model is asked", style = MaterialTheme.typography.titleSmall)
        Text("Two short questions after the same notes of about 20,000 characters, without thinking:", style = MaterialTheme.typography.bodyMedium)
        Text("\"${ReuseTest.Q1}\"\n\"${ReuseTest.Q2}\"", style = MaterialTheme.typography.bodySmall)
        Text("The first request reads everything: a stamp before the notes makes sure nothing of it was read before. The " +
            "second begins the same; the Tiiny itself counts how many of its prompt tokens it reused.", style = MaterialTheme.typography.bodyMedium)
        Text("What the result says", style = MaterialTheme.typography.titleSmall)
        Text("A high share with a clearly shorter second request: long chats and projects stay quick with this model. A low " +
            "share: every question pays for the whole text again. The Temperature test measures the same for its split " +
            "requests; this check does it alone, in two requests.", style = MaterialTheme.typography.bodyMedium)
    }
}
