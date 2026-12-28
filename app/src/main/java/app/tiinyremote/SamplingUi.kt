package app.tiinyremote

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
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
            // The values you typed before (kept in their own slot); none yet: starts from what's set now.
            else -> Sampling.slot(m.id) ?: own ?: Sampling.LONG.copy(longOnly = false)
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
                Sampling.Own(Sampling.temp(t), Sampling.temp(a), p.coerceIn(0.0, 2.0), o.longOnly).let { keep(it); Sampling.keepSlot(m.id, it) }
            }
            // ↺ at the left of each box: that value back to the long-task profile's (0.93, 0.7, 0.5).
            // [kept]: what a number outside the range is kept as, said right under its box (5.8.34 said it below all
            // three, where the keyboard covered it).
            @Composable
            fun box(value: String, label: String, standard: Double, kept: (Double) -> Double, set: (String) -> Unit) = Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.IconButton(
                        onClick = { set(Sampling.num(standard)); save() }, enabled = value != Sampling.num(standard),
                        modifier = Modifier.whyOff(off((value == Sampling.num(standard)) to "It is at ${Sampling.num(standard)}, the long-task value, already.")).hint("Back to ${Sampling.num(standard)}, the long-task value"),
                    ) { SignText("↺", color = if (value != Sampling.num(standard)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)) }
                    androidx.compose.foundation.layout.Box(Modifier.weight(1f)) { Field(value, { set(number(it)); save() }, label) }
                }
                value.toDoubleOrNull()?.takeIf { kept(it) != it }?.let {
                    Text("Outside the range: kept as ${Sampling.num(kept(it))}.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(start = 48.dp))
                }
            }
            box(think, "Temperature while thinking (0.05 to 2)", Sampling.LONG.think, { Sampling.temp(it) }) { think = it }
            box(answer, "Temperature for the answer (0.05 to 2)", Sampling.LONG.answer, { Sampling.temp(it) }) { answer = it }
            box(penalty, "Penalty for the one try after a loop (0 to 2)", Sampling.LONG.penalty, { it.coerceIn(0.0, 2.0) }) { penalty = it }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Only for long tasks", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(Space.section))
            Switch(checked = o.longOnly, onCheckedChange = { on -> o.copy(longOnly = on).let { keep(it); if (preset == "own") Sampling.keepSlot(m.id, it) } })
        }
    }
    Explain("Temperature is how freely the model picks its next word: higher is looser (more ways tried, more slips), lower is " +
        "tighter (steadier, but more likely to go round in circles while thinking). A round that thinks gets the thinking " +
        "temperature, a round that only answers the answer one (a request carries one temperature). The penalty is used for " +
        "the one try after the app caught the model in a loop: it makes words already used less likely (0: none). \"Only for " +
        "long tasks\" on: these values count for Automate, Code's Build and jobs on the NAS, and chats keep the model card's; " +
        "off: they count everywhere. ↺ sets a box back to the long-task value. Tests → Temperature test measures what it does " +
        "on your Tiiny.")
}
