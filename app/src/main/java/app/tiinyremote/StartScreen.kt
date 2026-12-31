package app.tiinyremote

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay

/** One thing to do, as the Start page shows it. [key] stays the same across versions: the saved order uses it. */
private class Task(val key: String, val icon: String, val title: String, val sub: String, val go: () -> Unit)

/** The order you dragged the cards into (keys), kept on this phone; empty = the original order. */
private object StartOrder {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("start", 0)
    fun load(ctx: Context): List<String> = prefs(ctx).getString("order", "")!!.split(',').filter { it.isNotBlank() }
    fun save(ctx: Context, keys: List<String>?) = prefs(ctx).edit().apply { if (keys == null) remove("order") else putString("order", keys.joinToString(",")) }.apply()

    /** The tasks in the saved order; tasks the saved order doesn't know (added in a newer version) go at the end. */
    fun <T> apply(saved: List<String>, items: List<T>, keyOf: (T) -> String): List<T> {
        val byKey = items.associateBy(keyOf)
        return saved.mapNotNull { byKey[it] } + items.filter { keyOf(it) !in saved }
    }
}

/**
 * The Start page: what you can do, as tasks rather than models ("Translate a photo", "Make a song"). Each card opens
 * the right page and tool; the models are picked there as usual. (Sidebar ⚙ → Start with: Start, to open on it.)
 * Cards in a row are the same height, icons at the top; a long press picks a card up and drag puts it anywhere.
 */
@Composable
fun StartScreen(st: StudioViewModel, goTab: (Int) -> Unit, openTool: (String) -> Unit) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    fun tool(id: String) = openTool(id) // one step: Back returns to Start
    val speeds by st.tests.speedHistory.collectAsState()
    val grades by st.tests.qualityHistory.collectAsState()
    val speedLatest = speeds.firstOrNull()?.let { "Last: ${it.big} + ${it.small}, ${SpeedMath.verdictWord(it.bothGain).substringBefore(':')}" }
    // (Not the Science questions' results: they are no Quality level, 5.8.142.)
    val qualityLatest = grades.filter { !QualityMath.isApart(it.set) }.maxByOrNull { it.at }?.let { last ->
        grades.filter { it.at == last.at && !it.average.isNaN() }.maxByOrNull { it.average }?.let { "Best last time: ${it.model}, ${SpeedMath.f(it.average)}/10" }
    }
    val scienceLatest = ScienceMath.best(ScienceMath.rows(grades))
    val truthLatest = TruthMath.best(TruthMath.rows(grades))
    val decisions by st.tests.decisionHistory.collectAsState()
    val decisionLatest = decisions.maxByOrNull { it.at }?.let { last ->
        decisions.filter { it.at == last.at }.sortedWith(DecisionTest.RANK).firstOrNull()?.let { "Best last time: ${it.name}, ${it.right}/${it.asked}" }
    }
    // The original order: asking first, then making things, then the tests ("Original order" under the tiles brings it back).
    val tasks = listOf(
        Task("chat", "💬", "Ask anything", "Chat with a model on your Tiiny") { goTab(2) },
        Task("dictate", SIGN_MIC, "Dictate a question", "Speak; the answer comes as text") { goTab(2); Nav.dictate.value = System.currentTimeMillis() },
        Task("document", "📄", "Ask about a document", "Attach a PDF or text in Chat") { goTab(2); Nav.attachFile.value = System.currentTimeMillis() },
        Task("image", "🖼", "Make an image", "From a description") { tool("image") },
        Task("choose", "🧭", "Help me choose a model", "Say what you want to do") { st.askInChat(HELP_CHOOSE_DRAFT) },
        Task("translate", SIGN_TRANSLATE, "Translate", "A text, a photo or speech") { goTab(7) },
        Task("code", SIGN_CODE, "Build a web page", "The model writes it; preview it here") { goTab(8) },
        Task("automate", SIGN_AUTOMATE, "Automate something", "Daily email summaries, news, reminders") { goTab(5) },
        Task("edit", "✎", "Change an image", "Edit one of yours") { tool("edit") },
        Task("describe", "👁", "Describe an image", "What's in an image") { tool("describe") },
        Task("ocr", SIGN_OCR, "Read text (OCR)", "A receipt, a sign, a page, a screenshot") { tool("ocr") },
        Task("song", "🎵", "Make a song", "Style and lyrics, with vocals") { tool("song") },
        Task("speech", "🗣", "Read a text aloud", "In a voice, or your own") { tool("speech") },
        Task("transcribe", "👂", "Transcribe (ASR)", "Write down a recording or an audio file") { tool("transcribe") },
        Task("loop", "➰", "Make a music loop", "Short loops at a set tempo and key") { tool("loop") },
        Task("video", "🎬", "Make a short video", "From a scene or an image") { tool("video") },
        Task("mesh", "🧊", "Make a 3D model", "From an image") { tool("mesh") },
        Task("vectorise", "✒", "Vectorise an image (SVG)", "A logo, a diagram, a drawing") { tool("vectorise") },
        Task("gallery", SIGN_GALLERY, "See what you made", "Images, sound, video, 3D, texts") { goTab(6) },
        Task("decisiontest", "🔀", "Decision test", decisionLatest ?: "Which model decides how deeply to think?") { goTab(10); Nav.focus.value = "decision" },
        Task("qualitytest", "🎓", "Quality test", qualityLatest ?: "Which model answers best?") { goTab(10); Nav.focus.value = "quality" },
        Task("speedtest", "📊", "Speed test", speedLatest ?: "Is a helper beside your model worth it?") { goTab(10); Nav.focus.value = "speed" },
        Task("systemtest", "🩺", "System test", "Every connection and setting checked at once") { goTab(10); Nav.focus.value = "system" },
        // 5.8.141 (asked for 28 Dec 2026): the tests and Create's Text tools that had no tile. New tiles go to the end of
        // an order of your own, as every tile new in a version does (StartOrder.apply).
        Task("memorytest", "🧠", "Memory test", "What a model really takes of the NPU's memory") { goTab(10); Nav.focus.value = "memory" },
        Task("reusetest", "♻", "Reuse check", "How much of a long prompt the Tiiny doesn't read again") { goTab(10); Nav.focus.value = "reuse" },
        Task("sciencetest", "🔬", "Science test", scienceLatest ?: "Which model reckons science questions right?") { goTab(10); Nav.focus.value = "science" },
        Task("temperaturetest", "💭", "Temperature test", "Do two temperatures, thinking and answering, help a model?") { goTab(10); Nav.focus.value = "temperature" },
        Task("translatetest", SIGN_TRANSLATE, "Translate test", "Which model translates best?") { goTab(10); Nav.focus.value = "translate" },
        // 5.8.161: the Truth test.
        Task("truthtest", "⚖", "Truth test", truthLatest ?: "Which model makes nothing up and corrects a false claim?") { goTab(10); Nav.focus.value = "truth" },
        Task("classify", "🏷", "Classify text", "Yes/no, pick-one and score questions about a text") { tool("classify") },
        Task("embed", "🔗", "Compare texts", "How similar in meaning are a few texts?") { tool("embed") },
        Task("rerank", "🥇", "Rank documents", "Order texts by how well they answer a question") { tool("rerank") },
    )
    // The order: yours, A–Z by tile or by type, and with "Learn from use" the used tiles first; worked out when you
    // come to Start (never while you look at it, so nothing jumps).
    val look by StartLook.look.collectAsState()
    remember { StartLook.load(ctx) }
    fun ordered() = StartLook.order(look, tasks, StartOrder.load(ctx), { it.key }, { it.title }, StartLook.scores(ctx)).map { it.key }
    // One state for the whole visit (the drag gestures hold on to it); another order or learning sets it anew.
    var order by remember { mutableStateOf(ordered()) }
    LaunchedEffect(look.order, look.learn) { order = ordered() }
    var startSettings by remember { mutableStateOf(false) }
    if (startSettings) StartSettingsDialog(onForget = { order = ordered() }) { startSettings = false }
    val byKey = tasks.associateBy { it.key }
    val shown = order.mapNotNull { byKey[it] }

    // Dragging: which card, where the finger is (in root coordinates), where on the card it was grabbed.
    var dragging by remember { mutableStateOf<String?>(null) }
    var dragFrom by remember { mutableStateOf<List<String>>(emptyList()) }
    var finger by remember { mutableStateOf(Offset.Zero) }
    var grab by remember { mutableStateOf(Offset.Zero) }
    val bounds = remember { mutableStateMapOf<String, Rect>() }
    var viewport by remember { mutableStateOf(Rect.Zero) }
    val scroll = rememberScrollState()

    // The grid's places by position (not by card), and where the grid is: the place under the finger is found from
    // these, so a card that just moved can't be found under the finger again and bounce back.
    val slots = remember { Slots() }

    /** Moves the dragged card to the place under the finger. */
    fun follow() {
        val d = dragging ?: return
        val at = finger - slots.origin
        val to = slots.rects.indexOfFirst { it.contains(at) }
        val from = order.indexOf(d)
        if (to < 0 || from < 0 || to == from || to >= order.size) return
        order = order.toMutableList().apply { removeAt(from); add(to, d) }
    }

    /** Dragged by hand while another order (or learning) is on: your own order from now on, starting from what you see. */
    fun toOwn() {
        if (look.order != "own" || look.learn) StartLook.set(ctx, look.copy(order = "own", learn = false))
    }

    // Near the top or bottom edge while dragging: scroll, so a card can go anywhere on a long page.
    LaunchedEffect(dragging) {
        while (dragging != null) {
            val edge = 80f
            val step = when {
                finger.y < viewport.top + edge -> -18f
                finger.y > viewport.bottom - edge -> 18f
                else -> 0f
            }
            if (step != 0f) { scroll.scrollBy(step); follow() }
            delay(16)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { viewport = it.boundsInRoot() }) {
        val gap = 10.dp
        val cols = ((maxWidth - 32.dp + gap) / (160.dp + gap)).toInt().coerceAtLeast(1)
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(Space.page)) {
            // ⚙ Start's own settings: the tiles' order, learning from use, colours.
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
                Text("What would you like to do?", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                androidx.compose.material3.IconButton(onClick = { startSettings = true }, modifier = Modifier.hint("Start settings: order, learning, colours, checklist")) {
                    Icon(androidx.compose.material.icons.Icons.Filled.Settings, contentDescription = "Start settings: order, learning, colours, checklist")
                }
            }
            // ✅ Set-up checklist (5.8.21): what's set up, and a button for what isn't, until all is (or it's hidden).
            SetupChecklist()
            TileGrid(cols, gap, slots, Modifier.onGloballyPositioned { slots.origin = it.positionInRoot() }) {
                for (t in shown) key(t.key) {
                    val lifted = dragging == t.key
                    // Colour coding by type (Start settings): Create's kinds as shades of its colour.
                    val tint = if (look.colourStart) StartLook.typeOf(t.key).let { (ty, kind) -> StartLook.colour(ty, kind) } else null
                    val here = bounds[t.key]
                    Card(
                        Modifier
                            .zIndex(if (lifted) 1f else 0f)
                            .onGloballyPositioned { bounds[t.key] = Rect(it.positionInRoot(), it.size.toSize()) } // unclipped, also when partly scrolled away
                            .graphicsLayer {
                                if (lifted && here != null) {
                                    translationX = finger.x - grab.x - here.left
                                    translationY = finger.y - grab.y - here.top
                                    scaleX = 1.04f; scaleY = 1.04f
                                }
                            }
                            .then(if (lifted) Modifier.shadow(8.dp, CardDefaults.shape) else Modifier)
                            .pointerInput(t.key) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { at ->
                                        val r = bounds[t.key] ?: return@detectDragGesturesAfterLongPress
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        grab = at
                                        finger = Offset(r.left + at.x, r.top + at.y)
                                        dragging = t.key
                                        dragFrom = order
                                    },
                                    onDrag = { change, delta -> change.consume(); finger += delta; follow() },
                                    // Only a real move counts: a long press alone changes nothing (learning stays on).
                                    // Only a drag that started and moved a tile counts. A tap that opens a page also
                                    // cancels the waiting long-press: that once turned learning off.
                                    onDragEnd = { val was = dragging; dragging = null; if (was != null && order != dragFrom) { StartOrder.save(ctx, order); toOwn() } },
                                    onDragCancel = { val was = dragging; dragging = null; if (was != null && order != dragFrom) { StartOrder.save(ctx, order); toOwn() } },
                                )
                            }
                            .clickable(enabled = dragging == null, onClick = { StartLook.used(ctx, t.key); t.go() }),
                        colors = CardDefaults.cardColors(
                            containerColor = tint?.copy(alpha = 0.16f)?.compositeOver(MaterialTheme.colorScheme.surfaceContainerLow)
                                ?: MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ) {
                        // Icon and text start at the top, so icons line up across a row whatever the text's length.
                        Row(Modifier.padding(Space.card), verticalAlignment = Alignment.Top) {
                            SignText(t.icon, style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp), color = tint ?: MaterialTheme.colorScheme.primary)
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(t.title, style = MaterialTheme.typography.titleSmall)
                                Text(t.sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            val original = tasks.map { it.key }
            if (look.order == "own" && !look.learn && order != original) TextButton(
                onClick = { order = original; StartOrder.save(ctx, null) },
                modifier = Modifier.padding(top = 6.dp),
            ) { BtnLabel("Original order", symbol = SIGN_REFRESH, note = "Put the cards back as the app came") }
        }
    }
}

/** The grid's places by position, and where the grid is on the screen (set by [TileGrid] and Start). */
private class Slots {
    var rects: List<Rect> = emptyList()
    var origin = Offset.Zero
}

/**
 * Cards in [cols] equal columns; every card in a row as tall as the tallest one in it (measured by its natural
 * height first), so rows line up. One parent for all cards: a card dragged to another row keeps its gesture.
 */
@Composable
private fun TileGrid(cols: Int, gap: androidx.compose.ui.unit.Dp, slots: Slots, modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { items, c ->
        val g = gap.roundToPx()
        val w = ((c.maxWidth - g * (cols - 1)) / cols).coerceAtLeast(0)
        val rows = items.chunked(cols)
        val heights = rows.map { row -> row.maxOf { it.maxIntrinsicHeight(w) } }
        val placed = rows.mapIndexed { i, row -> row.map { it.measure(Constraints.fixed(w, heights[i])) } }
        val total = heights.sum() + g * (rows.size - 1).coerceAtLeast(0)
        val rects = ArrayList<Rect>(items.size)
        var top = 0
        rows.forEachIndexed { i, row ->
            row.indices.forEach { j -> rects.add(Rect((j * (w + g)).toFloat(), top.toFloat(), (j * (w + g) + w).toFloat(), (top + heights[i]).toFloat())) }
            top += heights[i] + g
        }
        slots.rects = rects
        layout(c.maxWidth, total) {
            var y = 0
            placed.forEachIndexed { i, row ->
                row.forEachIndexed { j, p -> p.place(j * (w + g), y) }
                y += heights[i] + g
            }
        }
    }
}

/** Start's ⚙: the tiles' order, "Learn from use" within it, and colour coding by type (on Start, and elsewhere). */
@Composable
private fun StartSettingsDialog(onForget: () -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val look by StartLook.look.collectAsState()
    fun put(l: StartLook.Look) = StartLook.set(ctx, l)
    // Asked in a window of its own, over this one.
    var learnt by remember { mutableStateOf(StartLook.learnt(ctx)) }
    var askForget by remember { mutableStateOf(false) }
    if (askForget) ScaledAlertDialog(
        onDismissRequest = { askForget = false },
        title = { Text("⊘ Forget learning?") },
        text = { Text("Every counted use is forgotten; the tiles go back to the order chosen above. This can't be undone.") },
        confirmButton = { TextButton(onClick = { StartLook.forget(ctx); learnt = false; askForget = false; onForget() }) { BtnLabel("Forget", symbol = "⊘", note = "Forget it now") } },
        dismissButton = { TextButton(onClick = { askForget = false }) { BtnLabel("Cancel", symbol = "✕") } },
    )
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        title = { ClosableTitle(onClose) { Text("Start settings") } }, // 5.8.112: the one window of the app without a ✕
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Order of the tiles", style = MaterialTheme.typography.titleSmall)
                for ((k, l, d) in listOf(
                    Triple("az", "A–Z by tile", "Alphabetical by the tiles' names."),
                    Triple("type", "A–Z by type", "Automate, Chat, Code, Create (3D, Audio, Image, Text, Video), Test, Translate; each type's tiles alphabetical."),
                    Triple("own", "Your order", "As you drag them (long-press a tile)."),
                )) Row(
                    Modifier.fillMaxWidth().clickable { put(look.copy(order = k)) }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    androidx.compose.material3.RadioButton(selected = look.order == k, onClick = { put(look.copy(order = k)) })
                    Column {
                        Text(l, style = MaterialTheme.typography.bodyLarge)
                        Text(d, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                StartSwitch(
                    "Learn from use", look.learn,
                    "The tiles you use most come first, recent use counting more (one stopped moves down over a few weeks); " +
                        "within each type when sorted by type, the others in the order above. The order changes only when you come " +
                        "back to Start.",
                ) { put(look.copy(learn = it)) }
                // Forgets what was learnt; asks first (it can't be undone).
                TextButton(onClick = { askForget = true }, enabled = learnt, modifier = Modifier.whyOff(off(!learnt to "Nothing learnt yet."))) { BtnLabel("Forget learning", symbol = "⊘", note = "Forget which tasks you use most; asks first") }
                Text("Colours by type", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp))
                StartSwitch("On Start", look.colourStart, "Each type its colour; Create's kinds as shades of Create's.") { put(look.copy(colourStart = it)) }
                StartSwitch("Elsewhere", look.colourElse, "The same colours in the bottom bar, Create's kinds and the page titles.") { put(look.copy(colourElse = it)) }
                Explain("The colours are told apart with the common kinds of colour blindness too, and the pictograms stay.")
                Text("Set-up checklist", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp))
                StartSwitch("Show it", !SetupList.hidden(ctx), "At the top of Start, as long as something you have isn't set up; nothing shows once all is done.") { SetupList.set(ctx, !it) }
            }
        },
        confirmButton = {},
    )
}

@Composable
private fun StartSwitch(title: String, on: Boolean, about: String, set: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        androidx.compose.material3.Switch(checked = on, onCheckedChange = set)
    }
}


/** Whether Start's set-up checklist is hidden (its Hide; Start settings shows it again, 5.8.44). */
private object SetupList {
    private val state = mutableStateOf<Boolean?>(null)
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("start", 0)
    fun hidden(ctx: Context): Boolean = state.value ?: prefs(ctx).getBoolean("setup_hidden", false)
    fun set(ctx: Context, hide: Boolean) { state.value = hide; prefs(ctx).edit().putBoolean("setup_hidden", hide).apply() }
}

/** Start's set-up checklist: the Tiiny, unlocking, and what you have (a calendar, email, a NAS, a VPN); ✓ or a button to it. */
@Composable
private fun SetupChecklist() {
    val ctx = LocalContext.current
    if (SetupList.hidden(ctx)) return
    val s = remember { Store(ctx).load() }
    val conn = remember { AutoStore(ctx).connectors() }
    // Calendar (5.8.44): the phone's calendar allowed and, with a NAS, an iCal link entered; the line says which is missing.
    val calAllowed = androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.READ_CALENDAR) == android.content.pm.PackageManager.PERMISSION_GRANTED
    val calLink = !Have.nas(ctx) || conn.icsLinks.any { it.isNotBlank() }
    val calWhat = "Calendar for automations" + when {
        calAllowed && calLink -> ""
        !calAllowed && !calLink -> ": access and the NAS's iCal link missing"
        !calAllowed -> ": access to the phone's calendar missing"
        else -> ": the NAS's iCal link missing"
    }
    // (what, done, where it's set up: a Nav request)
    val items = listOfNotNull(
        Triple("Tiiny: address and API key", s.tiinyConfigured, "settings"),
        Triple("Unlocking after a restart", s.directConfigured || s.nasConfigured, "settings"),
        Triple("NAS agent", conn.nasReady, "automations").takeIf { Have.nas(ctx) },
        Triple("VPN (WireGuard or Tailscale)", s.vpnConfigured || Tailscale.saved(ctx) != null, "vpn").takeIf { Have.vpn(ctx) || Tailscale.saved(ctx) != null },
        Triple(calWhat, calAllowed && calLink, "automations").takeIf { Have.calendar(ctx) },
        Triple("Email for automations", conn.mailboxes.isNotEmpty(), "automations").takeIf { Have.email(ctx) },
    )
    if (items.all { it.second }) return
    androidx.compose.material3.Card(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
        Column(Modifier.padding(Space.card)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Set up · ${items.count { it.second }} of ${items.size} done", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                androidx.compose.material3.TextButton(onClick = { SetupList.set(ctx, true) }) { BtnLabel("Hide", symbol = "✕", note = "Hide this checklist; Start settings shows it again") }
            }
            for ((what, done, go) in items) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (done) "✓" else "○", color = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 8.dp))
                Text(what, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                if (!done) androidx.compose.material3.TextButton(onClick = { Nav.request.value = go }) { BtnLabel("Set up", note = "Opens where this is set up", link = true) }
            }
        }
    }
}
