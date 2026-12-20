package app.tiinyremote

import androidx.compose.foundation.layout.safeDrawingPadding
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch

class MainActivity : androidx.fragment.app.FragmentActivity() {
    // Kept by the app, not this screen (5.8.21): with "Stay connected" its checks and unlocking go on after the screen
    // is closed or swiped away, as long as Android keeps the app running (its background notice sees to that).
    private val vm: MainViewModel by lazy {
        androidx.lifecycle.ViewModelProvider(
            application as TiinyApp, androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.getInstance(application),
        )[MainViewModel::class.java]
    }

    companion object {
        /** Extra naming the screen to open (from a notification): "automations". */
        const val OPEN = "open"
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        QuickAccess.open(this, intent)?.let { Nav.request.value = it }
        Shared.take(this, intent) // shared from another app (Android's share menu)
    }

    /** The crash screen is up instead of the app: nothing of the app is built behind it (5.8.28: the view model was). */
    private var crashShown = false

    override fun onStart() {
        super.onStart()
        if (crashShown) return
        Background.visible = true
        AppLock.onStart(vm.state.value.settings)
    }

    override fun onDestroy() {
        AppLock.onDestroy(this)
        super.onDestroy()
    }

    override fun onStop() {
        Background.visible = false
        AppLock.onStop()
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashNote.install(this)
        // Stopped at its last start: the reason is shown (to share) instead of starting into the same crash again.
        CrashNote.startLoop(this)?.let { why ->
            crashShown = true
            setContent { CrashScreen(why, onShare = { shareText(why) }, onStart = { CrashNote.report(this); recreate() }) }
            return
        }
        CrashNote.started(this)
        CrashNote.report(this)
        if (getSharedPreferences("crash", MODE_PRIVATE).getBoolean("tls_skipped", false))
            ApiLog.add("Encryption: the last start ended while loading the quantum-safe TLS, so Android's own TLS is used this time", "Device", isProblem = true)
        Recs.load(this)
        // Opened by you: Stay connected runs again if it was closed with ⏻ (TiinyApp already did the start-up work).
        runCatching { StayConnected.opened(this) }
        // The daily update check (Settings) is kept scheduled, or cancelled, to match the setting.
        AppUpdate.schedule(this, Store(this).load().dailyUpdateCheck)
        NightCheck.schedule(this)
        AutoBackup.schedule(this)
        // Scheduled automations stay queued (after an update, say); what's already waiting is kept.
        AutoScheduler.scheduleAll(this)
        // Only on a fresh start: rebuilt after a rotation or a theme change, the launch request isn't run again.
        if (savedInstanceState == null) {
            QuickAccess.open(this, intent)?.let { Nav.request.value = it }
            Shared.take(this, intent)
        }
        QuickAccess.shortcuts(this)
        // Check the Tiiny only while the app is on screen; stops in the background to save battery.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { vm.statsLoop() }
                launch { vm.downloadLoop() }
                launch { vm.netLoop() }
                vm.pollLoop()
            }
        }
        setContent {
            val set = vm.state.collectAsState().value.settings
            // Settings → Privacy and backup → Hide in recent apps: no picture of the app there. Android 13+ hides only that;
            // older ones only offer the secure flag, which blocks screenshots too.
            // Something secret on screen (a shown key, an open encrypted chat, Code, 5.8.21): no screenshots meanwhile.
            val secretShown = SecureScreen.count.collectAsState().value > 0
            androidx.compose.runtime.SideEffect {
                if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!set.hideRecents)
                if (secretShown || (Build.VERSION.SDK_INT < 33 && set.hideRecents)) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            }
            AppTheme(set.theme, set.style, if (!set.designedFonts) "system" else if (set.oneFace) "one" else "pair", set.lineIcons, set.lineColour) {
                val locked by AppLock.locked.collectAsState()
                // The app's saved state (page, tool, the way back) is kept while the lock screen shows.
                val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                if (locked) LockScreen { AppLock.ask(this) } else holder.SaveableStateProvider("app") { AppRoot(vm) }
                // "The NAS has moved" (5.8.33): Settings entries changed from the Connectors page are saved here.
                val movedAsk by Moved.settingsAsk.collectAsState()
                androidx.compose.runtime.LaunchedEffect(movedAsk) {
                    movedAsk?.let { change -> Moved.settingsAsk.value = null; vm.saveSettings(change(vm.state.value.settings), said = null) }
                }
                // The app's own note bubble (5.8.31), over the page.
                if (!locked) NoteOnPage()
                // The look-alike Wi-Fi (5.8.31): asked once per network, on whatever page is open.
                val askHome by HomeGuard.asking.collectAsState()
                if (!locked && askHome != null) ScaledAlertDialog(
                    onDismissRequest = {},
                    title = { Text("Is this home?") },
                    text = {
                        Text("This Wi-Fi uses your home's addresses but isn't known as your home network. Until you answer, nothing is sent to " +
                            "the Tiiny's address here and the VPN is left as it is.\n\nYes: it's remembered as home (a new router, a second home). " +
                            "No: it's another network that only has the same addresses (a hotel, a café); the app sends nothing to the Tiiny's address on it. Asked once per network.")
                    },
                    confirmButton = { androidx.compose.material3.TextButton(onClick = { HomeGuard.answer(true); vm.refreshNow() }) { BtnLabel("Yes, this is home", symbol = "✓", note = "Remember this Wi-Fi as your home network") } },
                    dismissButton = { androidx.compose.material3.TextButton(onClick = { HomeGuard.answer(false) }) { BtnLabel("No", symbol = "✕", note = "Another network with the same addresses: nothing is sent to the Tiiny's address here") } },
                )
            }
        }
    }
}

@Composable
fun AppTheme(theme: String = "auto", style: String = "wallpaper", faces: String = "system", lineIcons: Boolean = false, lineColour: Boolean = false, content: @Composable () -> Unit) {
    // Settings → Display → Mode: as the phone is set, or always dark / light.
    val dark = when (theme) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val ctx = LocalContext.current
    // Settings → Display → Style: a designed look (Look.kt), else Android's colours from the wallpaper.
    val scheme = Look.colors(style, dark) ?: when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    // The phone's status and navigation bar icons follow the chosen mode too (dark icons on a light app), else
    // Light on a phone set to dark leaves white icons on a light bar.
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) androidx.compose.runtime.SideEffect {
        (view.context as? android.app.Activity)?.window?.let { w ->
            androidx.core.view.WindowCompat.getInsetsController(w, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(colorScheme = scheme, typography = Look.typography(style, faces)) {
        // No empty band reserved around a control beyond Space.TOUCH (5.8.79): see Space.kt.
        androidx.compose.runtime.CompositionLocalProvider(
            LocalLineIcons provides lineIcons, LocalLineColour provides lineColour,
            androidx.compose.material3.LocalMinimumInteractiveComponentSize provides Space.TOUCH,
            content = content,
        )
    }
}

/** The app lock's screen: nothing of the app shows until the phone says it's you. Asks at once, and on tap. */
@Composable
fun LockScreen(ask: () -> Unit) {
    androidx.compose.runtime.LaunchedEffect(Unit) { ask() }
    androidx.compose.material3.Surface(androidx.compose.ui.Modifier.fillMaxSize()) {
        androidx.compose.foundation.layout.Column(
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp, androidx.compose.ui.Alignment.CenterVertically),
            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
        ) {
            Icon(androidx.compose.material.icons.Icons.Filled.Lock, contentDescription = null, modifier = androidx.compose.ui.Modifier.size(48.dp))
            Text("Tiiny Remote is locked", style = MaterialTheme.typography.titleLarge)
            androidx.compose.material3.Button(onClick = ask, modifier = androidx.compose.ui.Modifier.hint("Unlock with your fingerprint or the phone's screen lock")) { BtnLabel("Unlock", symbol = "🔓") }
        }
    }
}

/** A screen to open, asked from outside the UI (a notification): AppRoot goes there and clears it. */
object Nav {
    val request = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    /** Start dictating in Chat at once (tile, widget, shortcut): when it was asked (0: not). Older than 15 s it lapses,
     *  so the microphone never starts by itself long after (a draft typed meanwhile, no speech model yet). */
    val dictate = kotlinx.coroutines.flow.MutableStateFlow(0L)
    /** Open Chat's file chooser at once (Start → Ask about a document): when it was asked (0: not); lapses like [dictate]. */
    val attachFile = kotlinx.coroutines.flow.MutableStateFlow(0L)
    /** Put the copied text into Translate (tile, widget, shortcut). */
    val translateClip = kotlinx.coroutines.flow.MutableStateFlow(false)
    /** Text shared into the app, for Translate. */
    val translateText = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    /** A part of a page to scroll to once it's open ("night": Settings → Night shift, with the queue). */
    val focus = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    /** Words to search in the chat that opens next (History's search, 5.8.21). */
    val chatSearch = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
}


/** The app stopped as it started: what happened, to share, and a way to try again. */
@androidx.compose.runtime.Composable
private fun CrashScreen(why: String, onShare: () -> Unit, onStart: () -> Unit) {
    androidx.compose.material3.MaterialTheme {
        androidx.compose.material3.Surface(androidx.compose.ui.Modifier.fillMaxSize()) {
            androidx.compose.foundation.layout.Column(
                androidx.compose.ui.Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
            ) {
                androidx.compose.material3.Text("Tiiny Remote stopped as it started", style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
                androidx.compose.material3.Text("Please share this with the developer (GitHub issue or the chat you use): it says where it stopped. Keys and passwords are removed.")
                androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                    androidx.compose.material3.Button(onClick = onShare, modifier = androidx.compose.ui.Modifier.hint("Send what stopped the start to another app; keys and passwords are removed")) { androidx.compose.material3.Text("↗ Share") }
                    androidx.compose.material3.OutlinedButton(onClick = onStart, modifier = androidx.compose.ui.Modifier.hint("Start the app once more")) { androidx.compose.material3.Text("↻ Try to start again") }
                }
                androidx.compose.material3.Text(safeRedact(why), style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/**
 * The log's redaction. If the log itself is what fails to load, only where it stopped: the code lines ("at …") and the
 * kinds of error, without their messages (a message could hold an address or a key).
 */
private fun safeRedact(text: String) = runCatching { ApiLog.redact(text) }.getOrElse {
    text.lines().joinToString("\n") { l -> if (l.trimStart().startsWith("at ")) l else l.substringBefore(':') }
}

private fun android.app.Activity.shareText(text: String) {
    runCatching {
        startActivity(android.content.Intent.createChooser(
            android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, "Tiiny Remote stopped at start:\n" + safeRedact(text)),
            "Share",
        ))
    }
}
