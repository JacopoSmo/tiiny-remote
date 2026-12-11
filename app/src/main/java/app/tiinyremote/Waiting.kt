package app.tiinyremote

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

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
 */
@Composable
internal fun WaitingLine(why: String, what: String = "It goes out", nowText: String = "Send now", canNow: Boolean = true, onNow: () -> Unit, onCancel: () -> Unit) {
    Column(Modifier.padding(top = 4.dp)) {
        SignText(
            "⏳ Waiting for: $why. $what when that's done (while the app is open).",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onCancel) { BtnLabel("Cancel", symbol = "✕", note = "Stop waiting; your text stays in the box") }
            if (canNow) TextButton(onClick = onNow) { BtnLabel(nowText, symbol = "⏩", note = "Don't wait: do it now, beside what's running (both get slower, and a test's times are off)") }
        }
    }
}
