package app.tiinyremote

import android.content.Context
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

/** Settings' sections in your order (long-press a title and drag it), kept on the phone. */
object SettingsOrder {
    /** The sections' titles, for ↺ A–Z. */
    val TITLES = mapOf(
        "set_display" to "Display", "set_tiiny" to "Tiiny", "set_unlock" to "Unlocking after a restart", "set_vpn" to "WireGuard VPN",
        "set_search" to "Web search", "set_background" to "In the background", "set_ready" to "Always ready", "set_night" to "Night shift",
        "set_privacy" to "Privacy and backup", "set_updates" to "App updates",
    )

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("settings_order", Context.MODE_PRIVATE)

    fun az(keys: List<String>) = keys.sortedBy { (TITLES[it] ?: it).lowercase() }

    /** The saved order of [keys]; one that's new (a later version's) goes in by its title, A–Z among the others. */
    fun load(ctx: Context, keys: List<String>): List<String> {
        val saved = prefs(ctx).getString("order", null)?.split(',')?.filter { it in keys } ?: return az(keys) // A–Z to start with
        val out = saved.toMutableList()
        for (k in keys - saved.toSet()) {
            val t = (TITLES[k] ?: k).lowercase()
            val at = out.indexOfFirst { (TITLES[it] ?: it).lowercase() > t }
            if (at < 0) out.add(k) else out.add(at, k)
        }
        return out
    }

    /** Sections left out now (What you have) keep their saved place: after the ones shown. */
    fun save(ctx: Context, order: List<String>) {
        val hidden = prefs(ctx).getString("order", null)?.split(',')?.filter { it.isNotBlank() && it !in order }.orEmpty()
        prefs(ctx).edit().putString("order", (order + hidden).joinToString(",")).apply()
    }
}

/**
 * While a section is dragged: its header's gesture, and every section shown folded (headers only). [justDragged]: a
 * drag just ended, so the finger lifting isn't also a tap that folds the section.
 */
class SectionDrag(val modifier: (String) -> Modifier, val folded: Boolean, val justDragged: () -> Boolean)

val LocalSectionDrag = compositionLocalOf<SectionDrag?> { null }

/** The Settings sections in their order, a divider between; a long-pressed title drags its section. */
@Composable
fun SettingsSections(sections: List<Pair<String, @Composable () -> Unit>>) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val keys = sections.map { it.first }
    val byKey = sections.toMap()
    // Again when the sections change (Settings → What you have adds or leaves out one).
    var order by remember(keys) { mutableStateOf(SettingsOrder.load(ctx, keys)) }
    var dragging by remember { mutableStateOf<String?>(null) }
    var from by remember { mutableStateOf<List<String>>(emptyList()) }
    var finger by remember { mutableStateOf(0f) }
    var grab by remember { mutableStateOf(0f) } // from the finger to the top of the dragged section
    var endedAt by remember { mutableStateOf(0L) }
    val bounds = remember { mutableStateMapOf<String, Rect>() } // each section, in the window (unclipped)
    val heads = remember { mutableStateMapOf<String, Float>() } // each section's title row, its top in the window

    /** The dragged section goes where the finger is: after every other section whose middle is above it. */
    fun follow() {
        val d = dragging ?: return
        val others = order.filter { it != d }
        val at = others.count { k -> bounds[k]?.let { it.center.y < finger } == true }
        val next = others.toMutableList().apply { add(at, d) }
        if (next != order) order = next
    }

    fun drop() {
        if (dragging != null && order != from) SettingsOrder.save(ctx, order)
        if (dragging != null) endedAt = System.currentTimeMillis()
        dragging = null
    }

    val drag = SectionDrag(
        modifier = { k ->
            if (k !in keys) Modifier else Modifier.onGloballyPositioned { heads[k] = it.positionInRoot().y }.pointerInput(k) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { at ->
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        finger = (heads[k] ?: 0f) + at.y
                        grab = finger - (bounds[k]?.top ?: 0f)
                        from = order
                        dragging = k
                    },
                    onDrag = { change, delta -> change.consume(); finger += delta.y; follow() },
                    onDragEnd = { drop() },
                    onDragCancel = { drop() },
                )
            }
        },
        folded = dragging != null,
        justDragged = { System.currentTimeMillis() - endedAt < 400 },
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Long-press a title and drag to reorder.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        val az = SettingsOrder.az(keys)
        if (order != az) TextButton(onClick = { order = az; SettingsOrder.save(ctx, az) }) { BtnLabel("A–Z", symbol = "↺") }
    }
    CompositionLocalProvider(LocalSectionDrag provides drag) {
        Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
            for ((i, k) in order.withIndex()) key(k) {
                val lifted = dragging == k
                val here = bounds[k]
                Box(
                    Modifier
                        .zIndex(if (lifted) 1f else 0f)
                        .onGloballyPositioned { bounds[k] = Rect(it.positionInRoot(), it.size.toSize()) }
                        .graphicsLayer {
                            if (lifted && here != null) {
                                translationY = finger - grab - here.top
                                scaleX = 1.02f; scaleY = 1.02f
                            }
                        },
                ) {
                    Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                        if (i > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp))
                        byKey[k]?.invoke()
                    }
                }
            }
        }
    }
}
