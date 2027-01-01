package app.tiinyremote

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * The thin moving stripe along the bottom edge of what is being made right now (5.8.159): an answer in Chat or Code
 * while it is thought about, searched for or written, a translation while it is worked on. It says only that things
 * are moving; how far along they are isn't known (nobody knows how long an answer gets). Create has its own bar,
 * which does know.
 */
@Composable
internal fun LiveStripe(modifier: Modifier = Modifier) {
    androidx.compose.material3.LinearProgressIndicator(
        modifier = modifier.fillMaxWidth().height(2.dp),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
        trackColor = androidx.compose.ui.graphics.Color.Transparent,
    )
}

/**
 * The waiting line (5.8.28): what is at work on the Tiiny right now that a new request would disturb, in words
 * ("the speed test", "the NAS's job …"), or null. While there is something, Send in Chat, Code and Translate puts
 * the message in a waiting line above the input instead of sending it into the test or job; it goes out by itself
 * when that's done, "Send now" sends it anyway, ✕ takes it back.
 *
 * [chat]: the chat asking (its own answer under way isn't a reason; another chat's is). [code]: asked from Code (its
 * own work isn't a reason).
 */
@Composable
internal fun waitReason(st: StudioViewModel, chat: String? = null, code: Boolean = false): String? {
    val t = st.tests
    val speed by t.speed.collectAsState()
    val quality by t.quality.collectAsState()
    val science by t.science.collectAsState()
    val truth by t.truth.collectAsState()
    val decision by t.decision.collectAsState()
    val temp by t.temperature.collectAsState()
    val queue by st.nasQueue.collectAsState()
    val job by st.job.collectAsState()
    val chats by st.busyChats.collectAsState()
    // The phone's own requests in flight (Code's work, say), looked at once a second: they aren't a flow.
    val coding by produceState(false, code) {
        while (!code) {
            value = Work.now().any { it.what.startsWith("Code:") }
            kotlinx.coroutines.delay(1_000)
        }
    }
    // The NAS's job from a queue read in the last 5 minutes only (asked again as the queue or the seconds change).
    val nasJob by produceState<String?>(null, queue) {
        while (true) {
            value = st.nasRunningNow()?.title
            kotlinx.coroutines.delay(5_000)
        }
    }
    fun on(v: String?) = v?.startsWith("Testing") == true
    return when {
        on(speed) -> "the speed test"
        on(quality) -> "the quality test"
        on(science) -> "the science test" // 5.8.165: each by its own line (a run on the phone or one followed on the NAS)
        on(truth) -> "the truth test"
        on(decision) -> "the decision test"
        on(temp) -> "the temperature test"
        job?.running == true -> "what Create is making"
        chats.any { it != chat } -> if (chat == null) "the answer under way in Chat" else "the answer under way in another chat"
        coding -> "the work under way in Code"
        else -> nasJob?.let { "the NAS's job \"${it.take(40)}\"" }
    }
}

/**
 * The line above the input while a message waits: what for, [nowText] (send it anyway; left out with [canNow] false:
 * a chat can't take a second message while its own answer is being written) and ✕ (take it back).
 * [nowText] asks first (5.8.55): beside a running job a request may get no answer in time, and it slows that job
 * (17 Dec: a translation beside an image timed out after 10 minutes, and the image wasn't done after 17).
 */
@Composable
internal fun WaitingLine(why: String, what: String = "It goes out", nowText: String = "Send now", canNow: Boolean = true, onNow: () -> Unit, onCancel: () -> Unit) {
    var ask by remember { mutableStateOf(false) }
    Column(Modifier.padding(top = 4.dp)) {
        SignText(
            "⏳ Waiting for: $why. $what when that's done (while the app is open).",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onCancel) { BtnLabel("Cancel", symbol = "✕", note = "Stop waiting; your text stays in the box") }
            if (canNow) TextButton(onClick = { ask = true }) { BtnLabel(nowText, symbol = "⏩", note = "Don't wait: do it now, beside what's running (asks first: it may time out, both get slower, and a test's times are off)") }
        }
    }
    if (ask) ScaledAlertDialog(
        onDismissRequest = { ask = false },
        title = { Text("Start beside what's running?") },
        text = { Text(waitNowWarning(why)) },
        confirmButton = {
            // buttons A–Z: one word is handed in, so the two are put in order when drawn (5.8.111).
            for (now in if (nowText.lowercase() < "keep waiting") listOf(true, false) else listOf(false, true)) {
                if (now) TextButton(onClick = { ask = false; onNow() }) { BtnLabel(nowText, symbol = "⏩", note = "Start it now, beside what's running") }
                else TextButton(onClick = { ask = false }) { BtnLabel("Keep waiting", symbol = "⏳", note = "It starts by itself when that's done") }
            }
        },
    )
}

/** The warning before a request starts beside [why] (what has the Tiiny now, in words). */
internal fun waitNowWarning(why: String): String =
    "The Tiiny is busy with ${why.trim().trimEnd('.')}. Started now, this may get no answer in time and fail, and it slows that work too; a test's times would be off. Waiting is the safe choice: it starts by itself when that's done."

/**
 * A helper job at work (Translate, tags, lyrics, a clip's or photo's text, Improve): what it does, and the red ■ Stop
 * (5.8.83: these had none). Speaking has its own Stop, which keeps the translation. Nothing while no helper runs.
 */
@Composable
internal fun HelperLine(st: StudioViewModel, modifier: Modifier = Modifier, only: String? = null) {
    val what by st.helper.collectAsState()
    val w = what ?: return
    // On Create it stands right under the button that started the step (5.8.84), each showing only its own: at the
    // run button, lower down, it was off the screen on a wide phone.
    if (only != null && !w.startsWith(only) && w != "Stopping…") return
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        androidx.compose.material3.CircularProgressIndicator(Modifier.padding(end = Space.gap).size(14.dp), strokeWidth = 2.dp)
        Text(w, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        when {
            w.startsWith("Speaking") -> TextButton(onClick = { st.stopTranslateSpeaking() }) { BtnLabel("Stop", symbol = "■", note = "Stop saying it; what was written stays") }
            w != "Stopping…" -> StopAsking("this step", "Nothing of it is kept. Models unloaded for it are loaded back.", onStop = { st.stopHelper() })
        }
    }
}
