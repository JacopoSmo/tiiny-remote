@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.tiinyremote

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import androidx.compose.runtime.derivedStateOf

// ---------------- chat ----------------

@Composable
fun ChatScreen(s: UiState, vm: MainViewModel, st: StudioViewModel) {
    val msgs by st.chat.collectAsState()
    val busy by st.chatBusy.collectAsState()
    val current by st.currentChat.collectAsState()
    // What's being typed is kept per chat (also when another app, WireGuard say, takes over the screen meanwhile).
    var input by remember(current) { mutableStateOf(st.draftOf(current)) }
    LaunchedEffect(input, current) { st.setDraft(current, input) }
    var depth by rememberSaveable { mutableStateOf(st.setting("chat.depth", "auto").takeIf { it in DEPTHS } ?: "auto") }
    var chatMode by rememberSaveable { mutableStateOf(st.setting("chat.mode", "normal")) }
    var suggest by rememberSaveable { mutableStateOf(st.setting("chat.suggest", "1") == "1") }
    fun setDepth(d: String) { depth = d; st.setSetting("chat.depth", d) }
    fun setMode(m: String) { chatMode = m; st.setSetting("chat.mode", m) }
    fun toggleSuggest() { suggest = !suggest; st.setSetting("chat.suggest", if (suggest) "1" else "0") }
    // 📌 Keep the chat model loaded (5.8.45; on to start with): what Chat makes doesn't unload the chat model.
    var keepModel by remember { mutableStateOf(st.keepChatModel()) }
    fun toggleKeepModel() { keepModel = !keepModel; st.setSetting("chat.keepmodel", if (keepModel) "1" else "0") }
    val noRoom by st.noRoomAsk.collectAsState()
    val makeHold by st.makeHold.collectAsState()
    val suggestions by st.suggestions.collectAsState()
    val helperBusy by st.helper.collectAsState()
    val readingKey by st.reading.collectAsState()
    // 🗣 Read answers aloud (5.8.124): one setting for all chats; the chat whose answer is read as it is written.
    var readLive by remember { mutableStateOf(st.setting(ReadLive.SETTING, "0") == "1") }
    val liveReading by st.liveReading.collectAsState()
    val liveReadSaid by st.liveReadSaid.collectAsState()
    // The helper's job ended, a failure included: no answer is marked as being spoken any more.
    LaunchedEffect(helperBusy) { if (helperBusy == null) st.readingOver() }
    var quick by remember { mutableStateOf<Pair<String, String>?>(null) } // a summary or translation: title to text
    var undoDraft by remember(current) { mutableStateOf<String?>(null) } // the message before the last ✎ rewrite (per chat)
    var canMake by rememberSaveable { mutableStateOf(true) }
    var web by rememberSaveable { mutableStateOf(st.setting("chat.web", "0") == "1") }
    val hasSearx = s.settings.searchMode != "searx" || s.settings.searxUrl.isNotBlank() // web search is available
    var image by remember { mutableStateOf<List<PickedImage>>(emptyList()) } // up to 3 (MultiImage)
    var fullSize by remember { mutableStateOf<Set<PickedImage>>(emptySet()) } // marked ◎ Full size (ChatImages)
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var shrinkHintHidden by remember { mutableStateOf<Set<String>>(emptySet()) }
    var queued by remember { mutableStateOf(false) } // the message waits for the Tiiny (doSend)
    // 🔍 Search this chat: the messages with every word, framed; ↑ ↓ steps through them.
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    // Opened from History's search: the same words searched here, at the newest match (5.8.21).
    val searchAsked by Nav.chatSearch.collectAsState()
    LaunchedEffect(searchAsked) { searchAsked?.let { q -> searching = true; query = q; Nav.chatSearch.value = null } }
    var hitAt by remember { mutableStateOf(0) }
    // 🔁 Another model: the question it's for, then the model (loaded first if needed).
    var anotherFor by remember { mutableStateOf<ChatMsg?>(null) }
    var askPending by remember { mutableStateOf<Pair<ChatMsg, String>?>(null) }
    val locked by st.lockedChats.collectAsState()
    val saving by st.saving.collectAsState()
    val unreadable by st.unreadable.collectAsState()
    var encryptAsk by remember { mutableStateOf(false) }
    var encryptWhy by remember { mutableStateOf<String?>(null) }
    var lockNeeded by remember { mutableStateOf(false) }
    fun toggleEncrypt() {
        if (st.isEncrypted(current)) st.setEncrypted(current, false)
        else AppLock.cannot(ctx)?.let { encryptWhy = it } ?: run { encryptAsk = true }
    }
    var files by remember { mutableStateOf<List<PickedFile>>(emptyList()) } // documents attached to the next message (up to 5)
    // Another chat opened: what was attached (and a message waiting for the Tiiny) stays with the chat it was meant
    // for, not the next one: a document attached in one chat never goes out in another. Before the effect below, so a
    // result handed to a new chat (🔬 Analyse) is attached after the clearing, not cleared by it.
    var attachedIn by remember { mutableStateOf(current) }
    LaunchedEffect(current) {
        if (current != attachedIn) {
            image = emptyList(); fullSize = emptySet(); files = emptyList(); queued = false
            attachedIn = current
        }
    }
    // A result sent here from Create or the Gallery: attached to the next message.
    val handed by st.toChat.collectAsState()
    LaunchedEffect(handed) {
        handed?.let { h ->
            (listOfNotNull(h.image) + h.moreImages).takeIf { it.isNotEmpty() }?.let { image = (image + it).takeLast(MultiImage.MAX) }
            h.file?.let { files = if (h.shared) (files + it).takeLast(5) else listOf(it) }
            // A question to finish (from Models → Store): in the box, with "Can make things" on so it can look up models.
            h.draft?.let { if (h.shared) input = listOf(input, it).filter { s -> s.isNotBlank() }.joinToString("\n") else { input = it; canMake = true } }
            h.source?.let { st.nameFromSource(it) }
            st.toChatTaken()
        }
    }
    var attachError by remember { mutableStateOf<String?>(null) }
    // Share the chat as text or PDF: one way for the compact menu and the wide row's button (5.8.22).
    fun shareChat(pdf: Boolean) {
        val title = st.chatList.value.firstOrNull { it.id == current }?.title?.takeIf { it.isNotBlank() } ?: "Chat"
        val shown = msgs
        scope.launch {
            // A long chat's PDF takes a moment: made off the main thread.
            runCatching { withContext(kotlinx.coroutines.Dispatchers.IO) { ChatExport.prepare(ctx, title, shown, pdf) } }
                .onSuccess { runCatching { ctx.startActivity(it) } }
                .onFailure { attachError = "Couldn't share the chat: ${it.message}" }
        }
    }
    // ✎ Edit and ask again (5.8.22): the newest question back into the box with its images and file; ↶ Undo above the box.
    // A question given back unsent (■ Stop before the answer started): into the box, when it's empty.
    val returned by st.returned.collectAsState()
    LaunchedEffect(returned, current) {
        val r = returned ?: return@LaunchedEffect
        if (r.first != current) return@LaunchedEffect
        if (input.isBlank()) input = r.second
        r.third?.let { attachError = it }
        st.returnedTaken()
    }
    fun editQuestion() {
        // Something typed already: not overwritten.
        if (input.isNotBlank() || image.isNotEmpty() || files.isNotEmpty()) { attachError = "Send or clear what's in the box first, then ✎ Edit."; return }
        val (q, f) = st.editLast(current) ?: return
        input = q.text
        files = listOfNotNull(f)
        scope.launch {
            val pics = withContext(Dispatchers.IO) { (listOfNotNull(q.image) + q.moreImages).mapNotNull { ChatImages.picked(it) } }
            image = pics
            fullSize = q.fullImages.mapNotNull { pics.getOrNull(it) }.toSet()
        }
    }
    // The messages as a list that draws only what's on screen (5.8.21): long chats open and stream quickly. Its
    // items: a head (notes above the messages), one per message, and a foot (follow-ups, buttons).
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    // The app's own scrolling to the end is under way: not a move of the user's finger (see [follow]).
    var auto by remember { mutableStateOf(false) }
    suspend fun toEnd(animated: Boolean) {
        val last = list.layoutInfo.totalItemsCount - 1
        if (last < 0) return
        auto = true
        try {
            if (animated) list.animateScrollToItem(last) else list.scrollToItem(last)
            list.scrollBy(1_000_000f) // the end of a tall last item too
        } finally {
            auto = false
        }
    }
    /** How far the newest content is below the screen's bottom (px); 0 at the end. */
    fun belowEnd(): Int {
        val info = list.layoutInfo
        val lastSeen = info.visibleItemsInfo.lastOrNull() ?: return 0
        // The foot (the last item) is often 0 px tall: the newest message counts as the end too.
        if (lastSeen.index < info.totalItemsCount - 2) return Int.MAX_VALUE
        return (lastSeen.offset + lastSeen.size - info.viewportEndOffset).coerceAtLeast(0)
    }
    var lastCount by remember { mutableStateOf(0) }
    /** ⤒ was pressed: the chat stays where you are until you're back at the end (⤓, or scrolling down). */
    var held by remember(current) { mutableStateOf(false) }
    val atEnd by remember { derivedStateOf { !list.canScrollForward } }
    LaunchedEffect(atEnd) { if (atEnd) held = false }
    // Whether a growing answer is followed to its end (5.8.158). Your finger decides: any scroll of yours lets go at
    // once, and it follows again only when that scroll comes to rest at the very end. Until now it followed whenever
    // you were within half a screen of the end, so with the end of an answer in sight (its Sources) every new piece
    // pulled the chat back down, and scrolling up a little was undone at once.
    var follow by remember(current) { mutableStateOf(true) }
    val endSlack = with(androidx.compose.ui.platform.LocalDensity.current) { 48.dp.toPx() }
    LaunchedEffect(list, current) {
        androidx.compose.runtime.snapshotFlow { list.isScrollInProgress }.collect { moving ->
            if (!auto) follow = !moving && belowEnd() <= endSlack
        }
    }
    val ideasNow = suggestions[current]
    LaunchedEffect(msgs.size, msgs.lastOrNull()?.text?.length, msgs.lastOrNull()?.reasoning?.length, ideasNow) {
        // A new message always shows; a streaming answer follows only while you're at its end, so reading higher up stays put.
        val near = follow && !held && !list.isScrollInProgress
        if (msgs.size != lastCount || near) {
            if (msgs.size != lastCount) held = false
            toEnd(animated = msgs.size != lastCount)
            follow = true
        }
        lastCount = msgs.size
    }
    val ui = LocalUi.current
    // Switching chats (or reopening one from History) jumps to the end; again while the messages are still being laid
    // out (a long chat takes a moment), so it really lands on the newest message.
    LaunchedEffect(current) {
        repeat(8) {
            // Opened from History's search: it goes to the match instead.
            if (searching) return@LaunchedEffect
            toEnd(animated = false)
            kotlinx.coroutines.delay(120)
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = Space.page)) {
        Spacer(Modifier.height(Space.tight))
        var options by remember { mutableStateOf(false) }
        // The fast helper (Settings): on, it's used and loaded if it isn't; off, it isn't used even when loaded.
        val helperM = s.models.firstOrNull { it.id == s.settings.helperModel && it.isChat }
        val helperShown = helperM != null && s.settings.helperOn
        fun toggleHelper() {
            val on = !s.settings.helperOn
            vm.setDisplay(s.settings.copy(helperOn = on))
            if (on && helperM != null && !helperM.onNpu && helperM.id !in s.working) vm.load(helperM)
        }
        var sub by remember { mutableStateOf<String?>(null) } // "depth" or "mode": the menu shows that choice
        PickRecommendedOnOpen("chat", { it.isChat }, s, st, fresh = msgs.isEmpty())
        var model: ModelInfo? = null
        val modeLabel = CHAT_MODES.firstOrNull { it.first == chatMode }?.second ?: "Normal"
        if (ui.compact) {
            // One line: model picker and a menu with the chat options.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { model = ModelPicker("chat", { it.isChat }, s, vm, st) }
                val thinksNow = model?.thinks == true
                val shownDepth = if (model?.alwaysThinks == true && depth == "off") "low" else depth
                Box {
                    TextButton(onClick = { options = true }, modifier = Modifier.testTag("chat_options").hint("Chat options (the signs: what's on)")) {
                        SignText(listOfNotNull(
                            if (thinksNow && shownDepth != "off") sign("Thinking") else null,
                            if (canMake) sign("Can make things") else null,
                            if (web && hasSearx) sign("Web search") else null,
                            if (suggest) sign("Suggestions") else null,
                            if (helperShown) sign("Helper") else null,
                            if (chatMode != "normal") sign(modeLabel) else null,
                        ).joinToString("").ifEmpty { "⋯" } + " ▾")
                    }
                    ScaledDropdownMenu(expanded = options, onDismissRequest = { options = false; sub = null }) {
                        when (sub) {
                            "depth" -> {
                                DropdownMenuItem(text = { Text("◂ Back") }, onClick = { sub = null })
                                DepthSlider(depth, model?.alwaysThinks == true, model?.id, listOf("chat")) { setDepth(it) }
                            }
                            "mode" -> {
                                DropdownMenuItem(text = { Text("◂ Back") }, onClick = { sub = null })
                                ModeChoices(chatMode) { setMode(it); sub = null }
                            }
                            "share" -> {
                                DropdownMenuItem(text = { Text("◂ Back") }, onClick = { sub = null })
                                for ((pdf, label) in listOf(true to "As PDF", false to "As text")) DropdownMenuItem( // A to Z (5.8.156)
                                    text = { Text(label) },
                                    onClick = { options = false; sub = null; shareChat(pdf) },
                                )
                            }
                            else -> {
                                // Switches A–Z, then Mode and Thinking, then the actions A–Z.
                                DropdownMenuItem(text = { SignText((if (canMake) "☑ " else "☐ ") + sign("Can make things") + " Can make things") }, onClick = { canMake = !canMake })
                                DropdownMenuItem(
                                    text = { SignText((if (st.isEncrypted(current)) "☑ " else "☐ ") + "🔒 Encrypt" + if (!saving) " (not while incognito)" else "") },
                                    enabled = current !in locked && current !in unreadable && !busy && saving, modifier = Modifier.whyOff(off((current in locked) to "Open it first (🔓 Open).", (current in unreadable) to "This chat can't be read any more.", busy to "Wait for the answer first.", !saving to "Not while incognito.")),
                                    onClick = { options = false; toggleEncrypt() },
                                )
                                DropdownMenuItem(
                                    text = { SignText(if (helperM == null) "☐ Helper: choose one in Tests" else (if (s.settings.helperOn) "☑ " else "☐ ") + sign("Helper") + " Helper") },
                                    enabled = helperM != null, modifier = Modifier.whyOff(off((helperM == null) to "No helper model: choose one in Tests.")),
                                    onClick = { toggleHelper() },
                                )
                                DropdownMenuItem(text = { SignText((if (keepModel) "☑ " else "☐ ") + sign("Keep chat model") + " Keep chat model") }, onClick = { toggleKeepModel() })
                                DropdownMenuItem(text = { SignText((if (readLive) "☑ " else "☐ ") + "🗣 Read answers aloud") }, onClick = { readLive = !readLive; st.readLiveSwitched(readLive, s.models) })
                                DropdownMenuItem(text = { SignText((if (suggest) "☑ " else "☐ ") + sign("Suggestions") + " Suggestions") }, onClick = { toggleSuggest() })
                                DropdownMenuItem(
                                    text = { SignText((if (web && hasSearx) "☑ " else "☐ ") + sign("Web search") + " Web search") },
                                    enabled = hasSearx, modifier = Modifier.whyOff(off(!hasSearx to "Web search needs SearXNG: Settings → Web search.")),
                                    onClick = { web = !web; st.setSetting("chat.web", if (web) "1" else "0") },
                                )
                                DropdownMenuItem(text = { SignText("🎚 Mode: $modeLabel  ▸") }, onClick = { sub = "mode" })
                                DropdownMenuItem(
                                    text = { SignText("💭 Thinking: " + (if (thinksNow) DEPTH_LABELS[shownDepth] else "—") + "  ▸") },
                                    enabled = thinksNow, modifier = Modifier.whyOff(off(!thinksNow to "This model doesn't think: nothing to set.")),
                                    onClick = { sub = "depth" },
                                )
                                DropdownMenuItem(text = { SignText("＋ New chat") }, enabled = msgs.isNotEmpty() || current in locked || current in unreadable, modifier = Modifier.whyOff(off((msgs.isEmpty() && current !in locked && current !in unreadable) to "This chat is new already.")), onClick = { st.newChat(); options = false })
                                DropdownMenuItem(
                                    text = { SignText("🔍 Search") }, enabled = msgs.isNotEmpty(), modifier = Modifier.whyOff(off(msgs.isEmpty() to "Nothing in this chat yet.")),
                                    onClick = { options = false; searching = true },
                                )
                                DropdownMenuItem(
                                    text = { SignText("$SIGN_SHARE Share  ▸") }, enabled = msgs.isNotEmpty() && !busy,
                                    modifier = Modifier.whyOff(off(msgs.isEmpty() to "Nothing in this chat yet.", busy to "Wait for the answer first.")),
                                    onClick = { sub = "share" },
                                )
                                DropdownMenuItem(
                                    text = { SignText("📝 Summarise") },
                                    enabled = msgs.isNotEmpty() && !busy && helperBusy == null, modifier = Modifier.whyOff(off(msgs.isEmpty() to "Nothing in this chat yet.", busy to "Wait for the answer first.", (helperBusy != null) to WhyOff.HELPER)),
                                    onClick = { options = false; st.summariseChat(s.models) { quick = "Summary of this chat" to it } },
                                )
                            }
                        }
                    }
                }
            }
        } else {
            model = ModelPicker("chat", { it.isChat }, s, vm, st)
        }
        val thinks = model?.thinks == true
        val makes = model?.makesThings == true
        // ↻ Again with more room (in the newest answer's row since 5.8.22): the question again as it was, its images and file too.
        fun moreRoom(more: Boolean = true) {
            val m = model ?: return
            st.againWithMoreRoom(current, more)?.let { (q, f) ->
                st.send(m.id, q.text, q.image, if (thinks) depth else "off", chatMode, canMake, web && hasSearx, suggest, s.models, f,
                    moreImages = q.moreImages, fullImages = q.fullImages)
            }
        }
        if (!ui.compact) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag("chat_options_row").horizontalScroll(rememberScrollState())) {
            // As in the options menu: switches A–Z, then Mode and Thinking, then the actions A–Z.
            FilterChip(selected = canMake, onClick = { canMake = !canMake }, label = { TagText("Can make things") }, modifier = Modifier.hint("Can make things: the model may make and edit images, speak, make music and find models for you"))
            Spacer(Modifier.width(Space.gap))
            FilterChip(
                selected = st.isEncrypted(current), enabled = current !in locked && current !in unreadable && !busy && saving, modifier = Modifier.whyOff(off((current in locked) to "Open it first (🔓 Open).", (current in unreadable) to "This chat can't be read any more.", busy to "Wait for the answer first.", !saving to "Not while incognito.")).hint("Keep this chat's file encrypted with a key that stays on this phone"),
                onClick = { toggleEncrypt() }, label = { Text("🔒 Encrypt") },
            )
            Spacer(Modifier.width(Space.gap))
            if (helperM != null) {
                FilterChip(selected = s.settings.helperOn, onClick = { toggleHelper() }, label = { TagText("Helper") }, modifier = Modifier.hint("The fast helper model: on, it's used and loaded if needed; off, it isn't used"))
            }
            Spacer(Modifier.width(Space.gap))
            FilterChip(selected = keepModel, onClick = { toggleKeepModel() }, label = { TagText("Keep chat model") }, modifier = Modifier.hint("Keep chat model: an image, an edit or a song made in the chat doesn't unload the chat model: a model that fits beside it is used, and the helper and the always-ready models make room. Afterwards ♻ Make more with it? asks before they come back"))
            Spacer(Modifier.width(Space.gap))
            FilterChip(selected = suggest, onClick = { toggleSuggest() }, label = { TagText("Suggestions") }, modifier = Modifier.hint("Suggestions: follow-up ideas under each answer"))
            Spacer(Modifier.width(Space.gap))
            FilterChip(selected = web && hasSearx, onClick = { web = !web; st.setSetting("chat.web", if (web) "1" else "0") }, enabled = hasSearx, modifier = Modifier.whyOff(off(!hasSearx to "Web search needs SearXNG: Settings → Web search.")).hint("Web search: the model may search the web and read pages"), label = { TagText("Web search") })
            Spacer(Modifier.width(Space.gap))
            Box {
                FilterChip(selected = chatMode != "normal", onClick = { sub = "mode" }, label = { SignText("🎚 Mode: $modeLabel ▾") }, modifier = Modifier.hint("How it answers: Normal, Socratic (guides you with questions) or Student (teaches)"))
                ScaledDropdownMenu(expanded = sub == "mode", onDismissRequest = { sub = null }) {
                    ModeChoices(chatMode) { setMode(it); sub = null }
                }
            }
            Spacer(Modifier.width(Space.gap))
            Box {
                val shownDepth = if (model?.alwaysThinks == true && depth == "off") "low" else depth
                FilterChip(
                    selected = thinks && shownDepth != "off",
                    onClick = { sub = "depth" },
                    enabled = thinks, modifier = Modifier.whyOff(off(!thinks to "This model doesn't think: nothing to set.")).hint("How deeply the model thinks before answering, and its room per depth"),
                    label = { SignText("💭 Thinking: ${if (thinks) DEPTH_LABELS[shownDepth] else "—"} ▾") },
                )
                ScaledDropdownMenu(expanded = sub == "depth", onDismissRequest = { sub = null }) {
                    DepthSlider(depth, model?.alwaysThinks == true, model?.id, listOf("chat")) { setDepth(it) }
                }
            }
            Spacer(Modifier.width(Space.gap))
            TextButton(onClick = { st.newChat() }, enabled = msgs.isNotEmpty() || current in locked || current in unreadable, modifier = Modifier.whyOff(off((msgs.isEmpty() && current !in locked && current !in unreadable) to "This chat is new already."))) { BtnLabel("New chat", symbol = SIGN_ADD, note = "Start an empty chat; this one stays in History") }
            Spacer(Modifier.width(Space.gap))
            if (msgs.isNotEmpty()) SearchButton("Find words in this chat") { searching = true }
            Spacer(Modifier.width(Space.gap))
            // Share (as text or PDF), as in the compact menu (5.8.22: the wide row had none).
            var shareOpen by remember { mutableStateOf(false) }
            Box {
                TextButton(onClick = { shareOpen = true }, enabled = msgs.isNotEmpty() && !busy,
                    modifier = Modifier.whyOff(off(msgs.isEmpty() to "Nothing in this chat yet.", busy to "Wait for the answer first."))) { BtnLabel("Share", androidx.compose.material.icons.Icons.Filled.Share, note = "The whole chat as text or PDF, to another app") }
                ScaledDropdownMenu(expanded = shareOpen, onDismissRequest = { shareOpen = false }) {
                    for ((pdf, label) in listOf(false to "As text", true to "As PDF"))
                        DropdownMenuItem(text = { Text(label) }, onClick = { shareOpen = false; shareChat(pdf) })
                }
            }
            Spacer(Modifier.width(Space.gap))
            TextButton(
                onClick = { st.summariseChat(s.models) { quick = "Summary of this chat" to it } },
                enabled = msgs.isNotEmpty() && !busy && helperBusy == null, modifier = Modifier.whyOff(off(msgs.isEmpty() to "Nothing in this chat yet.", busy to "Wait for the answer first.", (helperBusy != null) to WhyOff.HELPER)),
            ) { BtnLabel("Summarise", symbol = "📝", note = "A short summary of this chat, by the helper or the chat model") }
        }
        encryptWhy?.let { w -> ScaledAlertDialog(onDismissRequest = { encryptWhy = null }, title = { Text("🔒 Encrypt this chat") }, text = { Text(w) },
            confirmButton = { TextButton(onClick = { encryptWhy = null }) { BtnLabel("OK", symbol = "✓") } }) }
        // An open encrypted chat: no screenshots meanwhile (5.8.21).
        SecureWhile(st.isEncrypted(current) && current !in locked && current !in unreadable)
        // 🔁 Another model: pick one; one that isn't loaded is loaded first, then asked.
        anotherFor?.let { q ->
            val others = s.models.filter { it.isChat && it.id != model?.id && (q.image == null || it.seesImages) }
            ScaledAlertDialog(
                scrollText = false,
                onDismissRequest = { anotherFor = null },
                title = { ClosableTitle({ anotherFor = null }) { Text("🔁 Ask another model") } },
                text = {
                    Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                        Text("The same question, with the chat up to it; the answer comes at the end, named. ● loaded; others load first.", style = MaterialTheme.typography.bodySmall)
                        if (others.isEmpty()) Text("No other chat model on the Tiiny" + if (q.image != null) " that sees images." else ".", style = MaterialTheme.typography.bodySmall)
                        for (o in others.sortedWith(compareByDescending<ModelInfo> { it.running }.thenBy { it.name.lowercase() })) WideMenuItem(
                            text = { Text((if (o.running) "● " else "○ ") + o.name, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                            onClick = { anotherFor = null; askPending = q to o.id; if (!o.running) s.models.firstOrNull { it.id == o.id }?.let { vm.load(it) } },
                        )
                    }
                },
                confirmButton = {},
            )
        }
        LaunchedEffect(askPending, s.models, busy) {
            val (q, mid) = askPending ?: return@LaunchedEffect
            val o = s.models.firstOrNull { it.id == mid } ?: run { askPending = null; return@LaunchedEffect }
            when {
                o.running && !busy -> {
                    askPending = null
                    st.askAnother(q, o, model?.id ?: o.id, if (o.thinks) depth else "off", chatMode, canMake, web && hasSearx, s.models)
                }
                // Not loading after a moment (no room, the swap declined): given up.
                !(o.id in s.working || o.status == "loading") && !o.running -> {
                    kotlinx.coroutines.delay(4000)
                    if (askPending?.second == mid && s.models.firstOrNull { it.id == mid }?.running != true) {
                        askPending = null
                        quick = "🔁 Another model" to "${o.name} didn't load (no room, or the swap was declined), so it wasn't asked."
                    }
                }
            }
        }
        if (encryptAsk) ScaledAlertDialog(
            onDismissRequest = { encryptAsk = false },
            title = { Text("🔒 Encrypt this chat?") },
            text = {
                Text(
                    "Its file is kept encrypted, with a key that never leaves this phone: a backup or a copy of the " +
                        "app's files can't be read elsewhere. In the app it opens after an unlock (App lock, or the " +
                        "phone's screen lock); its title is hidden in History. Older backups and copies still hold it as it was.\n\n" +
                        "⚠ If the phone's key is lost (some resets of the phone's security, or a backup restored onto " +
                        "another phone), this chat can't be read any more.\n\n" +
                        "What the Tiiny keeps of it (🗃) isn't encrypted: delete it there too if needed.",
                )
            },
            confirmButton = { TextButton(onClick = { encryptAsk = false; st.setEncrypted(current, true) }) { BtnLabel("Encrypt", symbol = "🔒", note = "Keep this chat's file encrypted with a key that stays on this phone") } },
            dismissButton = { TextButton(onClick = { encryptAsk = false }) { BtnLabel("Cancel", symbol = "✕") } },
        )
        // A problem shows always; what the model may do is an explanation (Settings → Display → Explanations).
        val problem = when {
            model == null -> null
            !hasSearx && web -> "Web search is set to SearXNG only, but no address is set: Settings → Web search."
            (canMake || (web && hasSearx)) && !makes -> "This model isn't marked for tool use: it may not make things or search, or not reliably. Pick one marked \"Makes things\"."
            else -> null
        }
        val hint = when {
            model == null || problem != null -> null
            web && hasSearx && !canMake -> "The model may search the web and read pages."
            canMake -> (if (web && hasSearx) "The model may search the web, " else "The model may ") + "make and edit images, speak and make music, swapping models when needed (can take minutes)."
            !thinks -> "This model doesn't think before answering."
            else -> null
        }
        // The fast helper (Settings) at work beside the chat model, when it's loaded.
        val helperName = s.models.firstOrNull { it.id == s.settings.activeHelper && it.running && it.id != model?.id }?.name
        val helperNote = helperName?.let { "Helper $it names the chat, suggests follow-ups, condenses long chats and pages when it's clearly faster, and answers easy questions when that's on (Tests → Decision test)." }
        val modeNote = when (chatMode) {
            "socratic" -> "Socratic: the model guides you with questions instead of giving the answer."
            "student" -> "Student: the model teaches step by step and checks your understanding."
            else -> null
        }
        val shownHint = listOfNotNull(hint, modeNote, helperNote).joinToString(" ").ifBlank { null }
        // On compact screens these show only before the chat starts, to leave room for the conversation.
        if (!ui.compact || msgs.isEmpty()) {
            problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            // Before the first message always (it goes once the chat starts); later only with Explanations on.
            shownHint?.let { if (msgs.isEmpty()) Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) else Explain(it) }
        }
        // A tapped suggestion goes alone: what's being typed and a picked picture stay for the next message.
        fun sendText(text: String, typed: Boolean) {
            val m = model ?: return
            if (busy) return
            val pic = if (typed) image.firstOrNull()?.dataUri else null
            val going = if (typed) image.take(MultiImage.max(ctx, m.id)) else emptyList()
            val more = going.drop(1).map { it.dataUri }
            st.send(m.id, text, pic, if (thinks) depth else "off", chatMode, canMake, web && hasSearx, suggest, s.models,
                if (typed) Docs.combine(files) else null, moreImages = more,
                fullImages = going.indices.filter { going[it] in fullSize }.toSet())
            if (typed) {
                input = ""
                image = emptyList()
                fullSize = emptySet()
                files = emptyList()
                undoDraft = null
            }
        }
        val hits = if (searching && query.isNotBlank()) msgs.indices.filter { Find.matchesAny(query, msgs[it].text, msgs[it].fileName, msgs[it].by) } else emptyList()
        if (searching) {
            fun jump(to: Int) {
                hitAt = to
                // Message i is item i + 1 (the head comes first).
                hits.getOrNull(to)?.let { i -> scope.launch { list.animateScrollToItem(i + 1) } }
            }
            // The newest match first; again once the chat's messages are read (opened from History's search).
            LaunchedEffect(query, msgs.size) { if (hits.isNotEmpty()) jump(hits.size - 1) }
            SearchField(query, { query = it }, onClose = { searching = false; query = "" }, hint = "Search this chat") {
                if (query.isNotBlank()) MatchStepper(hits.size, hitAt.coerceAtMost((hits.size - 1).coerceAtLeast(0))) { jump(it) }
            }
        }
        // The table's small gap between the top rows and the list (5.8.81): the first message stood right under the model menu.
        Spacer(Modifier.height(Space.tight))
        Box(Modifier.weight(1f).fillMaxWidth()) {
        // The newest question (✎ Edit shows under it): worked out once, not for every message.
        val lastQ = remember(msgs) { msgs.indexOfLast { it.role == "user" } }
        androidx.compose.foundation.lazy.LazyColumn(
            Modifier.fillMaxSize().testTag("chat_messages"),
            state = list,
            verticalArrangement = Arrangement.spacedBy(Space.gap),
        ) {
          item("head") { Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
            // An encrypted chat: opened after unlocking; one the phone's key can't open any more, only to delete.
            if (current in unreadable) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(Space.card)) {
                        Text(
                            "🔒 This encrypted chat can't be opened: the phone's key for it is gone (a reset of the phone's " +
                                "security, or a backup put onto another phone). Its messages can't be read any more.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton(onClick = { st.deleteChat(current) }) { BtnLabel("Delete it", androidx.compose.material.icons.Icons.Filled.Delete, note = "Delete this unreadable chat") }
                    }
                }
            } else if (current in locked) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(Space.card)) {
                        Text("🔒 This chat is encrypted on the phone.", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = {
                            // The activity behind a wrapper too (5.8.114), as the secret fields look for it.
                            var c: android.content.Context? = ctx
                            while (c is android.content.ContextWrapper && c !is androidx.fragment.app.FragmentActivity) c = c.baseContext
                            val act = c as? androidx.fragment.app.FragmentActivity
                            when {
                                s.settings.appLock -> st.openChats() // the app was unlocked to get here
                                // No screen lock on the phone (5.8.44): the chat stays closed. It opened with one tap
                                // before, for anyone holding the phone, which is what encrypting it was against.
                                AppLock.cannot(ctx) != null -> lockNeeded = true
                                // The unlock can't be asked here: the chat stays closed (5.8.114, a safeguard: the page's context is the activity, so this isn't reached today).
                                act == null -> WhyOff.say(ctx, "Open it where the screen lock can be asked")
                                else -> AppLock.confirm(act, "Open encrypted chats") { st.openChats() }
                            }
                        }, modifier = Modifier.hint("Unlock (App lock or the screen lock) to read encrypted chats")) { Text("🔓 Open") }
                        if (lockNeeded) Text("Set a screen lock on the phone to open encrypted chats.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            } else if (msgs.isEmpty()) {
                // Always, also with Explanations off: it goes with the first message anyway.
                SignText(
                    "Earlier chats: $SIGN_HISTORY top right. \"A3B\" models answer fast; 27B ones are slower but more careful.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
            // Images still at full size before the newest message (an older chat): they shrink when the next message
            // goes, unless marked. Said once per chat while that's so (✕ hides it).
            val lastAsked = msgs.indexOfLast { it.role == "user" }
            if (!busy && msgs.withIndex().any { (i, m) -> i < lastAsked && ChatImages.pending(m) } && current !in shrinkHintHidden) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "🖼 Older images shrink to ${ChatImages.SMALL} px with your next message, unless marked ◎ Full size.",
                            style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { shrinkHintHidden = shrinkHintHidden + current }, modifier = Modifier.hint("Hide")) { Text("✕") }
                    }
                }
            }
          } }
            // Keyed by place: a message keeps its place, so what's open in it (its thinking) stays open off screen.
            itemsIndexed(msgs, key = { i, _ -> "$current:$i" }) { i, m ->
                val live = busy && i == msgs.lastIndex
                // The question an answer belongs to, for Share → "Question and answer".
                val asked = msgs.getOrNull(i - 1)?.takeIf { m.role == "assistant" && it.role == "user" }?.text
                val shownHit = hits.getOrNull(hitAt)
                Box {
                // 🗣 Read aloud (5.8.119): being read while its model loads or speaks, or while its file plays.
                val readKey = ReadAloud.key(current, m.text)
                // Read as it is written (5.8.124): the newest answer of the chat that is being read; it can still be
                // spoken when the writing is over, and then the 🗣 button is its ■ Stop.
                val readLiveNow = liveReading == current && i == msgs.lastIndex && m.role == "assistant"
                val readNow = (readLiveNow && !live) || (readingKey == readKey && helperBusy != null) || (Player.playing == READ_ALOUD_FILE && st.readPlaying == readKey)
                ChatBubble(m, live = live, st = st, question = asked, found = i in hits, current = i == shownHit, newest = i == msgs.lastIndex,
                    onRead = if (m.role == "assistant" && !live && m.text.isNotBlank()) { { if (readLiveNow) st.stopReadLive() else if (readNow) st.stopReadAloud() else st.readAloud(current, m.text, s.models) } } else null,
                    onStopReading = if (readLiveNow && live) { { st.stopReadLive() } } else null,
                    // While it is read: what the Tiiny is doing ("preparing the speech", "Speaking…"), so a wait isn't taken for a failure.
                    reading = readNow, readNote = if (readLiveNow) liveReadSaid.takeIf { it.isNotBlank() } else if (readNow) helperBusy?.let { "🗣 $it" } else st.readNotes[readKey],
                    startedAt = if (live) st.answerStarted[current] else null,
                    // Only while an answer is under way (5.8.159): the chat also counts as at work while "Make it anyway"
                    // makes something, and the newest answer isn't being written then.
                    onAnswerNow = if (live && m.role == "assistant" && st.answerNows.containsKey(current)) { { st.answerNow() } } else null,
                    onMoreRoom = if (!busy && i == msgs.lastIndex && m.by == null && (wantsMoreRoom(m) || LOST_NOTE in m.text) && model?.running == true) { { moreRoom(more = LOST_NOTE !in m.text) } } else null,
                    moreRoomLabel = if (LOST_NOTE in m.text) "Ask again" else "Again with more room",
                    onEdit = if (!busy && i == lastQ && current !in locked) { { editQuestion() } } else null,
                    onAnother = if (live || busy || m.role != "assistant" || m.text.isBlank() || m.by != null ||
                        msgs.getOrNull(i - 1)?.let { q -> q.role != "user" || (q.text.isBlank() && q.image == null) } != false) null else { { anotherFor = msgs[i - 1] } },
                    onTranslate = if (live || helperBusy != null) null else { lang ->
                    st.translateText(m.text, lang, s.models) { quick = "Translation ($lang)" to it }
                }, onImage = { u ->
                    // A tap on an image of the chat attaches it to the next message again (at the size it's kept at).
                    scope.launch {
                        val p = withContext(Dispatchers.IO) { ChatImages.picked(u) } ?: return@launch
                        val most = MultiImage.max(ctx, model?.id)
                        if (image.size < most) { image = image + p; attachError = null }
                        else attachError = if (most == 1) "This model takes 1 image per message (learnt; Models → ⓘ → Allow 3 images again)." else "Up to $most images per message."
                    }
                })
                }
            }
          item("foot") { Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
            // Opened from History: which model this chat last used, and a tap to use it again. At the bottom, by the
            // newest message, where a reopened chat is shown (nobody scrolls up a long chat to find it).
            val resumed by st.resumed.collectAsState()
            val lastId = if (resumed == current) st.lastModelOf(current) else null
            if (lastId != null) {
                val last = s.models.firstOrNull { it.id == lastId }
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "This chat last used ${last?.name ?: lastId.substringAfterLast('/')}" + when {
                                last == null -> " (no longer on the Tiiny)."
                                last.running -> " (loaded)."
                                else -> " (not loaded)."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        if (last != null && model?.id != last.id) TextButton(onClick = {
                            st.setPick("chat", last.id)
                            if (!last.running) vm.load(last)
                        }) { BtnLabel(if (last.running) "Use it" else "Load it", symbol = SIGN_PLAY, note = "Go on with the model this chat used last") }
                        TextButton(onClick = { st.resumedSeen() }, modifier = Modifier.hint("Hide")) { Text("✕") }
                    }
                }
            }
            // ■ Stopped, but the Tiiny is still writing the answer (5.8.22): said, and after a minute it can be ended there.
            StoppedButStill(current)
            // 📌 Something didn't fit beside the chat model (5.8.45): said here, with "Make it anyway".
            makeHold?.takeIf { it.chat == current }?.let { h -> MakeMoreCard(h, onYes = { st.makeMore(true) }, onNo = { st.makeMore(false) }) }
            noRoom[current]?.let { ask -> NoRoomCard(ask, busy, onMake = { st.makeAnyway(current, s.models) }, onDrop = { st.dropNoRoomAsk(current) }) }
            val ideas = suggestions[current].orEmpty()
            if (suggest && !busy && ideas.isNotEmpty()) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(Space.tight)) {
                    for (idea in ideas) {
                        SuggestionChip(
                            // Not loaded: said (5.8.76; the tap did nothing, without a word).
                            onClick = { if (model?.running == true) sendText(idea, typed = false) else WhyOff.say(ctx, "Load the chat model first: the idea is sent to it.") },
                            modifier = Modifier.hint("Send this idea as your next message"),
                            label = { Text(idea, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                            icon = { Text(sign("Suggestions")) },
                        )
                    }
                }
            }
          } }
        }
            // ⤒ ⤓ (5.8.67: the app's one pair, as in Code, the log and the other long pages; before, ↓ to the newest
            // message and ⤒ up, one press each). One press: to where this message starts, then the one before; or
            // to the next one down. Twice quickly: the top, or the newest message. After ⤒ a streaming answer doesn't
            // pull the chat down again (held). ⤓ shows once the end is more than a fifth of a screen below.
            val below by remember { derivedStateOf { val v = list.layoutInfo.viewportEndOffset - list.layoutInfo.viewportStartOffset; belowEnd() > v / 5 } }
            if (msgs.isNotEmpty()) JumpButtons(list, "message", canDown = below, onMoved = { up -> if (up) held = true }, toBottom = { toEnd(animated = true); follow = true })
        }
        // In a project: its name and files, above the message; tap for the project, ✕ takes this chat out of it.
        val proj by st.currentProject.collectAsState()
        val projTick by st.projectTick.collectAsState()
        var projOpen by remember { mutableStateOf(false) }
        proj?.let { pr ->
            val n = remember(projTick, pr.id) { st.projects.docs(pr.id).size }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "📁 ${pr.name} · $n file" + (if (n == 1) "" else "s"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).clickable { projOpen = true }.padding(vertical = 6.dp),
                )
                TextButton(onClick = { st.setChatProject(st.currentChat.value, null) }) { BtnLabel("Take out", symbol = "✕", note = "Take this chat out of the project; the chat and the project stay") }
            }
            if (projOpen) ProjectDialog(st, pr, onOpenChat = { st.resumeChat(it); projOpen = false }) { projOpen = false }
        }
        // ✎ Editing the newest question: ↶ Undo puts it and its answer back, until the next message goes.
        val editUndo by st.editUndo.collectAsState()
        if (current in editUndo && !busy && current !in locked) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            Text("✎ Your question is back in the box to change and send again.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            TextButton(onClick = { st.undoEdit(current); input = ""; image = emptyList(); files = emptyList(); fullSize = emptySet() }) { BtnLabel("Undo", symbol = "↶", note = "Put the question and its answer back as they were") }
        }
        // What's attached to the next message, only when something is: a small line, not a permanent row.
        val mostImages = MultiImage.max(ctx, model?.id)
        AttachedLine(image, files, model?.seesImages == false,
            attachError ?: if (image.size > mostImages) "This model takes 1 image per message: only the first goes." else null, onDropImage = { p -> image = image - p; fullSize = fullSize - p }, onDropFile = { f -> files = files - f },
            full = fullSize, onFull = { p -> fullSize = if (p in fullSize) fullSize - p else fullSize + p })
        val hasMessage = (input.isNotBlank() || image.isNotEmpty() || files.isNotEmpty()) && !busy &&
            current !in locked && current !in unreadable &&
            (image.isEmpty() || model?.seesImages == true)
        // Send with the model not loaded yet: it's loaded first, and the message goes once it is (as typed then).
        // Per chat: switching chats while a model loads doesn't send the other chat's draft once it's loaded.
        var sendWhenLoaded by remember(current) { mutableStateOf<String?>(null) }
        val chosen = model
        val loadingIt = chosen != null && (chosen.id in s.working || chosen.status == "loading")
        // Something else has the Tiiny (a test, a job on the NAS, Create, another chat's answer): the message waits for
        // it by default (5.8.28: it went straight into a running speed test). "Send now" sends it anyway.
        val waitWhy = waitReason(st, chat = current)
        var waitQueued by remember(current) { mutableStateOf(false) }
        fun doSend(now: Boolean = false) {
            val m = chosen ?: return
            // Nothing that may go (5.8.112): "Send now" on the waiting line sent an image to a model that can't see it.
            if (!hasMessage) return
            // The Tiiny can't be reached (the VPN dozing, say): the message waits and goes once it answers again.
            if (s.device == DeviceState.UNREACHABLE && hasMessage) { queued = true; return }
            if (!now && waitWhy != null && hasMessage) { waitQueued = true; return }
            if (m.running) sendText(input, typed = true)
            else if (hasMessage) {
                sendWhenLoaded = m.id
                if (!loadingIt) vm.load(m)
            }
        }
        LaunchedEffect(queued, s.device) {
            if (queued && s.device == DeviceState.ONLINE) { queued = false; if (hasMessage) doSend() }
        }
        val typedNow = input.isNotBlank() || image.isNotEmpty() || files.isNotEmpty()
        LaunchedEffect(waitQueued, waitWhy, busy) {
            if (waitQueued && waitWhy == null && !busy) {
                kotlinx.coroutines.delay(1_500) // what ran is tidying up (a test loading the models back)
                waitQueued = false
                if (hasMessage) doSend()
            }
        }
        LaunchedEffect(typedNow) { if (!typedNow) waitQueued = false } // the text was cleared: nothing left to wait with
        if (waitQueued) WaitingLine(waitWhy ?: "the answer under way", canNow = !busy, onNow = { waitQueued = false; doSend(now = true) }, onCancel = { waitQueued = false })
        if (queued) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            Text(
                "⏳ Queued: goes out once the Tiiny answers again (while Chat is open).",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { queued = false }) { BtnLabel("Cancel", symbol = "✕") }
        }
        // While the "unload to make room?" question for it is open, the message keeps waiting (5.8.28: it was dropped
        // after 3 s, so answering the question loaded the model and sent nothing).
        val swapAsked = sendWhenLoaded != null && s.swap?.targetId == sendWhenLoaded
        LaunchedEffect(sendWhenLoaded, chosen?.id, chosen?.running, loadingIt, swapAsked) {
            when {
                sendWhenLoaded == null -> {}
                chosen == null || chosen.id != sendWhenLoaded -> sendWhenLoaded = null // another model chosen meanwhile
                chosen.running -> { sendWhenLoaded = null; if (hasMessage) sendText(input, typed = true) }
                // Not loading after a moment (no room and the swap declined, say): Send is back.
                !loadingIt && !swapAsked -> { kotlinx.coroutines.delay(3000); sendWhenLoaded = null }
            }
        }
        // The helper loading by itself, or waiting for the NAS (5.8.29: it did both without a word in the chat).
        val helperModel = s.models.firstOrNull { it.id == s.settings.helperModel }
        val helperLoads = s.settings.helperOn && helperModel != null && !helperModel.running && model?.id != helperModel.id &&
            (helperModel.id in s.working || helperModel.status == "loading")
        val nasNote by HelperNas.note.collectAsState()
        val helperWaits by androidx.compose.runtime.produceState<String?>(null, nasNote, helperModel?.running) {
            while (true) {
                value = nasNote?.takeIf { s.settings.helperOn && s.settings.autoHelper && helperModel?.running == false && System.currentTimeMillis() < HelperNas.waitUntil }
                kotlinx.coroutines.delay(5_000)
            }
        }
        val helperLine = if (helperLoads) "Helper: loading ${helperModel?.name}…" else helperWaits
        helperLine?.let { what ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                if (helperLoads) { CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp); Spacer(Modifier.width(Space.gap)) }
                Text(what, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        HelperLine(st, Modifier.padding(top = Space.tight))
        quick?.let { (title, text) -> QuickResult(title, text) { quick = null } }
        var shiftEnter by remember { mutableStateOf(false) }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = Space.tight)) {
            AttachButton(
                st = st,
                seesImages = model?.seesImages == true,
                fileKey = FileStart.chat(current),
                // Up to 3 images a message (1 for a model that refused more before).
                onImage = { p ->
                    val most = MultiImage.max(ctx, model?.id)
                    if (image.size < most) { image = image + p; attachError = null }
                    else attachError = if (most == 1) "This model takes 1 image per message (learnt; Models → ⓘ → Allow 3 images again)." else "Up to $most images per message."
                },
                onFile = { f ->
                    attachError = if (files.size >= Docs.MAX_FILES) "Up to ${Docs.MAX_FILES} files per message." else null
                    if (files.size < Docs.MAX_FILES && files.none { it.name == f.name }) files = files + f
                },
                onError = { attachError = it },
            )
            OutlinedTextField(
                value = input,
                onValueChange = { v ->
                    // Some keyboards (the phone's own keyboard app among them) take a hardware Enter themselves and type
                    // a line break, so the key never reaches the app: a single line break typed at the end then sends
                    // too, unless Shift was held (that's a new line).
                    if (ui.enterSends && !shiftEnter && v.length == input.length + 1 && v.endsWith("\n") && v.dropLast(1) == input) {
                        if (hasMessage && sendWhenLoaded == null && !waitQueued) doSend()
                    } else input = v
                    shiftEnter = false
                },
                placeholder = { Text(if (ui.enterSends) "Message · Enter sends" else "Message") },
                modifier = Modifier
                    .weight(1f)
                    .onPreviewKeyEvent { k ->
                        // Hardware keyboard (e.g. the Titan 2's): Enter sends, Shift+Enter makes a new line.
                        if ((k.key == Key.Enter || k.key == Key.NumPadEnter) && k.isShiftPressed) shiftEnter = true
                        if (ui.enterSends && (k.key == Key.Enter || k.key == Key.NumPadEnter) && !k.isShiftPressed) {
                            if (k.type == KeyEventType.KeyDown && hasMessage && sendWhenLoaded == null && !waitQueued) doSend()
                            true
                        } else false
                    },
                maxLines = if (ui.compact) 3 else 5,
                // ✕ clears what's typed (tap twice), as in Create.
                // No ✕ handed in here (5.8.41): a sign passed only once there is text ("trailingIcon = if (…) {…} else
                // null") built the input anew at the first character, and the cursor and keyboard were gone. The
                // app's own input adds the same ✕ (MessageBoxTest, FieldFocusTest).
            )
            // ✎: the helper (or the chat model) shortens or rewords what's typed; Undo puts the original back.
            var draftMenu by remember { mutableStateOf(false) }
            Box {
                IconButton(
                    onClick = { draftMenu = true },
                    enabled = (input.isNotBlank() || undoDraft != null) && helperBusy == null && model?.running == true, modifier = Modifier.hint("Improve my message").then(Modifier.whyOff(off((model?.running != true) to "Load the model first.", (input.isBlank() && undoDraft == null) to "Type something first.", (helperBusy != null) to WhyOff.HELPER))),
                ) { Icon(androidx.compose.material.icons.Icons.Filled.Edit, contentDescription = "Improve my message") }
                ScaledDropdownMenu(expanded = draftMenu, onDismissRequest = { draftMenu = false }) {
                    for ((how, _) in DRAFT_ACTIONS) {
                        DropdownMenuItem(text = { Text(how) }, enabled = input.isNotBlank(), modifier = Modifier.whyOff(off(input.isBlank() to "Type something first.")), onClick = {
                            draftMenu = false
                            val before = input
                            // Only if the message wasn't changed meanwhile: typing on mustn't be overwritten.
                            st.rewriteDraft(before, how, s.models) { out -> if (input == before) { undoDraft = before; input = out } }
                        })
                    }
                    undoDraft?.let { old ->
                        DropdownMenuItem(text = { Text("Undo: back to my text") }, onClick = { draftMenu = false; input = old; undoDraft = null })
                    }
                }
            }
            when {
                busy -> Row(verticalAlignment = Alignment.CenterVertically) {
                    // ⏩ Answer now is in the 💭 thinking line since 5.8.22 (5.8.158: for as long as the model works), with its word.
                    StopAsking(
                        "this answer", "What's written so far stays in the chat. Say \"go on\" later to continue it.",
                        onStop = { st.stopChat() },
                    )
                    // Typed while the answer is still being written: it can wait and go out after it (5.8.28).
                    if (typedNow && !waitQueued) TextButton(onClick = { waitQueued = true }) { BtnLabel("Send after", symbol = "⏳", note = "Send this once the answer under way is done") }
                }
                // Nothing typed or attached yet: the microphone, to dictate the message instead.
                input.isBlank() && image.isEmpty() && files.isEmpty() ->
                    DictateButton(enabled = helperBusy == null, models = s.models, st = st) { said -> input = (input + " " + said).trim() }
                sendWhenLoaded != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(Space.gap))
                    Text("Loading, then sending", style = MaterialTheme.typography.bodySmall)
                }
                waitQueued -> Text("Waiting", style = MaterialTheme.typography.bodySmall)
                else -> Button(onClick = { doSend() }, enabled = hasMessage && chosen != null, modifier = Modifier.whyOff(off((chosen == null) to "Pick a model first.", busy to "Wait for the answer first.", (current in locked) to "Open this chat first (🔓 Open).", (current in unreadable) to "This chat can't be read any more.", (image.isNotEmpty() && chosen?.seesImages == false) to "This model doesn't see images.", (input.isBlank() && image.isEmpty() && files.isEmpty()) to "Type something first."))) { BtnLabel("Send", androidx.compose.material.icons.Icons.AutoMirrored.Filled.Send, note = "Send the message; the model is loaded first if needed") }
            }
        }
    }
}
