@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.tiinyremote

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.filled.Edit
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.random.Random

// What Create's tools share: the tool list, model pickers, fields and the Run panel.
/** A tool, filed under the model type TiinyOS shows in its store. */
internal class Tool(val id: String, val type: String, val title: String, val what: String, val fits: (ModelInfo) -> Boolean)

internal val TOOLS = listOf(
    Tool("describe", "Image-Text-to-Text", "Describe image", "Have an image described, or ask a question about it", { it.seesImages }),
    Tool("image", "Text-to-Image", "Create image", "An image from a description", { it.isImageGen }),
    Tool("edit", "Text-to-Image", "Edit image", "Change an image with words", { it.canEditImages }),
    Tool("transcribe", "ASR", "Transcribe (ASR)", "Speech to text from a recording or file", { it.isAsr }),
    Tool("speech", "Text-to-Speech", "Voice", "Text to speech, built-in, described or cloned voices", { it.isSpeech }),
    Tool("ocr", "Image-to-Text", "Read text (OCR)", "Copy the text out of a photo or screenshot", { it.isOcr }),
    Tool("loop", "Music Generation", "Loop", "Short music loops at a set tempo and key", { it.isLoopModel }),
    Tool("song", "Music Generation", "Song", "Full songs with lyrics, or instrumentals", { it.isSongModel }),
    Tool("mesh", "Image-to-3D", "3D model", "A 3D model (.glb) from one image", { it.is3d }),
    Tool("embed", "Text Embedding", "Compare texts", "How similar in meaning are a few texts?", { it.isEmbedding }),
    Tool("rerank", "Text Reranking", "Rank documents", "Order texts by how well they answer a question", { it.isReranker }),
    Tool("classify", "Text Classification", "Classify text", "Yes/no, pick-one and score questions about a text", { it.isClassifier }),
    Tool("video", "Text-to-Video", "Video", "Short clips from a description or an image", { it.isVideo }),
    Tool("vectorise", "Image-Text-to-Text", "Vectorise image", "Redraw an image as an editable drawing (SVG)", { it.isSvg }),
)

internal val KEYS = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    .flatMap { listOf("$it major", "$it minor") }

internal const val LYRICS_TEMPLATE = "[verse]\nMorning mist above the lake\nEvery ripple, every wake\n\n" +
    "[chorus]\nRise up, rise up with the sun\nThe long way home has just begun"

// ---------------- the Create tab ----------------

internal fun toolTitle(id: String) = TOOLS.firstOrNull { it.id == id }?.title ?: "Create"

// ---------------- shared pieces ----------------

/**
 * The list of models to pick from: one line per name (cut with … if long, never broken), the abilities below it,
 * ● for loaded models, the chosen one highlighted; it scrolls and stays on screen.
 */
@Composable
internal fun ModelMenu(
    open: Boolean, choices: List<ModelInfo>, selected: String, onDismiss: () -> Unit,
    recs: List<Rec> = emptyList(), onWhy: () -> Unit = {}, onDownload: (Rec) -> Unit = {}, onPick: (ModelInfo) -> Unit,
) {
    val shop = LocalModelShop.current
    ScaledDropdownMenu(
        expanded = open,
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(min = 220.dp, max = 330.dp).heightIn(max = Most.window),
    ) {
        // First line, so it's seen without scrolling a long list: the recommended set and why.
        if (recs.isNotEmpty()) DropdownMenuItem(
            text = { Text("👍 Recommended · ⓘ why these", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) },
            onClick = onWhy,
        )
        // Recommended but not on the Tiiny: offered first, one tap to download (asked once, with the size).
        val have = choices.map { it.id }.toSet()
        for (r in recs.filter { it.id !in have && shop?.storeModel(it.id) != null }.distinctBy { it.id }) {
            val loading = shop?.downloading?.contains(r.id) == true
            DropdownMenuItem(
                text = {
                    Column(Modifier.padding(vertical = 4.dp)) {
                        Text("👍 " + (shop?.nameOf(r.id) ?: r.id) + if (loading) "  …" else "  ⇓", style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text(r.why + (shop?.sizeOf(r.id)?.let { " · $it" } ?: ""), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                },
                enabled = !loading, modifier = Modifier.whyOff(off(loading to "Downloading already…")),
                onClick = { onDownload(r) },
            )
        }
        // The recommended ones first (in their order), then the rest alphabetically.
        val recRank = recs.map { it.id }.distinct().withIndex().associate { (i, id) -> id to i }
        for (m in choices.sortedWith(compareBy({ recRank[it.id] ?: Int.MAX_VALUE }, { it.name.lowercase() }))) {
            val chosen = m.id == selected
            DropdownMenuItem(
                modifier = if (chosen) Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)) else Modifier,
                text = {
                    Column(Modifier.padding(vertical = 4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (m.running) Text("● ", color = StatusColours.now.work, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                m.name,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        }
                        recs.firstOrNull { it.id == m.id }?.let { r ->
                            Text("👍 " + r.why, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                        // "Translates" stays out of a chat's model list (until 5.8.95 every chat model carried it).
                        val labels = m.abilities.filter { it != "Translates" } + if (m.isMoE) listOf("MoE") else emptyList()
                        if (labels.isNotEmpty()) {
                            SignText(
                                tags(labels),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                onClick = { onPick(m) },
            )
        }
    }
}

/**
 * New work starts with the best recommended model (👍) for the page: the one for demanding work, not the one kept loaded
 * in the background (see [bestRecommended]); none installed: your last choice stays.
 * Chat and Code: on opening with nothing written yet; a conversation under way keeps its model.
 * Create ([oncePerSet]): once after each new set of recommendations, so a model you pick yourself afterwards stays.
 */
@Composable
internal fun PickRecommendedOnOpen(
    tool: String, fits: (ModelInfo) -> Boolean, s: UiState, st: StudioViewModel, fresh: Boolean, oncePerSet: Boolean = false,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var done by remember(tool) { mutableStateOf(!fresh) }
    val recSet by Recs.set.collectAsState()
    LaunchedEffect(tool, s.models.isNotEmpty(), recSet) {
        if (done || s.models.isEmpty() || !s.settings.showRecs) return@LaunchedEffect
        val prefs = ctx.getSharedPreferences("recs_applied", android.content.Context.MODE_PRIVATE)
        // By this tool's own picks (5.8.113): the set now changes whenever a test puts another model first somewhere, and
        // a change for one function must not set every other tool's model back to its recommended one.
        val stamp = "${recSet.asOf}|${recSet.by}|${Recs.forTasks(Recs.tasksFor(tool)).map { it.id }.hashCode()}"
        if (oncePerSet && prefs.getString(tool, null) == stamp) { done = true; return@LaunchedEffect }
        val best = bestRecommended(tool, s.models.filter { fits(it) && it.id !in s.unavailable }) ?: return@LaunchedEffect
        if (st.pick(tool) != best.id) st.setPick(tool, best.id)
        if (oncePerSet) prefs.edit().putString(tool, stamp).apply()
        done = true
    }
}

/**
 * The recommended model for new work with a tool: installed, in the tool's order of tasks, the tasks for demanding work
 * before those kept loaded in the background (Read aloud before Read aloud, tiny; Who said what before Speech to text).
 */
internal fun bestRecommended(tool: String, choices: List<ModelInfo>): ModelInfo? {
    val kept = Recs.TASKS.filter { it.kept }.map { it.key }.toSet()
    return Recs.forTasks(Recs.tasksFor(tool)).sortedBy { it.task in kept }
        .firstNotNullOfOrNull { r -> choices.firstOrNull { it.id == r.id } }
}

/** Picks the model for a tool and offers to load it. Returns the chosen model, or null if none fits. */
@Composable
internal fun ModelPicker(tool: String, fits: (ModelInfo) -> Boolean, s: UiState, vm: MainViewModel, st: StudioViewModel): ModelInfo? {
    val choices = s.models.filter(fits).filter { it.id !in s.unavailable }
    if (choices.isEmpty()) {
        ErrorLine(
            if (s.device == DeviceState.ONLINE) "No model for this is installed on your Tiiny. Download one in Models → Store."
            else "The Tiiny isn't online: see the Models page.",
        )
        // The recommended one, to download from right here.
        val shop0 = LocalModelShop.current
        val rec0 = if (shop0?.showRecs == true) Recs.forTasks(Recs.tasksFor(tool)).firstOrNull() else null
        var ask0 by remember { mutableStateOf(false) }
        if (rec0 != null && shop0 != null && s.device == DeviceState.ONLINE) {
            LaunchedEffect(Unit) { if (shop0.store == null) shop0.loadStore() }
            val loading = rec0.id in shop0.downloading
            OutlinedButton(enabled = !loading, modifier = Modifier.whyOff(off(loading to "Downloading already…")).hint("Download the recommended model for this tool; asks first"), onClick = { ask0 = true }) {
                Text("👍 " + shop0.nameOf(rec0.id) + (if (loading) " · downloading…" else "  ⇓"), maxLines = 1)
            }
            Explain(rec0.why + (shop0.sizeOf(rec0.id)?.let { " · $it" } ?: ""))
            if (ask0) DownloadAsk(listOf(rec0.id), "👍 " + rec0.why) { ask0 = false }
        }
        return null
    }
    // Keyed by pickVersion too: a choice made elsewhere ("use this chat's model") shows here at once.
    val pickVersion by st.pickVersion.collectAsState()
    var picked by remember(tool, pickVersion) { mutableStateOf(st.pick(tool)) }
    val model = choices.firstOrNull { it.id == picked } ?: choices.firstOrNull { it.running } ?: choices.first()
    var open by remember { mutableStateOf(false) }
    // 👍 Recommended models for this tool (Settings → Display → Recommended models), the missing ones offered.
    val shop = LocalModelShop.current
    val recSet by Recs.set.collectAsState()
    val recs = remember(tool, recSet, shop?.showRecs) { if (shop?.showRecs == true) Recs.forTasks(Recs.tasksFor(tool)) else emptyList() }
    var why by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf<Rec?>(null) }
    LaunchedEffect(open) { if (open && recs.isNotEmpty() && shop?.store == null) shop?.loadStore() }
    if (why) RecsDialog(st, s.models, Recs.tasksFor(tool)) { why = false }
    ask?.let { r -> DownloadAsk(listOf(r.id), "👍 " + r.why) { ask = null } }
    if (LocalUi.current.compact) {
        // One line: the model (tap to switch; ● = loaded) and Load.
        val working = model.id in s.working || model.status == "loading"
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Box(Modifier.weight(1f)) {
                OutlinedButton(
                    onClick = { open = true },
                    modifier = Modifier.fillMaxWidth().hint("Pick the model for this tool (● = loaded)"),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                ) {
                    Text(
                        (if (model.running) "●\u00A0" else "○\u00A0") + model.name + "\u00A0\u00A0▾",
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        color = if (model.running) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                }
                ModelMenu(open, choices, model.id, { open = false }, recs, { open = false; why = true }, { open = false; ask = it }) { m ->
                    picked = m.id
                    st.setPick(tool, m.id)
                    open = false
                }
            }
            Spacer(Modifier.width(Space.gap))
            when {
                model.running -> {}
                working -> Ring(big = true)
                else -> Button(
                    onClick = { vm.load(model) },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                ) { BtnLabel("Load", symbol = SIGN_PLAY, note = "Load this model onto the Tiiny now") }
            }
        }
        return model
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Space.card), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
            Box {
                OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth().hint("Pick the model for this tool")) {
                    Text(model.name, maxLines = 1)
                }
                ModelMenu(open, choices, model.id, { open = false }, recs, { open = false; why = true }, { open = false; ask = it }) { m ->
                    picked = m.id
                    st.setPick(tool, m.id)
                    open = false
                }
            }
            if (model.abilities.isNotEmpty()) {
                Text(model.abilities.joinToString("  ·  "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val working = model.id in s.working || model.status == "loading"
                Text(
                    when {
                        model.running -> "Loaded and ready"
                        working -> "Loading…"
                        else -> "Not loaded" + (model.loadsIn?.let { " · loads in ~${fmtSec(it)}" } ?: "")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (model.running) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                when {
                    model.running -> {}
                    working -> Ring(big = true)
                    else -> Button(onClick = { vm.load(model) }) { BtnLabel("Load", symbol = SIGN_PLAY, note = "Load this model onto the Tiiny now") }
                }
            }
        }
    }
    return model
}

@Composable
internal fun Chips(options: List<Pair<String, String>>, selected: String, notes: Map<String, String> = emptyMap(), onSelect: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
        for ((value, label) in options) {
            // [notes]: a long-press note per choice (5.8.76), for choices that may show a pictogram alone; plain values
            // (a size, a length) need none: their row says what they are.
            FilterChip( /* value chip */ selected = value == selected, onClick = { onSelect(value) }, label = { Text(label) },
                modifier = notes[value]?.let { Modifier.hint(it) } ?: Modifier)
        }
    }
}

/** The models on the Tiiny, for what a part of a page needs besides its own model (a microphone's Transcribe model, Read aloud's). Set once, in AppRoot. */
internal val LocalModels = androidx.compose.runtime.compositionLocalOf<List<ModelInfo>> { emptyList() }

/**
 * Chat's microphone at one of Create's longer fields (5.9.2): what is said is written out by the Tiiny's Transcribe
 * model and added to what stands in the field.
 */
@Composable
internal fun FieldMic(st: StudioViewModel, value: String, onChange: (String) -> Unit) {
    val now by androidx.compose.runtime.rememberUpdatedState(value)
    val set by androidx.compose.runtime.rememberUpdatedState(onChange)
    val helper by st.helper.collectAsState()
    DictateButton(enabled = helper == null, models = LocalModels.current, st = st, outside = false) { said -> set((now + " " + said).trim()) }
}

/** [mic]: with the microphone to dictate into it (the longer fields only). */
@Composable
internal fun Field(value: String, onChange: (String) -> Unit, label: String, lines: Int = 1, placeholder: String = "", mic: StudioViewModel? = null) {
    Box {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            label = if (label.isBlank()) null else { { Text(label) } },
            placeholder = { if (placeholder.isNotEmpty()) Text(placeholder) },
            singleLine = lines == 1,
            minLines = lines,
            modifier = Modifier.fillMaxWidth(),
            clear = lines == 1,  // the longer fields have their ✕ at the foot, below
        )
        // 🎤 and ✕ for the longer fields (prompts, texts), at the foot: ✕ last, tap twice to clear.
        Row(Modifier.align(Alignment.BottomEnd), verticalAlignment = Alignment.CenterVertically) {
            if (mic != null && lines > 1) FieldMic(mic, value, onChange)
            ClearX(lines > 1 && value.isNotEmpty(), { onChange("") })
        }
    }
}

/** A Create prompt that stays (also after the app closes) until it's cleared with ✕: kept in the tool's settings as [key]. */
@Composable
internal fun rememberDraft(st: StudioViewModel, key: String): androidx.compose.runtime.MutableState<String> {
    val state = rememberSaveable(key) { mutableStateOf(st.setting("draft.$key", "")) }
    LaunchedEffect(state.value) { st.setSetting("draft.$key", state.value) }
    return state
}

/** Progress, error and result of the tool's last job, plus the Run button. */
@Composable
internal fun RunPanel(
    tool: String, label: String, ready: Boolean, whyNot: String?, st: StudioViewModel,
    tonight: ((DeviceClient) -> NightJob)? = null,
    /** 🌙 Tonight can be planned without the model loaded or the Tiiny free (the NAS loads it at night): only what's asked must be complete. */
    tonightReady: Boolean = ready,
    onRun: () -> Unit,
) {
    val job by st.job.collectAsState()
    val mine = job?.takeIf { it.tool == tool }
    val busyElsewhere = job?.running == true && job?.tool != tool
    // A helper at work for this page (tags, lyrics, a clip's text, Improve) shows its line with ■ Stop right under its
    // own button (5.8.84; here, at the run button, in 5.8.83).
    if (whyNot != null && mine?.running != true) {
        Text(whyNot, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    // 🌡 Hot before a long job: said, not blocked.
    val heatCtx = androidx.compose.ui.platform.LocalContext.current
    val heatNow by HeatAlert.last.collectAsState()
    if (mine?.running != true) HeatAlert.hot(heatCtx, heatNow)?.let { t ->
        ErrorLine(
            "🌡 The Tiiny is at ${"%.0f".format(java.util.Locale.ROOT, t)} °C, above your ${HeatAlert.limit(heatCtx)} °C limit: a long job may end in an NPU fault. Let it cool first?",
        )
    }
    if (mine?.running == true) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(Space.card), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                // Top: what's happening; on the right the preview switch (images) and ✕ to stop.
                val showPv by Tools.showPreview.collectAsState()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(mine.message.ifBlank { "Working…" }, modifier = Modifier.weight(1f))
                    if (tool == "image" || tool == "edit") {
                        Text("Preview", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Switch(
                            checked = showPv,
                            onCheckedChange = { Tools.showPreview.value = it; st.setSetting("img.preview", if (it) "1" else "0") },
                            modifier = Modifier.padding(horizontal = 6.dp).semantics { contentDescription = "Show the preview" },
                        )
                    }
                    StopAsking(
                        what = when (tool) {
                            "image" -> "the image"; "edit" -> "the edit"; "video" -> "the video"; "mesh" -> "the 3D model"
                            "song", "loop" -> "the music"; "speech" -> "the speech"; "transcribe" -> "the transcript"
                            "ocr" -> "the text reading"; "describe" -> "the description"; "vectorise" -> "the drawing"; else -> "this job"
                        },
                        detail = if (tool == "video" || tool == "mesh") "The Tiiny cancels it and the NPU is free again. Nothing is saved."
                        else "Nothing is saved. The Tiiny may still finish it in the background, so the NPU can stay busy for a while.",
                        onStop = { st.cancel() },
                    )
                }
                // Live preview: the picture as it forms.
                val live by Tools.livePreview.collectAsState()
                // Decoded off the screen's thread, at most about 1024 pixels a side; the last one stays while the next decodes.
                var pvBmp by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
                LaunchedEffect(live?.first) {
                    val bytes = live?.first ?: return@LaunchedEffect
                    pvBmp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                        var sample = 1
                        while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= 1024) sample *= 2
                        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
                    }
                }
                if ((tool == "image" || tool == "edit") && showPv) live?.let { (_, step) ->
                    pvBmp?.let { Image(it.asImageBitmap(), "Preview at step $step", Modifier.fillMaxWidth().heightIn(max = Most.part), contentScale = ContentScale.Fit) }
                }
                val pct = mine.percent
                if (pct != null && pct > 0) LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
                Explain("Keep the app open until it's done; the screen stays on meanwhile." +
                        if (tool == "video") " A video still rendering is picked up again if the app closes." else "")
            }
        }
    } else {
        Button(
            onClick = onRun,
            enabled = ready && !busyElsewhere,
            modifier = Modifier.whyOff(off(busyElsewhere to "Something else is being made: wait until it's done.", !ready to "Fill in what's needed above first.")).fillMaxWidth().hint("Make it now; the model is loaded first if needed"),
        ) {
            // The tool's own sign before its word (picto and word, as every button).
            if (busyElsewhere) Text("Busy with another tool…") else BtnLabel(label, symbol = CHOICES[tool]?.first ?: "▶", tag = runTag(label))
        }
        // 🌙 Tonight: the same, made by the NAS agent in the night shift (Settings → Night shift).
        if (tonight != null) {
            val ctx = LocalContext.current
            val night = remember { NightShift.tonight(ctx, Store(ctx).load()) }
            val scope = rememberCoroutineScope()
            var sent by remember { mutableStateOf<String?>(null) }
            var sentId by remember { mutableStateOf<String?>(null) }
            var seenQueued by remember { mutableStateOf(false) }
            var sending by remember { mutableStateOf(false) } // a second tap while the first is on its way (5.8.28: queued twice)
            if (night && tonightReady && !ready && mine?.running != true) Explain("Or plan it for tonight: the NAS loads the model then.")
            TonightButton(
                outlined = true,
                onClick = {
                    if (!sending) scope.launch {
                        sending = true
                        sent = try {
                            val title = withContext(Dispatchers.IO) {
                                val j = tonight(st.client())
                                sentId = NightShift.submit(ctx, j.kind, "night", j.title, j.spec).id
                                seenQueued = false
                                j.title
                            }
                            st.syncNas()
                            NightShift.queuedText(ctx, "\"$title\"", "It's in the Gallery in the morning.")
                        } catch (e: Exception) {
                            "Couldn't send it to the NAS: ${e.message}"
                        } finally {
                            sending = false
                        }
                    }
                },
                enabled = tonightReady,
                whyNot = "Fill in what's needed above first.",
                modifier = Modifier.fillMaxWidth(),
            )
            // While it waits: the message and the queue; running: its step; done: gone from the queue, so it says so.
            val queue by st.nasQueue.collectAsState()
            val job = queue.firstOrNull { it.id == sentId }
            if (job != null) seenQueued = true
            sent?.let {
                val doneNow = sentId != null && seenQueued && job == null
                SignText(
                    when {
                        doneNow -> "🌙 Done on the NAS: it's in the Gallery."
                        job?.status == "running" -> "🌙 Running on the NAS now" + job.progress.takeIf { p -> p.isNotBlank() }?.let { p -> ": $p" }.orEmpty()
                        job?.status == "failed" -> "Failed on the NAS: ${job.summary.take(200)}"
                        else -> it
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (job?.status == "failed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (it.isQueued() && !doneNow) QueueLink()
            }
        }
    }
    if (mine?.stopped == true) Text("Stopped by you. What is filled in above stays.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    mine?.error?.let {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(Space.card)) {
                Text(it)
                // The same again, with what's still filled in above.
                if (mine.running != true && ready && !busyElsewhere && it != "Stopped") TextButton(onClick = onRun) { BtnLabel("Try again", symbol = SIGN_REFRESH, note = "The same again, with what's still filled in above") }
            }
        }
    }
    mine?.result?.let { ResultCard(it, st, expanded = true) }
}

internal fun seedOf(text: String): Long = text.trim().toLongOrNull() ?: Random.nextLong(0, 1L shl 31)

// ---------------- the tools ----------------

/** A tool's own switch, in a card like its other parts. */
@Composable
internal fun SwitchRow(checked: Boolean, enabled: Boolean = true, title: String, detail: String = "", state: String = "", onChange: (Boolean) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        SettingSwitch(title, detail, checked, Modifier.padding(Space.card), state = state, enabled = enabled, titleStyle = MaterialTheme.typography.titleSmall, onChange = onChange)
    }
}

/** A making's seed: its field and 🎲 Roll; [hint] says what a blank or kept one does, [more] may add a button (5.9.7: one for five pages). */
@Composable
internal fun SeedRow(seed: String, hint: String = "blank = new each run", more: @Composable () -> Unit = {}, onSeed: (String) -> Unit) {
    LabelRow("Seed", hint)
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = seed,
            onValueChange = { v -> onSeed(v.filter { it.isDigit() }.take(10)) },
            placeholder = { Text("random") },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(Space.gap))
        OutlinedButton(onClick = { onSeed(kotlin.random.Random.nextLong(0, 1L shl 31).toString()) }) { BtnLabel("Roll", symbol = "🎲", note = "A new random seed: the same settings give a different result") }
        more()
    }
}

/** ▸ Advanced: a card that folds, with what is set in it at its right. */
@Composable
internal fun Advanced(summary: String, open: Boolean, onToggle: () -> Unit, hint: String = "More settings, for fine control", content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Space.card), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onToggle, modifier = Modifier.hint(hint)) { Text((if (open) "▾ " else "▸ ") + "Advanced") } // an opener with its word, on purpose
                Spacer(Modifier.weight(1f))
                Text(summary, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (open) content()
        }
    }
}

@Composable
internal fun LabelRow(label: String, hint: String = "") {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        if (hint.isNotBlank()) Text(hint, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
