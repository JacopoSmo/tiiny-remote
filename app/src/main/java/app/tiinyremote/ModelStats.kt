package app.tiinyremote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.util.Locale

/**
 * 📊 A model's statistics (Models, beside ✎ Rename): how it did, from what the app has kept. ⓘ says what the model is;
 * this says how it ran here: your chats, the speed, quality and decision tests, NPU faults, and how often it was used.
 */
object ModelStatsMath {
    /** The same model, whether named with or without its owner ("org/name" or "name"). */
    fun same(a: String, b: String) = a.isNotBlank() && b.isNotBlank() && (a == b || a.substringAfterLast('/') == b.substringAfterLast('/'))

    fun n1(v: Double) = if (v.isNaN()) "—" else String.format(Locale.ROOT, "%.1f", v)
    fun date(ms: Long): String = java.text.SimpleDateFormat("d MMM", Locale.ENGLISH).format(java.util.Date(ms))
}

@Composable
fun ModelStatsDialog(m: ModelInfo, st: StudioViewModel, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val speeds by st.tests.speedHistory.collectAsState()
    val quality by st.tests.qualityHistory.collectAsState()
    val decisions by st.tests.decisionHistory.collectAsState()
    val chats by st.chatSpeeds.collectAsState()
    val faults = remember { FaultLog.all(ctx) }
    val uses = remember { LoadAhead.uses(ctx) }
    fun mine(name: String) = ModelStatsMath.same(m.id, name)
    val lines = remember(speeds, quality, decisions, chats) {
        buildList<Pair<String, String>> {
            // Your chats
            ChatStats.of(chats.filter { mine(it.model) }.map { it.copy(model = m.id) }).firstOrNull()?.let { c ->
                add("Your chats" to "${c.answers} answers · ${ModelStatsMath.n1(c.alone)} t/s alone · first word after ${ModelStatsMath.n1(c.firstWord)} s")
            }
            // Speed tests: as the main model, the last ones in order (a trend), and as a helper.
            val asBig = speeds.filter { mine(it.big) }.sortedBy { it.at }
            if (asBig.isNotEmpty()) add(
                "Speed tests" to "${asBig.size} as the main model; last ${ModelStatsMath.n1(asBig.last().bigRate)} t/s (${ModelStatsMath.date(asBig.last().at)})" +
                    (if (asBig.size > 1) "; the last ones: " + asBig.takeLast(5).joinToString(" → ") { ModelStatsMath.n1(it.bigRate) } else ""),
            )
            val asSmall = speeds.filter { mine(it.small) }.sortedBy { it.at }
            if (asSmall.isNotEmpty()) add("As a helper" to "${asSmall.size} speed tests; last ${ModelStatsMath.n1(asSmall.last().smallRate)} t/s")
            // Quality: the newest grade, and its place among the models graded in the same set.
            quality.filter { mine(it.model) && !it.average.isNaN() }.maxByOrNull { it.at }?.let { q ->
                val newestPerModel = quality.filter { it.set == q.set && !it.average.isNaN() }.groupBy { it.model.substringAfterLast('/') }.mapValues { (_, l) -> l.maxBy { it.at }.average }
                val place = newestPerModel.values.sortedDescending().indexOf(q.average) + 1
                add("Quality" to "${ModelStatsMath.n1(q.average)}/10 (${ModelStatsMath.date(q.at)}); place $place of ${newestPerModel.size} in that set")
            }
            // Decisions: right answers, and the place among the models tested.
            decisions.filter { mine(it.id) }.maxByOrNull { it.at }?.let { d ->
                val best = decisions.groupBy { it.id.substringAfterLast('/') }.mapValues { (_, l) -> l.maxBy { it.at }.let { r -> if (r.asked > 0) r.right.toDouble() / r.asked else 0.0 } }
                val mineShare = if (d.asked > 0) d.right.toDouble() / d.asked else 0.0
                add("Decision test" to "${d.right}/${d.asked} right (${ModelStatsMath.date(d.at)}); place ${best.values.sortedDescending().indexOf(mineShare) + 1} of ${best.size}")
            }
            // NPU faults while it was on the Tiiny.
            val f = faults.filter { fl -> fl.models.any { mine(it) } }
            add(
                "NPU faults" to if (f.isEmpty()) "none noted" else "${f.size}, the last on ${ModelStatsMath.date(f.maxOf { it.at })}" +
                    (f.mapNotNull { it.temp.takeIf { t -> !t.isNaN() } }.maxOrNull()?.let { "; hottest then ${Math.round(it)} °C" } ?: ""),
            )
            // Use: hours it was used in the last four weeks (Load ahead's record keeps that long, at most one per hour).
            val since = System.currentTimeMillis() - LoadAheadMath.WINDOW_DAYS * 86_400_000L
            val hours = uses.count { mine(it.model) && it.at >= since }
            add("Used" to if (hours == 0) "not in the last ${LoadAheadMath.WINDOW_DAYS} days" else "in $hours hour${if (hours == 1) "" else "s"} of the last ${LoadAheadMath.WINDOW_DAYS} days")
        }
    }
    ScaledAlertDialog(
        onDismissRequest = onClose,
        title = { ClosableTitle(onClose) { SignText("📊 ${m.name}") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((k, v) in lines) Column {
                    Text(k, style = MaterialTheme.typography.labelLarge)
                    Text(v, style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    "From what this app kept: the tests (Test), your chats, NPU faults and Load ahead's record of use. Tokens per model: 📊 Tiiny stats in Activity.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {},
    )
}
