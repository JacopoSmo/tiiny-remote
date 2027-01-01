package app.tiinyremote

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/**
 * The app's status colours in one place (5.9.1; twelve files set their own before, with three greens, two reds and five
 * ambers, and the same shade on dark and light pages: the status panel's title was hard to read on a dark one, the
 * amber marks on a light one). [good]: online, done, a low load. [work]: a model loaded or at work, a raised load.
 * [wait]: being checked, not done yet, a warning. [bad]: offline, blocked, a high load.
 */
class StatusTones(val good: Color, val work: Color, val wait: Color, val bad: Color)

object StatusColours {
    /** As text and signs on a dark page: 4.5:1 and more on every style's surfaces (Step166Test reckons it). */
    val DARK = StatusTones(good = Color(0xFF66BB6A), work = Color(0xFFFF9A4D), wait = Color(0xFFFFC04D), bad = Color(0xFFFF8A80))

    /** The same on a light page. */
    val LIGHT = StatusTones(good = Color(0xFF1B6B22), work = Color(0xFFA34300), wait = Color(0xFF7A5200), bad = Color(0xFFB3261E))

    /** As the ground of a field with white text on it (the Models page's status card), on dark and light pages alike. */
    val FILL = StatusTones(good = Color(0xFF2E7D32), work = Color(0xFFC24400), wait = Color(0xFF7A5200), bad = Color(0xFFC62828))

    /** Those for the page shown now. */
    val now: StatusTones
        @Composable @ReadOnlyComposable get() = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) DARK else LIGHT
}

internal enum class Tone { GOOD, WORK, WAIT, BAD }

internal fun StatusTones.of(t: Tone): Color = when (t) { Tone.GOOD -> good; Tone.WORK -> work; Tone.WAIT -> wait; Tone.BAD -> bad }

/** What the Tiiny's state is called, in the status card and the status panel alike (5.9.1: the panel said "Tiiny offline" for all but two). */
internal fun deviceTitle(d: DeviceState): String = when (d) {
    DeviceState.ONLINE -> "Tiiny online"
    DeviceState.CHECKING -> "Checking the Tiiny…"
    DeviceState.NOT_CONFIGURED -> "Not set up yet"
    DeviceState.LOCKED -> "Tiiny locked after a restart"
    DeviceState.UNAUTHORIZED -> "API key rejected"
    DeviceState.UNREACHABLE -> "Tiiny offline"
    DeviceState.ERROR -> "Unexpected answer from the Tiiny"
}

/** The same in a word or two, for the status bar. */
internal fun deviceWord(d: DeviceState): String = when (d) {
    DeviceState.ONLINE -> "Online"
    DeviceState.CHECKING -> "Checking"
    DeviceState.NOT_CONFIGURED -> "Not set up"
    DeviceState.LOCKED -> "Locked"
    DeviceState.UNAUTHORIZED -> "Key rejected"
    DeviceState.UNREACHABLE -> "Offline"
    DeviceState.ERROR -> "Problem"
}

internal fun deviceTone(d: DeviceState): Tone = when (d) {
    DeviceState.ONLINE -> Tone.GOOD
    DeviceState.CHECKING, DeviceState.NOT_CONFIGURED -> Tone.WAIT
    else -> Tone.BAD
}
