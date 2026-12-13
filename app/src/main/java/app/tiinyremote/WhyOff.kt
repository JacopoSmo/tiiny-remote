package app.tiinyremote

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription

/**
 * A greyed-out control says why when tapped: [why] is the reason while it's off (null when it can be used). The same
 * everywhere, as 🌙 Tonight already did; the tap is seen before the control's own (which does nothing while it's off).
 */
fun Modifier.whyOff(why: String?): Modifier = if (why == null) this else composed {
    val ctx = LocalContext.current
    // TalkBack can't tap a greyed control: it reads the reason instead.
    semantics { stateDescription = why }.pointerInput(why) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // Only a tap: a finger that moves (a scroll starting here) or stays long says nothing.
            var tap = true
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                val c = e.changes.firstOrNull { it.id == down.id } ?: break
                if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) tap = false
                if (!c.pressed) {
                    if (tap && c.uptimeMillis - down.uptimeMillis < 600) WhyOff.say(ctx, why)
                    break
                }
            }
        }
    }
}

/** The first reason that applies ([blocked] to its words), or null. */
fun off(vararg checks: Pair<Boolean, String>): String? = checks.firstOrNull { it.first }?.second

object WhyOff {
    private var last: Toast? = null

    /**
     * Says a note: in the app's own bubble (5.8.31), which wraps and shows a note of any length. Android's own note
     * (a toast) cuts a text to two lines since Android 12, so most longer notes ended mid-sentence. Two notes for the
     * same press (a button with a note of its own inside a control that has one too) are one: the more telling stays,
     * where before the first blinked and the second covered it.
     */
    fun say(ctx: Context, why: String) {
        val now = android.os.SystemClock.uptimeMillis()
        val cur = NoteLayer.current.value
        val text = if (cur != null && now - cur.at < 400 && cur.text.length >= why.length) return else why
        if (NoteLayer.toastOnly.value > 0) {
            // A window the bubble has no place in (the tour): Android's note, as before.
            last?.cancel()
            last = Toast.makeText(ctx.applicationContext, text, Toast.LENGTH_LONG).also { it.show() }
            return
        }
        NoteLayer.current.value = NoteLayer.Note(now, text)
    }

    // Reasons that come up in many places, worded once.
    const val TIINY = "The Tiiny can't be reached right now."
    const val NAS = "Needs the NAS agent: Automate → Connectors → NAS agent."
    const val TESTING = "A test is running: wait until it's done."
    const val HELPER = "The helper model is still at work."
    const val WORKING = "Still at work: wait until it's done."
}

/**
 * A long press on a sign-only control says what it is and does (5.8.21), as a short note: the word that isn't
 * written beside it. It comes while the finger is still down (5.8.24). The control's own tap is untouched.
 */
fun Modifier.hint(text: String): Modifier = composed {
    val ctx = LocalContext.current
    pointerInput(text) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var moved = false
            var said = false
            while (true) {
                // Said while the finger is still down, once it's been held the long-press time (5.8.24: it came only
                // when the finger was lifted), as Android's own tooltips do.
                val wait = down.uptimeMillis + viewConfiguration.longPressTimeoutMillis - (currentEvent.changes.firstOrNull()?.uptimeMillis ?: down.uptimeMillis)
                val e = if (said || moved) awaitPointerEvent(PointerEventPass.Initial)
                    else withTimeoutOrNull(wait.coerceAtLeast(1)) { awaitPointerEvent(PointerEventPass.Initial) }
                if (e == null) {
                    WhyOff.say(ctx, text)
                    said = true
                    continue
                }
                val c = e.changes.firstOrNull { it.id == down.id } ?: break
                if (!said && (c.position - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                // Asking what it does mustn't do it: after the note, the release is taken, so the button's tap doesn't follow.
                if (said) c.consume()
                if (!c.pressed) break
            }
        }
    }
}
