@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.tiinyremote

import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.runtime.SideEffect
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(vm: MainViewModel) {
    val ctx = LocalContext.current
    val s by vm.state.collectAsState()
    val st: StudioViewModel = viewModel()
    val av: AutoViewModel = viewModel()
    val job by st.job.collectAsState()
    val anyChatBusy by st.busyChats.collectAsState()
    val studioNote by st.note.collectAsState()
    val navPrefs = androidx.compose.ui.platform.LocalContext.current.let { remember { it.getSharedPreferences("nav", android.content.Context.MODE_PRIVATE) } }
    // The screen the app opens on (Sidebar settings): where you left it, or a chosen one.
    var tab by rememberSaveable {
        mutableIntStateOf(
            s.settings.startScreen.toIntOrNull()?.takeIf { it in ALL_TABS } ?: navPrefs.getInt("last_tab", 0).takeIf { it in ALL_TABS } ?: 0,
        )
    }
    LaunchedEffect(tab) { navPrefs.edit().putInt("last_tab", tab).apply() }
    var toolId by rememberSaveable { mutableStateOf<String?>(null) }
    // Where the Gallery opens (a tool or a kind, from Create's link), or everything.
    var galleryStart by rememberSaveable { mutableStateOf<String?>(null) }
    // Where you came from: ← and Android's back gesture go back through it; with nothing left, back closes the app.
    // Kept through a rotation, a theme change and the app lock (saveable), so Back still knows the way.
    val history = rememberSaveable(saver = NAV_SAVER) { mutableStateListOf<Pair<Int, String?>>() }
    // Where Back came from: → (Next) goes there again; going somewhere new clears it, as in a browser.
    val ahead = rememberSaveable(saver = NAV_SAVER) { mutableStateListOf<Pair<Int, String?>>() }
    val pages = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    fun goTab(i: Int) {
        if (i == tab) {
            if (i == 5) av.openFresh() // Automate chosen again while open: back to its list, at the top
            return
        }
        ahead.clear()
        history.add(tab to toolId)
        if (history.size > 30) history.removeAt(0)
        tab = i
    }
    fun openToolNav(id: String?) {
        if (id == toolId || (id == "image" && toolId == null)) return // no tool open = Image → Create
        ahead.clear()
        history.add(tab to toolId)
        if (history.size > 30) history.removeAt(0)
        toolId = id
    }
    /** Straight to a Create tool from another page (Start, the Gallery): one step back returns there. */
    fun openCreate(id: String) {
        ahead.clear()
        history.add(tab to toolId)
        if (history.size > 30) history.removeAt(0)
        tab = 1
        toolId = id
    }
    val canGoBack = history.isNotEmpty() || (tab == 1 && toolId != null && toolId != "image")
    fun back() {
        if (history.isNotEmpty() || (tab == 1 && toolId != null)) {
            ahead.add(tab to toolId)
            if (ahead.size > 30) ahead.removeAt(0)
        }
        if (history.isNotEmpty()) {
            val (t, tool) = history.removeAt(history.size - 1)
            if (t == 5) av.cameBack = true // back to Automate: the section and place you left (the side menu starts on its list)
            tab = t
            toolId = tool
        } else if (tab == 1 && toolId != null) toolId = null
    }
    fun next() {
        if (ahead.isEmpty()) return
        val (t, tool) = ahead.removeAt(ahead.size - 1)
        history.add(tab to toolId)
        if (history.size > 30) history.removeAt(0)
        if (t == 5) av.cameBack = true
        tab = t
        toolId = tool
    }
    BackHandler(enabled = canGoBack) { back() }
    // A notification can ask for a screen (an automation's result opens Automate).
    // 🩺 Nightly System test (NightCheck): looked at every 10 minutes while the app runs.
    val nightCtx = androidx.compose.ui.platform.LocalContext.current.applicationContext
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(10 * 60_000L)
            if (NightCheck.due(nightCtx) && !st.tests.system.value.running) {
                // Only with a way home (5.8.28): asleep without network it listed 13 ✗ for one cause. Not counted as
                // run then; asked again at the next round, until noon.
                if (!kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { NightCheck.reachesHome(nightCtx, vm.settings) }) {
                    NightCheck.notRun(nightCtx)?.let { r -> ApiLog.add(r.text(), "Test", isProblem = false) }
                    continue
                }
                NightCheck.ran(nightCtx)
                st.tests.systemTest(vm, nightly = true)
                kotlinx.coroutines.delay(2_000)
                while (st.tests.system.value.running) kotlinx.coroutines.delay(5_000)
                NightCheck.report(nightCtx, st.tests.system.value)
            }
        }
    }
    val navRequest by Nav.request.collectAsState()
    val navCtx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(navRequest) {
        // From a notification, a Quick Settings tile, the widget or the icon's long-press menu (QuickAccess).
        when (navRequest) {
            "automations" -> goTab(5)
            "chat" -> goTab(2)
            "code" -> goTab(8) // (5.8.22) also so the smoke test opens every page
            "create" -> goTab(1)
            "dictate" -> { goTab(2); Nav.dictate.value = System.currentTimeMillis() }
            "gallery" -> goTab(6)
            "translate" -> goTab(7)
            "translate_clip" -> { goTab(7); Nav.translateClip.value = true }
            "nightqueue" -> { goTab(4); Nav.focus.value = "night" }
            "settings" -> goTab(4)
            "alwaysready" -> { goTab(4); Nav.focus.value = "ready" }
            // Next steps after an error (NextStep).
            "systemtest" -> { goTab(10); Nav.focus.value = "system" }
            "test" -> goTab(10) // "Go to job" for a running test
            "models" -> goTab(0)
            "start" -> goTab(9)
            "vpn" -> goTab(11) // the VPN page (5.8.136; Settings → WireGuard VPN before)
            "activity" -> goTab(3)
            // 🔬 Analyse beside an error: the last minutes of the log to a new chat in Log analysis.
            "analyse" -> st.analyseLog(buildReport(navCtx, s, picked = recentEntries()))
            else -> navRequest?.takeIf { it.startsWith("analyse@") }?.let { r ->
                st.analyseLog(buildReport(navCtx, s, picked = recentEntries(r.substringAfter('@').toLongOrNull() ?: 0L)))
            }
        }
        Nav.request.value = null
    }
    // Once a month (with the night shift on): a fresh set of quality tasks in tonight's queue (Tests.autoFresh decides).
    val appCtx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(s.models.size, s.settings.nightShift) {
        if (s.models.any { it.isChat }) st.tests.autoFresh(s.models, NightShift.tonight(appCtx, s.settings))
    }
    // The tests' switches (Quick check, Reference, Quality): asked every 10 minutes whether something is due.
    val modelsNow = androidx.compose.runtime.rememberUpdatedState(s.models)
    val settingsNow = androidx.compose.runtime.rememberUpdatedState(s.settings)
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60_000)
            // On battery saver they wait until the phone charges (5.8.21): a test by itself can wait.
            if (modelsNow.value.any { it.isChat } && (!Pace.saver(appCtx) || Pace.charging(appCtx)))
                st.tests.autoTests(modelsNow.value, NightShift.tonight(appCtx, settingsNow.value))
            kotlinx.coroutines.delay(9 * 60_000)
        }
    }
    val openTool by st.openTool.collectAsState()
    LaunchedEffect(openTool) {
        if (openTool != null) goTab(1) // "Edit this" from the chat or results goes to the Create tab
    }
    val toChat by st.toChat.collectAsState()
    LaunchedEffect(toChat) {
        if (toChat != null) goTab(2) // "Send to chat" from Create or the Gallery
    }
    val snackbar = remember { SnackbarHostState() }

    // Keep the screen on while the Tiiny works on something, so Android doesn't stop the app mid-job.
    val view = LocalView.current
    val working = job?.running == true || anyChatBusy.isNotEmpty()
    DisposableEffect(working) {
        view.keepScreenOn = working
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(studioNote) {
        val msg = studioNote
        if (msg != null) {
            snackbar.showSnackbar(msg)
            st.noteShown()
        }
    }

    // Undo after a delete: the bar offers it for ten seconds.
    // With a dialog open (Chat's history, say), it shows inside the dialog instead (UndoLayer), so it isn't behind it.
    val undo by st.undo.collectAsState()
    val dialogs by UndoLayer.open.collectAsState()
    SideEffect {
        UndoLayer.current.value = undo
        UndoLayer.done = { u -> if (st.undo.value === u) st.undoShown() }
    }
    LaunchedEffect(undo, dialogs > 0) {
        val u = undo ?: return@LaunchedEffect
        if (dialogs > 0) return@LaunchedEffect
        // Cleared only once the bar is gone: clearing it first restarted this and took the bar away at once.
        val r = snackbar.showSnackbar(u.msg, actionLabel = "Undo", withDismissAction = true, duration = androidx.compose.material3.SnackbarDuration.Long)
        if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) u.undo()
        if (st.undo.value === u) st.undoShown()
    }

    LaunchedEffect(s.toast) {
        val msg = s.toast
        if (msg != null) {
            snackbar.showSnackbar(msg)
            vm.toastShown()
        }
    }

    // Display: compact on square screens (like the Titan 2) or when chosen; overall and text size from Settings.
    val conf = LocalConfiguration.current
    val compact = when (s.settings.layout) {
        "square" -> true
        "tall" -> false
        else -> isSquare(conf.screenWidthDp, conf.screenHeightDp)
    }
    val base = LocalDensity.current
    val uiScale = s.settings.uiScale.toFloatOrNull() ?: 1f
    val textScale = s.settings.textScale.toFloatOrNull() ?: 1f
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    // The side menu open: Back closes it first (declared after the page's own Back, so it's asked first).
    BackHandler(enabled = drawer.isOpen) { scope.launch { drawer.close() } }
    val chats by st.chatList.collectAsState()
    val current by st.currentChat.collectAsState()
    val busyChats by st.busyChats.collectAsState()
    var historyOpen by remember { mutableStateOf(false) }
    val projectList by st.projectList.collectAsState()
    var openProject by remember { mutableStateOf<Project?>(null) }
    var newProject by remember { mutableStateOf(false) }
    val saving by st.saving.collectAsState()
    var renaming by remember { mutableStateOf<ChatInfo?>(null) }
    // Start on top, the middle part in your order (Sidebar settings); Activity, Models, Settings, Tests and VPN always below (NAV_BOTTOM).
    val sections = listOf(navEntry(9)) + topOrder(s.settings.navOrder).map { i -> navEntry(i) } + NAV_BOTTOM.map { navEntry(it) }
    var navSettings by remember { mutableStateOf(false) }
    val look by StartLook.look.collectAsState()
    val lookCtx = androidx.compose.ui.platform.LocalContext.current
    remember { StartLook.load(lookCtx) }
    var quitting by remember { mutableStateOf(false) }
    fun go(i: Int) {
        if (i == 6) galleryStart = null // from the menu, the Gallery shows everything
        goTab(i)
        scope.launch { drawer.close() }
    }

    val appDensity = Density(base.density * uiScale, base.fontScale * textScale)
    // The distances of this layout, for every page (Space.kt). Set before anything below reads them.
    Space.compact = compact
    CompositionLocalProvider(
        LocalDensity provides appDensity,
        LocalAppDensity provides appDensity,
        LocalUi provides UiPrefs(compact = compact, enterSends = s.settings.enterSends, labels = s.settings.labels, explain = s.settings.explanations),
        LocalModelShop provides ModelShop(
            store = s.store, installed = s.models.map { it.id }.toSet(), downloading = s.downloads.map { it.id }.toSet(),
            showRecs = s.settings.showRecs, download = { id, name -> vm.download(id, name) }, loadStore = { vm.loadStore() },
        ),
    ) {
        ModalNavigationDrawer(
            drawerState = drawer,
            drawerContent = {
                ModalDrawerSheet(Modifier.widthIn(max = 300.dp)) {
                    Column(Modifier.fillMaxHeight()) {
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 20.dp, end = 8.dp)) {
                                Text(AppUpdate.appName(LocalContext.current), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                IconButton(onClick = { navSettings = true }, modifier = Modifier.hint("Sidebar settings: start screen and order")) { Icon(Icons.Filled.Settings, contentDescription = "Sidebar settings: start screen and order") }
                            }
                            for ((label, icon, i) in sections) {
                                // Start alone on top; using the Tiiny in the middle; looking after it (Activity, Models, Settings, Tests, VPN) below.
                                if (i == 3) HorizontalDivider(Modifier.padding(vertical = 6.dp, horizontal = 20.dp))
                                NavigationDrawerItem(
                                    label = { Text(label) },
                                    icon = { Icon(icon, contentDescription = null) },
                                    selected = tab == i,
                                    onClick = { go(i) },
                                    modifier = Modifier.padding(horizontal = 8.dp),
                                )
                                if (i == 9) HorizontalDivider(Modifier.padding(vertical = 6.dp, horizontal = 20.dp))
                            }
                        }
                        // Bottom middle: close the app completely (background connection included).
                        Box(Modifier.fillMaxWidth().padding(bottom = 8.dp), contentAlignment = Alignment.Center) {
                            IconButton(onClick = { quitting = true }, modifier = Modifier.hint("Close the app")) {
                                Icon(PowerIcon, contentDescription = "Close the app", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            },
        ) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        expandedHeight = if (compact) 48.dp else TopAppBarDefaults.TopAppBarExpandedHeight,
                        navigationIcon = {
                            Row {
                                IconButton(onClick = { scope.launch { drawer.open() } }, modifier = Modifier.hint("Menu")) { Icon(Icons.Filled.Menu, contentDescription = "Menu") }
                                if (canGoBack) IconButton(onClick = { back() }, modifier = Modifier.hint("Back")) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                                if (ahead.isNotEmpty()) IconButton(onClick = { next() }, modifier = Modifier.hint("Next")) { Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Next") }
                            }
                        },
                        title = {
                            val t = when {
                                tab == 2 -> chats.firstOrNull { it.id == current }?.title ?: "New chat"
                                tab == 1 && toolId != null -> toolTitle(toolId!!)
                                else -> sections.first { it.third == tab }.first
                            }
                            // The page title (the scale's first level); compact: the same size, a tighter line for the slim 48 dp bar.
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    t, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                    color = (if (look.colourElse) StartLook.typeOfTab(tab)?.let { StartLook.colour(it) } else null)
                                        ?: androidx.compose.ui.graphics.Color.Unspecified,
                                    style = if (compact) MaterialTheme.typography.titleLarge.copy(lineHeight = 24.sp)
                                    else MaterialTheme.typography.titleLarge,
                                )
                                // ?: a walk through this page's basic functions.
                                Surface(
                                    onClick = { Guides.request.value = tab },
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.padding(start = 8.dp).size(24.dp).hint("A walk through this page, step by step"),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text("?", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        },
                        actions = {
                            if (tab == 2) {
                                // History: earlier chats, newest first; tap one to go back to it.
                                Box {
                                    IconButton(onClick = { historyOpen = true }, modifier = Modifier.hint("Chat history")) { Icon(HistoryIcon, contentDescription = "Chat history") }
                                    ChatHistoryMenu(historyOpen, chats, current, busyChats, { historyOpen = false }, { st.resumeChat(it.id); historyOpen = false },
                                        onRename = { renaming = it; historyOpen = false }, onDelete = { st.askDeleteChat(it.id) },
                                        projects = projectList, onProject = { openProject = it; historyOpen = false }, onNewProject = { newProject = true; historyOpen = false },
                                        search = { st.searchChats(it) },
                                        onOpenFound = { c, q -> st.resumeChat(c.id); Nav.chatSearch.value = q; historyOpen = false })
                                    // A chat that made things asks what goes with it (5.8.84).
                                    st.chatDelete.collectAsState().value?.let { ChatDeleteDialog(st, it) }
                                    openProject?.let { pr -> ProjectDialog(st, pr, onOpenChat = { st.resumeChat(it); openProject = null }) { openProject = null } }
                                    if (newProject) ProjectNameDialog(null) { n -> newProject = false; if (n != null) openProject = st.createProject(n) }
                                }
                                // Save: green, chats are kept in History; red, incognito (nothing is kept from now on).
                                IconButton(onClick = { st.setSaving(!saving) }, modifier = Modifier.hint("Keep chats (green) or incognito (red)")) {
                                    Icon(
                                        SaveIcon, tint = if (saving) StatusColours.now.good else MaterialTheme.colorScheme.error,
                                        contentDescription = if (saving) "Chats are saved (tap for incognito)" else "Incognito: chats aren't saved (tap to save them)",
                                    )
                                }
                                IconButton(onClick = { st.newChat() }, modifier = Modifier.hint("New chat")) { Icon(Icons.Filled.Add, contentDescription = "New chat") }
                            }
                            // Chat, Create and the Gallery: what the Tiiny kept of the texts sent from here (chats, Describe,
                            // OCR, prompts…), always just left of ⟳.
                            if (tab == 1 || tab == 2 || tab == 6) {
                                var copies by remember { mutableStateOf(false) }
                                IconButton(onClick = { copies = true }, modifier = Modifier.hint("Copies kept on the Tiiny")) {
                                    Text("🗃", fontSize = 20.sp, modifier = Modifier.semantics { contentDescription = "Copies kept on the Tiiny" })
                                }
                                if (copies) TiinyCopiesDialog(st) { copies = false }
                            }
                            // Models: 👍 the recommended set (a table, downloads, a review by the Tiiny's own AI).
                            if (tab == 0) {
                                var recsOpen by remember { mutableStateOf(false) }
                                IconButton(onClick = { recsOpen = true }, modifier = Modifier.hint("Recommended models")) {
                                    Text("👍", fontSize = 20.sp, modifier = Modifier.semantics { contentDescription = "Recommended models" })
                                }
                                if (recsOpen) RecsDialog(st, s.models) { recsOpen = false }
                            }
                            // Models: "Help me choose" asks the chat model which model fits what you want to do.
                            if (tab == 0) IconButton(onClick = { st.askInChat(HELP_CHOOSE_DRAFT) }, modifier = Modifier.hint("Help me choose a model")) {
                                Text("🧭", fontSize = 20.sp, modifier = Modifier.semantics { contentDescription = "Help me choose a model" })
                            }
                            IconButton(onClick = { vm.refreshNow(); if (tab == 5) av.refresh() }, modifier = Modifier.hint("Refresh")) { // in Automate: its results too
                                Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                            }
                        },
                    )
                },
                bottomBar = {
                    // On square screens the sidebar replaces the bottom bar, leaving more room for the output.
                    // Material's bar holds five: the main places; the rest are in the ☰ menu.
                    if (!compact) NavigationBar {
                        for ((label, icon, i) in listOf(0, 2, 1, 6, 7).map { n -> sections.first { it.third == n } }) {
                            // Colours by type elsewhere (Start settings): each place's icon and name in its type's colour.
                            val tint = if (look.colourElse) StartLook.typeOfTab(i)?.let { StartLook.colour(it) } else null
                            NavigationBarItem(
                                selected = tab == i,
                                onClick = { if (i == 6) galleryStart = null; goTab(i) },
                                icon = { Icon(icon, contentDescription = null, tint = tint ?: androidx.compose.material3.LocalContentColor.current) },
                                // The names grow with the phone's text size only a little (5.8.42): each place has a fifth
                                // of the width, and at 130% "Translate" was cut on a narrow phone.
                                label = {
                                    val d = androidx.compose.ui.platform.LocalDensity.current
                                    androidx.compose.runtime.CompositionLocalProvider(
                                        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, d.fontScale.coerceAtMost(1.1f)),
                                    ) { Text(label, maxLines = 1, color = tint ?: androidx.compose.ui.graphics.Color.Unspecified) }
                                },
                            )
                        }
                    }
                },
                // Above the keyboard when it opens: an Undo bar must stay visible and reachable.
                snackbarHost = { SnackbarHost(snackbar, Modifier.imePadding()) },
            ) { pad ->
                Column(
                    Modifier
                        .padding(pad)
                        .consumeWindowInsets(pad)
                        // Android 15 draws apps under the keyboard: lift the content above it so you see what you type.
                        .imePadding()
                        .fillMaxSize()
                ) {
                    if (s.settings.tiinyConfigured) StatsStrip(s, vm, st)
                    if (tab == 2 || tab == 9) LoadAheadLine(s, vm)
                    // Each page keeps what you typed and chose while you're on another one (prompts, settings, scroll).
                    Box(Modifier.weight(1f).fillMaxWidth()) { pages.SaveableStateProvider("tab$tab") { when (tab) {
                        0 -> ModelsScreen(s, vm, st, onOpenSettings = { goTab(4) })
                        1 -> CreateScreen(s, vm, st, toolId, { openToolNav(it) }, openGallery = { galleryStart = it; goTab(6) })
                        6 -> CreationsScreen(st, galleryStart, openCode = { go(8) }) { t -> openCreate(t) }
                        7 -> TranslateScreen(s, st)
                        2 -> ChatScreen(s, vm, st)
                        3 -> UnlockScreen(s, vm, st)
                        5 -> AutomationsScreen(s, st, av, openChat = { goTab(2) }, openLogs = {
                            // The log, showing only what Automate did (the filter stays until you change it there).
                            ctx.getSharedPreferences("log_ui", android.content.Context.MODE_PRIVATE).edit()
                                .putStringSet("types", setOf("Automate")).putBoolean("problems", false).apply()
                            goTab(3)
                        })
                        8 -> CodeScreen(s, vm, st, toGallery = { galleryStart = GALLERY_CODE; if (history.lastOrNull()?.first == 6) back() else goTab(6) })
                        9 -> StartScreen(st, { goTab(it) }, { openCreate(it) })
                        10 -> TestScreen(s, vm, st)
                        11 -> VpnScreen(s, vm)
                        else -> SettingsScreen(s, vm, st)
                    } } }
                }
            }
        }
    }

    if (navSettings) NavSettingsDialog(s, vm) { navSettings = false }
    // The welcome tour once at the first start; a page's guide from the ? beside its title.
    LaunchedEffect(Unit) { if (!navPrefs.getBoolean("tour_seen", false)) Guides.request.value = -1 }
    // What you have: asked once after the welcome tour; someone who saw the tour before keeps everything shown.
    val haveCtx = androidx.compose.ui.platform.LocalContext.current
    var askHave by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (navPrefs.getBoolean("tour_seen", false) && !Have.asked(haveCtx)) Have.skip(haveCtx) }
    if (askHave) HaveDialog { askHave = false }
    // After an update: only what's new since the version used before (WhatsNew), once the tour isn't showing.
    val newsCtx = androidx.compose.ui.platform.LocalContext.current
    var news by remember { mutableStateOf<List<Pair<String, List<WhatsNew.Item>>>>(emptyList()) }
    LaunchedEffect(Unit) { news = WhatsNew.due(newsCtx) }
    if (news.isNotEmpty() && Guides.request.value == null) WhatsNewDialog(news) { WhatsNew.done(newsCtx); news = emptyList() }
    // Shared from another app: where it goes (Chat or Translate).
    val sharedIn by Shared.incoming.collectAsState()
    sharedIn?.let { inc -> SharedDialog(inc, st) { Shared.incoming.value = null } }
    val guide by Guides.request.collectAsState()
    guide?.let { g ->
        val (title, steps) = if (g == -1) "Welcome" to WELCOME_TOUR else pageGuide(g)
        CompositionLocalProvider(LocalAppDensity provides appDensity) {
            GuideOverlay(title, steps) {
                if (g == -1) {
                    navPrefs.edit().putBoolean("tour_seen", true).apply()
                    if (!Have.asked(haveCtx)) askHave = true
                }
                Guides.request.value = null
            }
        }
    }
    if (quitting) QuitDialog(s, vm, anyChatBusy.isNotEmpty() || job?.running == true) { quitting = false }

    renaming?.let { c ->
        var name by remember(c.id) { mutableStateOf(c.title) }
        ScaledAlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename chat") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { st.renameChat(c.id, name); renaming = null }) { BtnLabel("Save", symbol = "✓", note = "Keep the chat's new name") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { BtnLabel("Cancel", symbol = "✕") } },
        )
    }

    s.faultWarn?.let { w ->
        val fmt = java.time.format.DateTimeFormatter.ofPattern(DAY_TIME, SCREEN)
        val last = java.time.Instant.ofEpochMilli(w.last).atZone(java.time.ZoneId.systemDefault()).format(fmt)
        val isHelper = s.settings.helperModel == w.other.id
        ScaledAlertDialog(
            onDismissRequest = { vm.answerFaultWarn("cancel") },
            title = { Text("This pair upset the NPU before") },
            text = {
                Text(
                    "With ${w.model.name} and ${w.other.name} on the NPU together, the Tiiny reported an NPU fault " +
                        "${w.count} times (the last on $last); each time the NPU restarted. " +
                        "Unloading ${w.other.name} first makes them work one after the other instead." +
                        if (isHelper) " It's your helper: it gets switched off in the chat's options." else "",
                )
            },
            confirmButton = {
                run { // A–Z (5.8.111)
                    TextButton(onClick = { vm.answerFaultWarn("silence") }) { BtnLabel("Don't warn again", symbol = "✓", note = "Load both, and stop asking about this pair") }
                    TextButton(onClick = { vm.answerFaultWarn("anyway") }) { BtnLabel("Load anyway", symbol = "▶", note = "Load both, though this pair faulted together before") }
                    TextButton(onClick = { vm.answerFaultWarn("first") }) { BtnLabel(/* shown beside: the window's text names it */ "Unload ${w.other.name} first", symbol = "⊘", note = "The safe way: they then work one after the other") }
                }
            },
            dismissButton = { TextButton(onClick = { vm.answerFaultWarn("cancel") }) { BtnLabel("Cancel", symbol = "✕") } },
        )
    }

    SiteAskDialog(st)

    s.nasUnload?.let { ask ->
        ScaledAlertDialog(
            onDismissRequest = { vm.answerNasUnload(false) },
            title = { Text("The NAS is running a job") },
            text = {
                Text("\"${ask.job.take(80)}\" is running on the NAS now. " + (if (ask.model != null) "If it is using ${ask.model.name}, unloading it" else "Unloading the models it uses") +
                    " " + NasNow.breaks(NasNow.pauses()))
            },
            confirmButton = { DangerButton(if (ask.model != null) "Unload anyway" else "Unload all anyway", onClick = { vm.answerNasUnload(true) }, symbol = "■", note = "Unload now; the NAS's job is interrupted") },
            dismissButton = { TextButton(onClick = { vm.answerNasUnload(false) }) { BtnLabel("Keep loaded", symbol = "✕", note = "Nothing is unloaded") } },
        )
    }

    // A load the Tiiny dropped on a nearly full NPU (5.8.57): the message, and the way out in one tap.
    s.dropped?.let { d ->
        ScaledAlertDialog(
            scrollText = false,
            onDismissRequest = { vm.dismissDropped() },
            title = { Text("${d.model.name.substringAfterLast('/')} was dropped") },
            // Its own short text (5.8.58), scrolling if it must; no signs in it: they are on the two buttons.
            text = {
                androidx.compose.foundation.layout.Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                    Text(NpuRoom.window(d.model.name.substringAfterLast('/'), d.fill, d.mem, d.giveWay?.name?.substringAfterLast('/'), d.giveWay?.id == s.settings.helperModel, d.reason))
                }
            },
            confirmButton = { TextButton(onClick = { vm.makeRoomAndLoad() }) { BtnLabel("Make room", symbol = "↻", note = "Unload the model named in the text, load the dropped one, then load the other back") } },
            dismissButton = { TextButton(onClick = { vm.dismissDropped() }) { BtnLabel("Not now", symbol = "✕", note = "Leave the models as they are") } },
        )
    }

    s.swap?.let { sw ->
        val victimText = if (sw.victims.isNotEmpty()) sw.victims.joinToString(" and ") { "${it.name} (${pct(it.npuUsage)})" }
        else (sw.plan.candidateName ?: "another model") + (sw.plan.candidateNpu?.let { " (${pct(it)})" } ?: "")
        ScaledAlertDialog(
            onDismissRequest = { vm.cancelSwap() },
            title = { Text("Not enough NPU room") },
            text = {
                Text(
                    "${sw.targetName} needs ${pct(sw.plan.npuRequired)} of the NPU, but only " +
                        "${pct(sw.plan.npuAvailable)} is free" +
                        // Said, or the figures don't add up against the list (5.8.55).
                        (if (sw.real > 0) " (reckoned with ${pct(sw.real)} more than the Tiiny registers: the Store lists a newer share, Tiiny support measured it (flux-3-image-klein: about 36%), or this Tiiny was seen to take more in Tests → Memory test)" else "") +
                        ". Unload $victimText to make room?" +
                        // Said (5.8.86): on 21 Dec agreeing broke off DaisyRose-27B-Turbo's load twice, unsaid.
                        (if (sw.stillLoading.isNotEmpty()) "\n\n${sw.stillLoading.joinToString(" and ")} ${if (sw.stillLoading.size > 1) "are" else "is"} still loading: " +
                            "unloading breaks the load off. ⏳ Wait lets it finish first and then asks again." else "") +
                        (sw.nasJob?.let { "\n\n" + NasNow.swapWarn(it, NasNow.pauses()) } ?: "")
                )
            },
            confirmButton = {
                run { // A–Z (5.8.111): Unload & load, Wait; the dialog's own row wraps
                    TextButton(onClick = { vm.confirmSwap() }) { BtnLabel("Unload & load", symbol = "⇅", note = "Unload what the Tiiny named, then load the new model") }
                    if (sw.stillLoading.isNotEmpty()) TextButton(onClick = { vm.waitThenLoad() }) {
                        BtnLabel("Wait", symbol = "⏳", note = "Let the model that is loading finish (up to 4 minutes), then try this load again")
                    }
                }
            },
            dismissButton = { TextButton(onClick = { vm.cancelSwap() }) { BtnLabel("Cancel", symbol = "✕") } },
        )
    }
}

internal val FILTERS = listOf<Triple<String, String, (ModelInfo) -> Boolean>>(
    Triple("chat", "Chat", { it.isChat }),
    Triple("makes", "Makes things", { it.makesThings }),
    Triple("moe", "Mixture of experts", { it.isMoE }),
    Triple("sees", "Sees images", { it.isChat && it.seesImages }),
    Triple("thinks", "Thinks", { it.thinks }),
    Triple("translate", "Translates", { it.isChat && TranslateTop.has(it.id) }),
)

/** Each filter chip's long-press note (5.8.76: all six shared one, so with pictograms only none said which it was). */
internal val FILTER_NOTES = mapOf(
    "chat" to "Chat: only chat models",
    "makes" to "Makes things: only chat models that can call tools, so they can make images, speech and music in Chat",
    "moe" to "Mixture of experts: only models built from several experts",
    "sees" to "Sees images: only chat models that can look at an image",
    "thinks" to "Thinks: only models that can think before they answer",
    "translate" to "Translates: only the best three of Tests → Translate test (every chat model until it has run)",
)

/** The same filters for the Store's models (from what the Store lists), by the same keys. */
internal val STORE_FILTERS = mapOf<String, (StoreModel) -> Boolean>(
    "chat" to { it.isChat },
    "makes" to { it.makesThings },
    "moe" to { it.isMoE },
    "sees" to { it.seesImages },
    "thinks" to { it.thinksToo },
    "translate" to { it.isChat && TranslateTop.has(it.id) },
)

internal val SORTS = listOf("name" to "Name", "npu" to "NPU load", "rec" to "Recommended", "type" to "Type")

/** The Store sorts as Installed does, and by Newest (only the Store gives each model a date). */
// A–Z, as the menus, whatever the case: by the letters' codes "NPU load" came before "Name" (capital P before small a).
internal val STORE_SORTS = (SORTS + ("new" to "Newest")).sortedBy { it.second.lowercase() }

/** "👍 only the recommended": a filter key beside FILTERS'. */
internal const val REC_FILTER = "rec"

/**
 * The Models page's filter chips, the same on Installed and the Store: Chat, Makes things, Mixture of experts, Sees
 * images, Thinks, Translates, and 👍 (only the recommended).
 */
@androidx.compose.runtime.Composable
internal fun FilterChipsRow(filters: Set<String>, showRecs: Boolean, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier, onChange: (Set<String>) -> Unit) {
    androidx.compose.foundation.layout.Row(
        modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(Space.gap),
    ) {
        for ((key, label, _) in FILTERS) androidx.compose.material3.FilterChip(
            selected = key in filters, modifier = Modifier.hint(FILTER_NOTES[key] ?: label),
            onClick = { onChange(if (key in filters) filters - key else filters + key) },
            label = { TagText(label) },
        )
        if (showRecs) androidx.compose.material3.FilterChip(
            selected = REC_FILTER in filters, modifier = Modifier.hint("Only the recommended models (👍)"),
            onClick = { onChange(if (REC_FILTER in filters) filters - REC_FILTER else filters + REC_FILTER) },
            label = {
                // As the other filters: sign and word (or as Labels in Settings says).
                TagText("Recommended", modifier = androidx.compose.ui.Modifier.semantics { contentDescription = "Only recommended models" })
            },
        )
    }
}

/** Search by what a model is: every word typed must be in its name, id, type (or an everyday word for it), size or abilities. */
internal fun searchWords(query: String) = query.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }

internal fun searchHay(name: String, id: String, type: String, params: String, supported: List<String>) =
    listOf(name, id, type, TYPE_WORDS[type].orEmpty(), params, supported.joinToString(" ")).joinToString(" ").lowercase()

@Composable
internal fun SecretField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier.fillMaxWidth()) {
    var visible by remember { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // Shown: no screenshots meanwhile (5.8.21). With the app lock on, 👁 Show asks the phone's unlock first.
    SecureWhile(visible)
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        modifier = modifier,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ClearX(value.isNotEmpty(), { onChange("") })
                // ⧉ Copy: marked sensitive, cleared from the clipboard after 60 s.
                if (visible && value.isNotEmpty()) TextButton(onClick = { Clip.copy(ctx, value, label, secret = true) }, modifier = Modifier.hint("Copy")) { Text("⧉") }
                TextButton(onClick = {
                    var c: android.content.Context? = ctx
                    while (c is android.content.ContextWrapper && c !is androidx.fragment.app.FragmentActivity) c = c.baseContext
                    val act = c as? androidx.fragment.app.FragmentActivity
                    when {
                        visible -> visible = false
                        !Store(ctx).load().appLock -> visible = true
                        act != null -> AppLock.confirm(act, "Show $label") { visible = true }
                        // The lock is on but can't be asked here: not shown (never shown without it).
                        else -> WhyOff.say(ctx, "Open it where the app lock can be asked")
                    }
                }) { BtnLabel(if (visible) "Hide" else "Show", symbol = "👁", note = "Show or hide what's typed here") }
            }
        },
    )
}

@Composable
internal fun SettingDropdown(
    label: String, options: List<Pair<String, String>>, selected: String,
    /** The button's text for the chosen option, when the menu's own (with its explanation) is too long; null: the menu's. */
    shown: ((String) -> String)? = null,
    onSelect: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton( /* value chip */ onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            val text = shown?.invoke(selected) ?: options.firstOrNull { it.first == selected }?.second?.replace(MENU_TAIL, "") ?: selected
            Text((if (label.isBlank()) "" else "$label: ") + "$text  ▾", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        ScaledDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for ((v, l) in options) {
                // A heading inside the menu (5.8.87): said, not chosen.
                if (v == MENU_HEADING) Text(l, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Space.card, vertical = Space.tight))
                else WideMenuItem(text = {
                    // What stands after MENU_TAIL (a model's marks) is never cut: the part before it gives way.
                    if (MENU_TAIL in l) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(l.substringBefore(MENU_TAIL), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        Text(l.substringAfter(MENU_TAIL), maxLines = 1, softWrap = false)
                    } else Text(l, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }, onClick = { onSelect(v); open = false })
            }
        }
    }
}

/** The value of a [SettingDropdown] option that is a heading inside the menu, not a choice. */
internal const val MENU_HEADING = "\u0001heading"

/** Inside a [SettingDropdown] option's text: what follows is kept whole when the line is too long (the text before it is cut with "…"). */
internal const val MENU_TAIL = "\u0002"


/** SearXNG in Docker on the NAS, over SSH: what Settings → Web search → Set up SearXNG shows. */
internal val SEARX_STEPS = listOf(
    "1. Connect to the NAS with your SSH app (on Ugreen: Control Panel → Terminal → SSH on). Then make a folder and SearXNG's settings: " +
        "JSON answers on (the app needs them), the bot limiter off (it's only for you), a random secret." to
        "mkdir -p ~/searxng/config && cd ~/searxng\ncat > config/settings.yml <<EOF\nuse_default_settings: true\nserver:\n" +
        "  secret_key: \"$(openssl rand -hex 32)\"\n  limiter: false\n  image_proxy: false\nsearch:\n  formats:\n    - html\n    - json\nEOF",
    "2. Write the setup file (paste the whole block):" to
        "cat > docker-compose.yml <<'EOF'\nservices:\n  searxng:\n    image: searxng/searxng:latest\n    container_name: searxng\n" +
        "    restart: unless-stopped\n    ports:\n      - \"8888:8080\"\n    volumes:\n      - ./config:/etc/searxng\nEOF",
    "3. Start it (if \"compose\" isn't known: sudo docker-compose up -d):" to "sudo docker compose up -d",
    "4. Check it: after a few seconds the search should answer with {\"query\": \"test\"…; the last line shows the NAS's address (192.168.…). " +
        "If it doesn't answer, sudo docker logs searxng says why." to
        "curl -s \"http://localhost:8888/search?q=test&format=json\" | head -c 300; echo\nhostname -I",
    "5. Here in Settings: SearXNG address http://<NAS address>:8888, then Test. Later, to update SearXNG:" to
        "cd ~/searxng && sudo docker compose pull && sudo docker compose up -d",
    "6. Optional, after an update: delete the old images nothing uses any more, to free space on the NAS (images of " +
        "running containers stay):" to "sudo docker image prune -f",
)
