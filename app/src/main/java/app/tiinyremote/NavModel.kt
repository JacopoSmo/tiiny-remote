@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.tiinyremote

import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

// The sidebar's pages and the way back.
/** Every section's number: 0 Models, 1 Create, 2 Chat, 3 Activity, 4 Settings, 5 Automate, 6 Gallery, 7 Translate, 8 Code, 9 Start, 10 Tests, 11 VPN. */
internal val ALL_TABS = 0..11

/** The sidebar's middle part, alphabetical at first: Automate, Chat, Code, Create, Gallery, Translate. */
internal val DEFAULT_TOP = listOf(5, 2, 8, 1, 6, 7)

/** The sidebar's last part, fixed (5.8.137: Test and VPN joined it, below Settings): Activity, Models, Settings, Tests, VPN. */
internal val NAV_BOTTOM = listOf(3, 0, 4, 10, 11)

/** The top part in the order saved in Settings (numbers missing there, new sections say, go at the end). */
internal fun topOrder(saved: String): List<Int> {
    val mine = saved.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in DEFAULT_TOP }.distinct().toMutableList()
    // A section new since the order was saved goes where it is by default: after the one before it there (Test after
    // Automate), else at the end.
    for ((i, t) in DEFAULT_TOP.withIndex()) if (t !in mine) {
        val after = DEFAULT_TOP.getOrNull(i - 1)?.let { mine.indexOf(it) } ?: -1
        if (after >= 0) mine.add(after + 1, t) else mine.add(t)
    }
    return mine
}

internal fun navEntry(i: Int): Triple<String, androidx.compose.ui.graphics.vector.ImageVector, Int> = when (i) {
    0 -> Triple("Models", Icons.Filled.Home, 0)
    1 -> Triple("Create", Icons.Filled.Create, 1)
    2 -> Triple("Chat", Icons.AutoMirrored.Filled.Send, 2)
    3 -> Triple("Activity", Icons.AutoMirrored.Filled.List, 3)
    5 -> Triple("Automate", AutomationIcon, 5)
    6 -> Triple("Gallery", GalleryIcon, 6)
    7 -> Triple("Translate", TranslateIcon, 7)
    8 -> Triple("Code", CodeIcon, 8)
    10 -> Triple("Tests", TestIcon, 10) // 5.8.139: "Tests", there being many; a Start tile is still one "Test"
    11 -> Triple("VPN", LINE_ICONS.getValue("🛡"), 11)
    9 -> Triple("Start", LINE_ICONS.getValue("✨"), 9)
    else -> Triple("Settings", Icons.Filled.Settings, 4)
}

/** The way back (and forward) as plain values a saved state can hold: tab, tool, tab, tool… */
internal val NAV_SAVER = androidx.compose.runtime.saveable.listSaver<androidx.compose.runtime.snapshots.SnapshotStateList<Pair<Int, String?>>, Any?>(
    save = { l -> l.flatMap { listOf(it.first, it.second) } },
    restore = { l -> androidx.compose.runtime.mutableStateListOf<Pair<Int, String?>>().apply { l.chunked(2).forEach { add((it[0] as Int) to (it.getOrNull(1) as String?)) } } },
)
