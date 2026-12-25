package app.tiinyremote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.collectAsState
import java.util.Locale

internal fun gbSize(bytes: Long): String = if (bytes <= 0) "?" else String.format(Locale.ROOT, "%.1f GB", bytes / 1e9)

private val ORANGE = Color(0xFFE65100)

/** Downloads in progress: name, progress, Pause/Resume and Cancel; then the ones waiting their turn. */
@Composable
internal fun DownloadsCard(s: UiState, vm: MainViewModel) {
    if (s.downloads.isEmpty() && s.queued.isEmpty()) return
    var unqueue by remember { mutableStateOf<QueuedDownload?>(null) }
    unqueue?.let { q ->
        ConfirmDelete(
            "Take ${q.name} out of the queue?",
            "Nothing of it was downloaded yet. To get it later, start the ${if (q.update) "update" else "download"} again.",
            onDelete = { vm.unqueue(q.id); unqueue = null }, onCancel = { unqueue = null },
            deleteText = "Take out", cancelText = "Keep waiting",
        )
    }
    // Cancelling deletes what's downloaded so far on the Tiiny: asked first, never on one tap.
    var cancel by remember { mutableStateOf<Download?>(null) }
    val updates by vm.updates.collectAsState()
    cancel?.let { d ->
        // An update: the Tiiny removed the old copy when it began, so stopping leaves none. Pause is the safe way.
        if (d.id in updates) StopAsk(
            "updating ${d.name}",
            "The Tiiny removed the old copy when the update began. Stopping deletes the new one too, so ${d.name} is gone until you download it again. Pause keeps what's downloaded.",
            onStop = { vm.cancelDownload(d) }, onClose = { cancel = null },
            stopText = "Stop and delete", keepText = "Keep updating",
            extra = "Pause" to { if (!d.paused) vm.pauseDownload(d) },
        ) else StopAsk(
            "downloading ${d.name}", "The Tiiny deletes what it has downloaded of this model so far.",
            onStop = { vm.cancelDownload(d) }, onClose = { cancel = null },
            stopText = "Stop and delete", keepText = "Keep downloading",
        )
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Space.card), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
            if (s.downloads.isNotEmpty()) Text("Downloading on the Tiiny", style = MaterialTheme.typography.titleSmall)
            val inLine = s.queued.map { it.id }.toSet()
            for (d in s.downloads) {
                val waits = d.id in inLine && (d.paused || d.failed)
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(d.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, modifier = Modifier.weight(1f))
                        Text(
                            (d.progress?.let { "${Math.round(it)}%" } ?: "") + if (waits) " · waits its turn" else if (d.failed) " · stopped by an error" else if (d.paused) " · paused" else "",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { ((d.progress ?: 0.0) / 100).toFloat().coerceIn(0f, 1f) },
                        color = if (d.failed) MaterialTheme.colorScheme.error else if (d.paused) MaterialTheme.colorScheme.outline else ORANGE,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    )
                    Row {
                        // row order: one of Try again, Resume or Pause shows, never two.
                        if (waits) {}
                        else if (d.failed) TextButton(onClick = { vm.resumeDownload(d) }) { BtnLabel("Try again", symbol = SIGN_REFRESH, note = "Go on with this download where it stopped") }
                        else if (d.paused) TextButton(onClick = { vm.resumeDownload(d) }) { BtnLabel("Resume", Icons.Filled.PlayArrow, note = "Go on with this download") }
                        else TextButton(onClick = { vm.pauseDownload(d) }) { BtnLabel("Pause", symbol = "⏸", note = "Hold this download; Resume goes on from here") }
                        Spacer(Modifier.weight(1f))
                        StopButton(onClick = { cancel = d }, note = "Cancel this download; asks first")
                    }
                }
            }
            if (s.queued.isNotEmpty()) {
                Text("Waiting their turn ($MAX_DOWNLOADS run at a time)", style = MaterialTheme.typography.titleSmall)
                s.queued.forEachIndexed { i, q ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}. ${q.name}" + if (q.update) " (update)" else "", style = MaterialTheme.typography.bodyMedium, maxLines = 1, modifier = Modifier.weight(1f))
                        StopButton(onClick = { unqueue = q }, note = "Take it out of the waiting list; asks first")
                    }
                }
            }
            Text(
                "The Tiiny downloads over its own Wi-Fi (without internet there, a download stops with an error); the progress " +
                    "updates every 5 s. At most $MAX_DOWNLOADS run at a time: the rest wait here and start by themselves, also " +
                    "after the app was closed, once the Tiiny answers.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A Store model's abilities, as Installed shows them (the same words, so the same pictos), then the Store's others. */
private fun storeAbilities(m: StoreModel): List<String> = buildList {
    if (m.thinksToo) add("Thinks")
    if (m.makesThings) add("Makes things")
    if (m.seesImages) add("Sees images")
    if (m.isChat && codesByName(m.id)) add("Coding")
    if (m.isChat && TranslateTop.has(m.id)) add("Translates")
    addAll(m.supported.filter { it != "Tool Use" && it != "Reasoning" && it != "Prompt Enhance" })
}.distinct()

/** The Store's version label "20261029" as "29 Oct 2026"; anything else as it is, none if blank. */
internal fun versionDate(v: String): String? {
    if (v.isBlank()) return null
    val d = Regex("^(\\d{4})(\\d{2})(\\d{2})$").find(v.trim()) ?: return v
    val (y, mo, day) = d.destructured
    val month = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec").getOrNull(mo.toInt() - 1) ?: return v
    return "${day.toInt()} $month $y"
}

/** Everyday words for the Store's types, so "tts", "voice" or "ocr" find them. */
internal val TYPE_WORDS = mapOf(
    "Text-to-Speech" to "tts speech voice read aloud",
    "ASR" to "asr speech-to-text transcribe dictate stt",
    "Image-to-Text" to "ocr read text",
    "Text-to-Image" to "image picture photo",
    "Image-Text-to-Text" to "chat vision sees images llm",
    "Text Generation" to "chat text llm",
    "Text-to-Video" to "video",
    "Image-to-3D" to "3d mesh",
    "Music Generation" to "music song",
    "Text Embedding" to "embedding search",
    "Text Reranking" to "rerank reranker search",
    "Text Classification" to "classify classification",
)

/**
 * Store search by what a model is, not by what its long description happens to mention (which showed unrelated
 * models): every word typed must be in its name, id, type (or an everyday word for it), size or abilities. Name
 * matches come first.
 */
private fun storeSearch(query: String, all: List<StoreModel>): List<StoreModel> {
    val words = searchWords(query)
    if (words.isEmpty()) return all
    fun hay(m: StoreModel) = searchHay(m.name, m.id, m.type + " " + modelType(m.type, m.id), m.params, m.supported)
    return all.filter { m -> hay(m).let { h -> words.all { it in h } } }
        .sortedBy { m -> if (words.all { it in (m.name + " " + m.id).lowercase() }) 0 else 1 }
}

/** Models' 🧭 (top right): Chat opens with this, you add what you want to do. */
const val HELP_CHOOSE_DRAFT = "Which model, on my Tiiny or in the Store, fits best for this: "

/** The Model Store: search, every model with its size, NPU share and an ⓘ, and Download. */
@Composable
internal fun StoreList(
    s: UiState, vm: MainViewModel, freeGb: Double?, types: Set<String> = emptySet(),
    /** The filter chips, shared with Installed; [recIds] the recommended (👍). */
    filters: Set<String> = emptySet(), recIds: Set<String> = emptySet(), onFilters: (Set<String>) -> Unit = {},
) {
    var query by remember { mutableStateOf("") }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("models_ui", android.content.Context.MODE_PRIVATE) }
    var sort by remember { mutableStateOf(prefs.getString("store_sort", "name") ?: "name") }
    var descending by remember { mutableStateOf(prefs.getBoolean("store_desc", false)) }
    var sortOpen by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf<StoreModel?>(null) }
    var confirm by remember { mutableStateOf<StoreModel?>(null) }
    var updateAsk by remember { mutableStateOf<ModelInfo?>(null) }
    updateAsk?.let { m -> UpdateAsk(vm, listOf(m)) { updateAsk = null } }
    val installed = s.models.associateBy { it.id }
    val downloading = s.downloads.map { it.id }.toSet()
    val waiting = s.queued.withIndex().associate { (i, q) -> q.id to i + 1 }

    // Laid out as Installed: the same spacing in the head (4 dp) and between the cards (10 dp).
    Column(verticalArrangement = Arrangement.spacedBy(Space.section)) {
    val byKey: Comparator<StoreModel> = when (sort) {
        "type" -> compareBy<StoreModel>({ it.type.ifBlank { "~" }.lowercase() }, { it.name.lowercase() })
        "npu" -> compareBy<StoreModel>({ it.npuUsage ?: Double.MAX_VALUE }, { it.name.lowercase() })
        "rec" -> compareBy<StoreModel>({ if (it.id in recIds) 0 else 1 }, { it.name.lowercase() })
        // By the Store's date (yyyymmdd, compared as numbers of one length); Newest comes with ↓ (newest first).
        "new" -> compareBy<StoreModel> { it.versionLabel.filter(Char::isDigit).padStart(14, '0') }.thenBy { it.name.lowercase() }
        else -> compareBy { it.name.lowercase() }
    }
    // Worked out again only when the Store, a filter, the search or the sort changes, not at every status update.
    val list = remember(s.store, types, filters, recIds, query, sort, descending) { (s.store ?: emptyList()).filter { m ->
        (types.isEmpty() || m.type in types ||
            CODING in types && (m.type == "Text Generation" || m.type == "Image-Text-to-Text") && codesByName(m.id)) &&
            filters.all { f -> if (f == REC_FILTER) recIds.isEmpty() || m.id in recIds else STORE_FILTERS[f]?.invoke(m) ?: true }
    }.let { all -> storeSearch(query, all) }.let { l ->
        // A search puts name matches first; without one, the sort chosen decides.
        if (searchWords(query).isNotEmpty()) l
        // By date: ↓ newest first, the names A–Z within a day either way.
        else if (sort == "new") l.sortedWith(compareBy<StoreModel> { it.versionLabel.filter(Char::isDigit).padStart(14, '0') }
            .let { if (descending) it.reversed() else it }.thenBy { it.name.lowercase() })
        else l.sortedWith(if (descending) byKey.reversed() else byKey)
    } }
    Column(verticalArrangement = Arrangement.spacedBy(Space.tight)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search the Store") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (freeGb != null) {
            Text(
                "Free on the Tiiny: ${Math.round(freeGb)} GB",
                style = MaterialTheme.typography.bodySmall,
                color = if (freeGb < 20) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        when {
            s.storeLoading && s.store == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(Space.section))
                Text("Opening the Model Store…")
            }
            s.storeError != null -> Text(s.storeError, color = MaterialTheme.colorScheme.error)
        }
        // The same filter chips as Installed.
        FilterChipsRow(filters, s.settings.showRecs, onChange = onFilters)
        if (s.store != null) TextWithButtons(text = {
            Text(
                "${list.size} of ${s.store.size} models · ${s.store.count { it.id in installed }} on your Tiiny" + searchNote(query),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }) {
            ClearSearch(query) { query = "" }
            IconButton(onClick = { vm.loadStore() }, modifier = Modifier.hint("Reload the Store")) { Icon(Icons.Filled.Refresh, contentDescription = "Reload the Store") }
            // Shares the Store as shown: the types and search chosen, then each model.
            ShareListButton {
                val how = listOfNotNull(
                    types.takeIf { it.isNotEmpty() }?.sorted()?.joinToString(", ", "Types: "),
                    query.trim().takeIf { it.isNotEmpty() }?.let { "Search: \u201c$it\u201d" },
                    FILTERS.filter { it.first in filters }.map { it.second }.plus(if (REC_FILTER in filters) listOf("👍 recommended") else emptyList())
                        .takeIf { it.isNotEmpty() }?.joinToString(", ", "Only: "),
                    "Sort: ${(STORE_SORTS.firstOrNull { it.first == sort } ?: STORE_SORTS[0]).second} ${if (descending) "↓" else "↑"}",
                ).joinToString(" · ")
                val rec = Recs.set.value.recs.map { it.id }.toSet()
                "The Tiiny's Model Store (${list.size} of ${s.store.size} · ${s.store.count { it.id in installed }} on my Tiiny · " +
                    "👍 recommended)\n" + (if (how.isNotEmpty()) "$how\n" else "") + "\n" + list.joinToString("\n") { m ->
                    listOfNotNull(
                        m.id + (if (m.id in rec) " 👍" else "") + (if (m.id in installed) " (on my Tiiny)" else ""),
                        modelType(m.type, m.id).takeIf { it.isNotBlank() },
                        m.params.takeIf { it.isNotBlank() },
                        gbSize(m.sizeBytes),
                        m.npuUsage?.let { "${Math.round(it)}% NPU" },
                        m.contextWindow?.let { "${it / 1024}k context" },
                        storeAbilities(m).joinToString(" · ").takeIf { it.isNotBlank() },
                        versionDate(m.versionLabel),
                    ).joinToString(" · ")
                }
            }
            // Sorted as on Installed (and by Newest), remembered for the Store.
            Box {
                TextButton(onClick = { sortOpen = true }, modifier = Modifier.hint("Choose what the list is ordered by")) { Text("Sort: ${(STORE_SORTS.firstOrNull { it.first == sort } ?: STORE_SORTS[0]).second} ▾") }
                ScaledDropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                    for ((k, l) in STORE_SORTS) androidx.compose.material3.DropdownMenuItem(
                        text = { Text((if (k == sort) "● " else "○ ") + l) },
                        onClick = {
                            sort = k
                            if (k == "new") descending = true
                            prefs.edit().putString("store_sort", k).putBoolean("store_desc", descending).apply()
                            sortOpen = false
                        },
                    )
                }
            }
            TextButton(onClick = { descending = !descending; prefs.edit().putBoolean("store_desc", descending).apply() }) {
                BtnLabel(if (descending) "Falling" else "Rising", symbol = if (descending) "↓" else "↑", note = "Turn the order round")
            }
        }
    }
        for (m in list) {
            val have = installed[m.id]
            // As an Installed card: name and ⓘ, the facts, the ability pictos, then at the bottom where Installed
            // says "Not loaded", "On your Tiiny" (orange); the button in the same fixed-width column on the right.
            Card(Modifier.fillMaxWidth()) {
                // The name has the card's whole width (5.8.41); only the lines below share it with the button's column.
                // Beside that column from the top, a long name was left a sliver on a narrow phone and broke mid-word.
                Column(Modifier.padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(m.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f, fill = false))
                    IconButton(onClick = { info = m }, modifier = Modifier.hint("About this model").then(Modifier.size(36.dp))) {
                        Icon(Icons.Filled.Info, contentDescription = "About this model", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                    }
                }
                Row(Modifier.height(IntrinsicSize.Min)) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            listOfNotNull(
                                modelType(m.type, m.id).takeIf { it.isNotBlank() },
                                m.params.takeIf { it.isNotBlank() },
                                m.npuUsage?.let { "${Math.round(it)}% NPU" },
                                gbSize(m.sizeBytes),
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        storeAbilities(m).takeIf { it.isNotEmpty() }?.let {
                            SignText(tags(it), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        Spacer(Modifier.weight(1f))
                        Spacer(Modifier.height(Space.gap))
                        Text(
                            when {
                                m.id in downloading -> "Downloading…"
                                m.id in waiting -> "Waiting to download (number ${waiting[m.id]})"
                                have?.needUpdate == true -> "On your Tiiny · update available"
                                have != null -> "On your Tiiny"
                                else -> "Not on your Tiiny"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = if (have != null || m.id in downloading || m.id in waiting) ORANGE else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Column(
                        // As wide as the text's size asks (5.8.41): fixed at 112 dp, bigger text cut "Download" to "Downl".
                        Modifier.width((112 * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)).dp).fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom,
                    ) {
                        Box(Modifier.fillMaxWidth().height(40.dp), contentAlignment = Alignment.Center) {
                            when {
                                m.id in downloading || m.id in waiting -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                                have?.needUpdate == true -> Button(onClick = { updateAsk = have }, modifier = Modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) { BtnLabel("Update", symbol = "⟳", note = "Download the newer version of this model; asks first") }
                                have == null -> Button(onClick = { confirm = m }, modifier = Modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) { BtnLabel("Download", symbol = "⇓", note = "Download it to the Tiiny; asks first, with its size") }
                            }
                        }
                    }
                }
                }
            }
        }
    }

    info?.let { m -> StoreInfoDialog(m) { info = null } }
    confirm?.let { m ->
        val fit = DownloadRoom.fit(m.sizeBytes, freeGb)
        val tight = fit == DownloadRoom.Fit.TIGHT || fit == DownloadRoom.Fit.TOO_BIG
        ScaledAlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Download ${m.name}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                    Text("${gbSize(m.sizeBytes)} · the Tiiny downloads it over its own Wi-Fi, which needs internet.")
                    freeGb?.let { Text("Free on the Tiiny: ${Math.round(it)} GB", color = if (tight) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) }
                    if (fit == DownloadRoom.Fit.TOO_BIG) Text(DownloadRoom.TOO_BIG, color = MaterialTheme.colorScheme.error)
                    else if (fit == DownloadRoom.Fit.TIGHT && freeGb != null) Text(DownloadRoom.tight(m.sizeBytes, freeGb), color = MaterialTheme.colorScheme.error)
                    Explain("Models shows the progress. If it fails, the app tries once more by itself after 5 minutes.")
                }
            },
            confirmButton = {
                Button(enabled = fit != DownloadRoom.Fit.TOO_BIG, modifier = Modifier.whyOff(off((fit == DownloadRoom.Fit.TOO_BIG) to DownloadRoom.WHY_OFF)),
                    onClick = { vm.download(m.id, m.name); confirm = null }) { BtnLabel("Download", symbol = "⇓", note = "Start: the Tiiny downloads it over its own Wi-Fi") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { BtnLabel("Cancel", symbol = "✕") } },
        )
    }
}

/** "About this model" for a store model. */
@Composable
private fun StoreInfoDialog(m: StoreModel, onClose: () -> Unit) {
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        title = { ClosableTitle(onClose) { Text(m.name) } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                Text("About this model", style = MaterialTheme.typography.titleSmall)
                Text(m.desc.replace("**", "").ifBlank { "The store has no description for this model." }, style = MaterialTheme.typography.bodyMedium)
                HorizontalDivider()
                val rows = listOfNotNull(
                    "ID" to m.id,
                    modelType(m.type, m.id).takeIf { it.isNotBlank() }?.let { "Type" to it },
                    m.params.takeIf { it.isNotBlank() }?.let { "Parameters" to it },
                    "Download size" to gbSize(m.sizeBytes),
                    m.npuUsage?.let { "NPU" to "${Math.round(it)}% of the NPU when loaded" },
                    m.contextWindow?.let { "Context" to if (it >= 1024) "${it / 1024}K tokens" else "$it tokens" },
                    if (m.input.isNotBlank() || m.output.isNotBlank()) "In → out" to "${m.input.replace(",", ", ")} → ${m.output}" else null,
                    m.supported.takeIf { it.isNotEmpty() }?.let { "Supports" to it.joinToString(", ") },
                    if (m.thinks) "Thinking" to "yes" else null,
                    versionDate(m.versionLabel)?.let { "Version" to it }, // as the list writes it: "29 Oct 2026", not "20261029"
                )
                for ((k, v) in rows) {
                    Column {
                        Text(k, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(v, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {},
    )
}
