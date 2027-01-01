package app.tiinyremote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * 📊 A model's statistics (Models, beside ✎ Rename): how it did, from what the app has kept. ⓘ says what the model is;
 * this says how it ran here: your chats, the speed, quality and decision tests, NPU faults, and how often it was used.
 */
object ModelStatsMath {
    /** The same model, whether named with or without its owner ("org/name" or "name"). */
    fun same(a: String, b: String) = a.isNotBlank() && b.isNotBlank() && (a == b || a.substringAfterLast('/') == b.substringAfterLast('/'))

    fun n1(v: Double) = app.tiinyremote.n1(v)
    fun date(ms: Long): String = java.text.SimpleDateFormat("d MMM", SCREEN).format(java.util.Date(ms))
}

@Composable
fun ModelStatsDialog(m: ModelInfo, st: StudioViewModel, installedModels: List<ModelInfo>, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val speeds by st.tests.speedHistory.collectAsState()
    val quality by st.tests.qualityHistory.collectAsState()
    val decisions by st.tests.decisionHistory.collectAsState()
    val chats by st.chatSpeeds.collectAsState()
    val faults = remember { FaultLog.all(ctx) }
    val uses = remember { LoadAhead.uses(ctx) }
    fun mine(name: String) = ModelStatsMath.same(m.id, name)
    val lines = remember(speeds, quality, decisions, chats, installedModels) {
        buildList<Pair<String, String>> {
            // Your chats
            ChatStats.of(chats.filter { mine(it.model) }.map { it.copy(model = m.id) }).firstOrNull()?.let { c ->
                add("Your chats" to "${count(c.answers, "answer")} · ${ModelStatsMath.n1(c.alone)} t/s alone · first word after ${ModelStatsMath.n1(c.firstWord)} s")
            }
            // Speed tests: as the main model, the last ones in order (a trend), and as a helper.
            val asBig = speeds.filter { mine(it.big) }.sortedBy { it.at }
            if (asBig.isNotEmpty()) {
                val rates = asBig.map { it.bigRate }.filter { !it.isNaN() }
                add(
                    "Speed tests" to "${asBig.size} as the main model · on average ${ModelStatsMath.n1(if (rates.isEmpty()) Double.NaN else rates.average())} t/s · " +
                        "last ${ModelStatsMath.n1(asBig.last().bigRate)} t/s (${ModelStatsMath.date(asBig.last().at)})" +
                        (if (asBig.size > 1) " · the last ones: " + asBig.takeLast(5).joinToString(" → ") { ModelStatsMath.n1(it.bigRate) } else ""),
                )
            }
            val asSmall = speeds.filter { mine(it.small) }.sortedBy { it.at }
            if (asSmall.isNotEmpty()) add("As a helper" to "${count(asSmall.size, "speed test")} · last ${ModelStatsMath.n1(asSmall.last().smallRate)} t/s")
            // Quality: one line per set, as in Quality statistics (Quick check, Reference, the Quality sets): the newest
            // grade, and its place among the installed models graded in that set.
            // Installed now: from the Tiiny's own list (the Tests page's list may not be read yet).
            val names = installedModels.flatMap { listOf(it.id, it.id.substringAfterLast('/'), it.name) }.map { it.lowercase() }.toSet()
            val installed: (String) -> Boolean = { n -> n.lowercase() in names || n.substringAfterLast('/').lowercase() in names }
            for (set in st.tests.statSets()) {
                val inSet = quality.filter { it.set == set.id && !it.average.isNaN() && installed(it.model) }
                val q = inSet.filter { mine(it.model) }.maxByOrNull { it.at } ?: continue
                val newest = inSet.groupBy { it.model.substringAfterLast('/') }.mapValues { (_, l) -> l.maxBy { it.at }.average }
                val place = newest.values.sortedDescending().indexOf(q.average) + 1
                add(set.title.substringBefore(" (") to "${ModelStatsMath.n1(q.average)}/10 (${ModelStatsMath.date(q.at)}) · place $place of ${newest.size}")
            }
            // The Science test: right of counted too (5.9.1: it stood as a grade of 10 with a place).
            ScienceMath.rows(quality.filter { mine(it.model) }).maxByOrNull { it.at }?.let { r ->
                add("Science test" to "${ScienceMath.rightSaid(r)} (${ModelStatsMath.date(r.at)})")
            }
            // The Truth test (5.8.161): right of counted, newest result.
            TruthMath.rows(quality.filter { mine(it.model) }).maxByOrNull { it.at }?.let { r ->
                add("Truth test" to "${r.right} right of ${r.counted} counted (${ModelStatsMath.date(r.at)})")
            }
            // Decisions: right answers, and the place among the installed models tested.
            decisions.filter { mine(it.id) }.maxByOrNull { it.at }?.let { d ->
                val best = decisions.filter { installed(it.id) }.groupBy { it.id.substringAfterLast('/') }.mapValues { (_, l) -> l.maxBy { it.at }.let { r -> if (r.asked > 0) r.right.toDouble() / r.asked else 0.0 } }
                val mineShare = if (d.asked > 0) d.right.toDouble() / d.asked else 0.0
                if (mineShare !in best.values) return@let add("Decision test" to "${d.right}/${d.asked} right (${ModelStatsMath.date(d.at)})")
                add("Decision test" to "${d.right}/${d.asked} right (${ModelStatsMath.date(d.at)}) · place ${best.values.sortedDescending().indexOf(mineShare) + 1} of ${best.size}")
            }
            // NPU faults while it was on the Tiiny.
            val f = faults.filter { fl -> fl.models.any { mine(it) } }
            add(
                "NPU faults" to if (f.isEmpty()) "none noted" else "${f.size} · the last on ${ModelStatsMath.date(f.maxOf { it.at })}" +
                    (f.mapNotNull { it.temp.takeIf { t -> !t.isNaN() } }.maxOrNull()?.let { " · hottest then ${Math.round(it)} °C" } ?: ""),
            )
            // Use: hours it was used in the last four weeks (Load ahead's record keeps that long, at most one per hour).
            val since = System.currentTimeMillis() - LoadAheadMath.WINDOW_DAYS * 86_400_000L
            val hours = uses.count { mine(it.model) && it.at >= since }
            Ratings.said(ctx, m.id)?.let { add("Your marks" to "$it (👍 👎 under what it made)") }
            add("Used" to if (hours == 0) "not in the last ${LoadAheadMath.WINDOW_DAYS} days" else "in ${count(hours, "hour")} of the last ${LoadAheadMath.WINDOW_DAYS} days")
        }
    }
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        title = { ClosableTitle(onClose) { SignText("📊 ${m.name}") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                for ((k, v) in lines) Column {
                    Text(k, style = MaterialTheme.typography.labelLarge)
                    Text(v, style = MaterialTheme.typography.bodySmall)
                }
                Explain("From what this app kept: the tests (Tests), your chats, NPU faults and Load ahead's record of use. Tokens per model: 📊 Tiiny stats in Activity.")
            }
        },
        confirmButton = {},
    )
}
