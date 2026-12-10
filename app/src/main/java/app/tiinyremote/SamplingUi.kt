package app.tiinyremote

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Models → ⓘ → Sampling: the model card's values, the long-task profile, or your own (5.8.27). */
@Composable
internal fun SamplingBlock(m: ModelInfo) {
    var own by remember(m.id) { mutableStateOf(Sampling.own(m.id)) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // Sent to the NAS agent a moment after the last change (its jobs use the same values); quietly, if it's away.
    var changed by remember(m.id) { mutableStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(changed) {
        if (changed == 0) return@LaunchedEffect
        kotlinx.coroutines.delay(1500)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { NasAgent.push(ctx) } }
        changed = 0
    }
    // Closed within that moment: sent all the same.
    androidx.compose.runtime.DisposableEffect(m.id) {
        onDispose { if (changed != 0) AppScope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { NasAgent.push(ctx.applicationContext) } } }
    }
    fun keep(o: Sampling.Own?) { own = o; Sampling.set(m.id, o); changed++ }
    // What was chosen, kept by itself: own values that happen to equal the profile stay "Own values".
    var preset by remember(m.id) { mutableStateOf(when (own) { null -> "card"; Sampling.LONG -> "long"; else -> "own" }) }
    Text("Sampling", style = MaterialTheme.typography.titleSmall)
    SettingDropdown(
        "", listOf(
            "card" to "Model card" + if (m.id.contains("qwen", ignoreCase = true)) " (thinking 0.6 · answer 0.7)" else " (the Tiiny's own values)",
            "long" to "Long tasks (thinking 0.93 · answer 0.7)",
            "own" to "Own values",
        ), preset,
    ) {
        preset = it
        keep(when (it) {
            "card" -> null
            "long" -> Sampling.LONG
            else -> own ?: Sampling.LONG.copy(longOnly = false) // starts from what's set now
        })
    }
    val o = own
    if (o != null) {
        if (preset == "own") {
            var think by remember(m.id) { mutableStateOf(Sampling.num(o.think)) }
            var answer by remember(m.id) { mutableStateOf(Sampling.num(o.answer)) }
            var penalty by remember(m.id) { mutableStateOf(Sampling.num(o.penalty)) }
            fun number(s: String) = s.filter { ch -> ch.isDigit() || ch == '.' }.take(4)
            fun save() {
                val t = think.toDoubleOrNull() ?: return
                val a = answer.toDoubleOrNull() ?: return
                val p = penalty.toDoubleOrNull() ?: return
                keep(Sampling.Own(Sampling.temp(t), Sampling.temp(a), p.coerceIn(0.0, 2.0), o.longOnly))
            }
            Field(think, { think = number(it); save() }, "Temperature while thinking (0.05 to 2)")
            Field(answer, { answer = number(it); save() }, "Temperature for the answer (0.05 to 2)")
            Field(penalty, { penalty = number(it); save() }, "Penalty for the one try after a loop (0 to 2)")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Only for long tasks", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(10.dp))
            Switch(checked = o.longOnly, onCheckedChange = { keep(o.copy(longOnly = it)) })
        }
    }
    Explain("Higher is looser, lower is tighter. A round that thinks gets the thinking temperature, a round that only answers the " +
        "answer one (a request carries one temperature). Long tasks: Automate, Code's Build, jobs on the NAS. " +
        "Test → Temperature test measures what it does on your Tiiny.")
}
