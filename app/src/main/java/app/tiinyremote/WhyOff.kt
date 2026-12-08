package app.tiinyremote

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext

/**
 * A greyed-out control says why when tapped: [why] is the reason while it's off (null when it can be used). The same
 * everywhere, as 🌙 Tonight already did; the tap is seen before the control's own (which does nothing while it's off).
 */
fun Modifier.whyOff(why: String?): Modifier = if (why == null) this else composed {
    val ctx = LocalContext.current
    pointerInput(why) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (waitForUpOrCancellation(PointerEventPass.Initial) != null) WhyOff.say(ctx, why)
        }
    }
}

/** The first reason that applies ([blocked] to its words), or null. */
fun off(vararg checks: Pair<Boolean, String>): String? = checks.firstOrNull { it.first }?.second

object WhyOff {
    private var last: Toast? = null
    fun say(ctx: Context, why: String) {
        last?.cancel()
        last = Toast.makeText(ctx, why, Toast.LENGTH_LONG).also { it.show() }
    }

    // Reasons that come up in many places, worded once.
    const val TIINY = "The Tiiny isn't reached."
    const val TESTING = "A test is running: wait until it's done."
    const val HELPER = "The helper model is still at work."
    const val WORKING = "Still at work: wait until it's done."
}
