@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.tiinyremote

import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.runtime.mutableStateListOf
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.filled.List
import androidx.compose.material3.Surface
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DrawerValue
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Context
import android.content.Intent
import java.util.Locale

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
