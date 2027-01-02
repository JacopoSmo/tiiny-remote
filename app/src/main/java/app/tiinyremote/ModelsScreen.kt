@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package app.tiinyremote

import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Delete
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.filled.List
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.material3.Surface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilterChip
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.filled.Info
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.saveable.rememberSaveable

// The Models page: installed models and the Store, each model's card and its info.

@Composable
internal fun ModelsScreen(s: UiState, vm: MainViewModel, st: StudioViewModel, onOpenSettings: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("models_ui", android.content.Context.MODE_PRIVATE) }
    // Filters, sorting and favourites are remembered.
    var filters by remember { mutableStateOf(prefs.getStringSet("filters", emptySet())!!.toSet()) }
    var sort by remember { mutableStateOf(prefs.getString("sort", "name") ?: "name") }
    var cleanUp by remember { mutableStateOf(false) }
    if (cleanUp) ScaledAlertDialog(
        onDismissRequest = { cleanUp = false },
        title = { ClosableTitle({ cleanUp = false }) { Text("Disk clean-up") } },
        text = { Column(verticalArrangement = Arrangement.spacedBy(Space.tight)) { CleanUpCard(s, heading = false) } },
        confirmButton = {},
    )
    var descending by remember { mutableStateOf(prefs.getBoolean("desc", false)) }
    var favs by remember { mutableStateOf(prefs.getStringSet("favs", emptySet())!!.toSet()) }
    var loadedFirst by remember { mutableStateOf(prefs.getBoolean("loaded_first", false)) }
    var info by remember { mutableStateOf<ModelInfo?>(null) }
    var workOf by remember { mutableStateOf<ModelInfo?>(null) }
    val recSet by Recs.set.collectAsState()
    var recsFocus by remember { mutableStateOf<List<String>?>(null) }
    var recWhy by remember { mutableStateOf<ModelInfo?>(null) }
    workOf?.let { m -> WorkDialog(m, s.settings, onInterrupt = { vm.interruptAll() }) { workOf = null } }
    var renameM by remember { mutableStateOf<ModelInfo?>(null) }
    var statsM by remember { mutableStateOf<ModelInfo?>(null) }
    statsM?.let { ModelStatsDialog(it, st, s.models) { statsM = null } }
    var deleteM by remember { mutableStateOf<ModelInfo?>(null) }
    // Update asks first (5.8.77), as a download does.
    var updateM by remember { mutableStateOf<ModelInfo?>(null) }
    updateM?.let { m -> UpdateAsk(vm, listOf(m)) { updateM = null } }
    var storeView by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var typeSel by remember { mutableStateOf(prefs.getStringSet("types", emptySet())!!.toSet()) }
    var typesOpen by remember { mutableStateOf(false) }
    // The Store's kinds too: one that no installed model has could not be chosen for the Store's list.
    val typeOrder = remember(s.models, s.store) {
        (s.models.map { it.type } + s.store.orEmpty().map { it.type }).filter { it.isNotBlank() }.distinct().sortedBy { modelType(it).lowercase() } // A to Z by the word shown (5.8.114)
    }
    val stats by vm.stats.collectAsState()
    var sortOpen by remember { mutableStateOf(false) }
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }

    val active = FILTERS.filter { it.first in filters }
    val recIds = if (s.settings.showRecs) recSet.recs.map { it.id }.toSet() else emptySet()
    val byKey: Comparator<ModelInfo> = when (sort) {
        "type" -> compareBy<ModelInfo>({ it.type.ifBlank { "~" }.lowercase() }, { it.name.lowercase() })
        "npu" -> compareBy<ModelInfo>({ it.npuUsage ?: Double.MAX_VALUE }, { it.name.lowercase() })
        // The recommended ones (👍) first, by name, then the rest by name.
        "rec" -> compareBy<ModelInfo>({ if (it.id in recIds) 0 else 1 }, { it.name.lowercase() })
        else -> compareBy { it.name.lowercase() }
    }
    val list = s.models.withOwnWork()
        .filter { m -> active.all { it.third(m) } && (REC_FILTER !in filters || recIds.isEmpty() || m.id in recIds) && (typeSel.isEmpty() || m.type in typeSel || CODING in typeSel && m.codes) }
        // "Search installed models": every word in its name, id, type, size or abilities, as in the Store.
        .filter { m -> searchWords(query).let { w -> w.isEmpty() || searchHay(m.name, m.id, m.type + " " + m.typeShown, "", m.supported).let { h -> w.all { it in h } } } }
        .sortedWith(
            compareBy<ModelInfo>(
                { if (loadedFirst && it.status != "stopped") 0 else 1 }, // loaded models first, when that's on
                { if (it.id in favs) 0 else 1 }, // favourites on top
                { if (it.id in s.unavailable && it.status == "stopped") 1 else 0 },
            ).then(if (descending) byKey.reversed() else byKey)
        )

    val modelList = androidx.compose.foundation.lazy.rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = modelList,
        contentPadding = PaddingValues(Space.page),
        verticalArrangement = Arrangement.spacedBy(Space.section),
    ) {
        // Online/offline and the loaded models are in the status bar at the top; this card only shows when something needs doing.
        // The VPN lives in the status bar (🛡 while on) and its panel; offline away from home, the card offers it.
        if (s.device.awake || s.device in setOf(DeviceState.LOCKED, DeviceState.NOT_CONFIGURED, DeviceState.UNAUTHORIZED, DeviceState.ERROR) ||
            (s.device == DeviceState.UNREACHABLE && (s.deviceMessage.isNotBlank() || (s.vpnSetUp && !s.vpn.anyOn)))
        ) {
            item { StatusCard(s, vm, onUnlock = { vm.unlock() }, onSettings = onOpenSettings) }
        }
        if (s.device == DeviceState.ONLINE) {
            item {
                // Installed models, or the Model Store.
                val updates = s.models.count { it.needUpdate }
                // Installed and Store on the left; Types at the right edge, apart from them (5.8.76, as Connectors in
                // Automate): it isn't a third list, it narrows both. On a narrow screen with large text it goes on a
                // second row only when it doesn't fit on the first (5.8.44).
                TextWithButtons(text = { androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
                    FilterChip(
                        selected = !storeView, modifier = Modifier.hint("The models on your Tiiny (⟳: with an update)"),
                        onClick = { storeView = false },
                        label = { Text("Installed ${s.models.size}" + if (updates > 0) " · ⟳ $updates" else "") },
                    )
                    FilterChip(
                        selected = storeView, modifier = Modifier.hint("The models the Tiiny offers to download"),
                        onClick = { storeView = true; if (s.store == null) vm.loadStore() },
                        label = { Text("Store" + (s.store?.let { " ${it.size}" } ?: "")) },
                    )
                } }) {
                    // Types: every kind of model the Tiiny has, for both lists.
                    Box {
                        FilterChip(
                            selected = typeSel.isNotEmpty(), modifier = Modifier.hint("Show only some kinds of model (chat, image, voice…)"),
                            onClick = { typesOpen = true },
                            label = { Text(if (typeSel.isEmpty()) "Types ▾" else "Types ${typeSel.size} ▾") },
                        )
                        ScaledDropdownMenu(expanded = typesOpen, onDismissRequest = { typesOpen = false }, modifier = Modifier.heightIn(max = Most.window)) {
                            DropdownMenuItem(
                                text = { Text((if (typeSel.isEmpty()) "● " else "○ ") + "All types") },
                                onClick = { typeSel = emptySet(); prefs.edit().putStringSet("types", typeSel).apply() },
                            )
                            HorizontalDivider()
                            // Coding: not a type of its own on the Tiiny, but chat models that are good at code (see Code).
                            val nCode = if (storeView) s.store?.count { (it.type == "Text Generation" || it.type == "Image-Text-to-Text") && codesByName(it.id) } ?: 0
                                else s.models.count { it.codes }
                            DropdownMenuItem(
                                text = { Text((if (CODING in typeSel) "☑ " else "☐ ") + "💻 Coding  ($nCode)") },
                                onClick = {
                                    typeSel = if (CODING in typeSel) typeSel - CODING else typeSel + CODING
                                    prefs.edit().putStringSet("types", typeSel).apply()
                                },
                            )
                            for (t in typeOrder) {
                                val n = if (storeView) s.store?.count { it.type == t } ?: 0 else s.models.count { it.type == t }
                                DropdownMenuItem(
                                    text = { SignText((if (t in typeSel) "☑ " else "☐ ") + typeIcon(t) + " " + modelType(t) + "  ($n)") },
                                    onClick = {
                                        typeSel = if (t in typeSel) typeSel - t else typeSel + t
                                        prefs.edit().putStringSet("types", typeSel).apply()
                                    },
                                )
                            }
                        }
                    }
                }
            }
            if (s.downloads.isNotEmpty() || s.queued.isNotEmpty()) item { DownloadsCard(s, vm) }
            if (storeView) {
                item {
                    StoreList(s, vm, stats?.diskFreeGb, typeSel, filters, recIds) {
                        filters = it
                        prefs.edit().putStringSet("filters", it).apply()
                    }
                }
            } else {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(Space.tight)) {
                    // As in the Store: search, the space free on the Tiiny, the filter chips, then count, Share and Sort.
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Search installed models") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    // Disk clean-up beside the figure it changes (5.8.134: it sat in Settings → Tiiny, where nobody looked for it).
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stats?.diskFreeGb?.let { "Free on the Tiiny: ${Math.round(it)} GB" }.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = if ((stats?.diskFreeGb ?: 99.0) < 20) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { cleanUp = true }) { BtnLabel("Disk clean-up", symbol = "🧹", note = "Look for what is left over on the Tiiny's disk and remove the kinds you tick. Asks first") }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilterChipsRow(filters, s.settings.showRecs, Modifier.weight(1f)) {
                            filters = it
                            prefs.edit().putStringSet("filters", it).apply()
                        }
                        Spacer(Modifier.width(Space.gap))
                        // Updates at a glance: every model with an update, and the updates under way, in one list.
                        val updatingIds = s.downloads.map { it.id }.toSet()
                        val toUpdate = s.models.filter { it.needUpdate || it.id in updatingIds }
                        var updatesOpen by remember { mutableStateOf(false) }
                        if (toUpdate.isNotEmpty()) {
                            BadgedBox(badge = { Badge { Text("${toUpdate.size}") } }) {
                                Surface(
                                    onClick = { updatesOpen = true },
                                    shape = CircleShape,
                                    color = Color.Transparent,
                                    border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                                    modifier = Modifier.size(40.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text("⟳", style = MaterialTheme.typography.sign, color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.semantics { contentDescription = "Update models: ${toUpdate.size}" })
                                    }
                                }
                            }
                            Spacer(Modifier.width(Space.gap))
                        }
                        if (updatesOpen) UpdatesDialog(s, vm) { updatesOpen = false }
                        // Round button in the "Loaded" colour: loaded models to the top.
                        val loadedColor = StatusColours.now.work
                        Surface(
                            onClick = {
                                loadedFirst = !loadedFirst
                                prefs.edit().putBoolean("loaded_first", loadedFirst).apply()
                            },
                            shape = CircleShape,
                            color = if (loadedFirst) StatusColours.FILL.work else Color.Transparent,
                            border = BorderStroke(2.dp, loadedColor),
                            modifier = Modifier.size(40.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Filled.PlayArrow,
                                    contentDescription = if (loadedFirst) "Loaded models first: on" else "Loaded models first: off",
                                    tint = if (loadedFirst) Color.White else loadedColor,
                                )
                            }
                        }
                    }
                    TextWithButtons(text = {
                        Text(
                            "${list.size} of ${s.models.size} models" + listOfNotNull(
                                if (loadedFirst) "loaded first" else null,
                                if (favs.isNotEmpty()) "★ first" else null,
                            ).joinToString("") { " · $it" } + searchNote(query),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }) {
                        ClearSearch(query) { query = "" }
                        // Shares the list as it's shown: the filters, types and sort chosen, then each model.
                        ShareListButton {
                            val how = listOfNotNull(
                                active.map { it.second }.plus(if (REC_FILTER in filters) listOf("👍 recommended") else emptyList())
                                    .takeIf { it.isNotEmpty() }?.joinToString(", ", "Only: "),
                                query.trim().takeIf { it.isNotEmpty() }?.let { "Search: \"$it\"" },
                                typeSel.takeIf { it.isNotEmpty() }?.sorted()?.joinToString(", ", "Types: "),
                                "Sort: ${(SORTS.firstOrNull { it.first == sort } ?: SORTS[0]).second} ${if (descending) "↓" else "↑"}",
                                if (favs.isNotEmpty()) "★ first" else null,
                                if (loadedFirst) "loaded first" else null,
                            ).joinToString(" · ")
                            "Installed models on my Tiiny (${list.size} of ${s.models.size})\n$how\n\n" + list.joinToString("\n") { m ->
                                listOfNotNull(
                                    m.id + (if (m.id in favs) " ★" else "") + (if (m.id in recIds) " 👍" else ""),
                                    m.typeShown.takeIf { it.isNotBlank() },
                                    m.npuUsage?.let { "${Math.round(it)}% NPU" + (RealShare.note(m.id, it)?.let { r -> " ($r)" } ?: "") },
                                    m.sizeBytes.takeIf { it > 0 }?.let { gbSize(it) },
                                    m.loadsIn?.let { "loads in ~${fmtSec(it)}" },
                                    if (m.running) "loaded" else "not loaded",
                                    listOfNotNull(
                                        "thinks".takeIf { m.thinks }, "makes things".takeIf { m.makesThings },
                                        "sees images".takeIf { m.isChat && m.seesImages }, "mixture of experts".takeIf { m.isMoE },
                                    ).joinToString(", ").ifBlank { null },
                                ).joinToString(" · ")
                            }
                        }
                        Box {
                            TextButton(onClick = { sortOpen = true }, modifier = Modifier.hint("Choose what the list is ordered by")) { Text("Sort: ${(SORTS.firstOrNull { it.first == sort } ?: SORTS[0]).second} ▾") }
                            ScaledDropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                                for ((k, l) in SORTS) DropdownMenuItem(
                                    text = { Text((if (k == sort) "● " else "○ ") + l) },
                                    onClick = {
                                        sort = k
                                        prefs.edit().putString("sort", k).apply()
                                        sortOpen = false
                                    },
                                )
                            }
                        }
                        TextButton(onClick = { descending = !descending; prefs.edit().putBoolean("desc", descending).apply() }) {
                            BtnLabel(if (descending) "Falling" else "Rising", symbol = if (descending) "↓" else "↑", note = "Turn the order round")
                        }
                    }
                }
            }
            if (list.isEmpty()) {
                item { Text(if (s.models.isEmpty()) "No models on the Tiiny yet. Download some from the Store above." else "No model matches all the chosen filters.") }
            }
            items(list.distinctBy { it.id }, key = { it.id }) { m ->
                ModelCard(
                    m = m,
                    working = m.id in s.working,
                    unavailable = m.id in s.unavailable && m.status == "stopped",
                    favourite = m.id in favs,
                    onFavourite = {
                        favs = if (m.id in favs) favs - m.id else favs + m.id
                        prefs.edit().putStringSet("favs", favs).apply()
                    },
                    onInfo = { info = m },
                    onRename = { renameM = m },
                    onStats = { statsM = m },
                    onUpdate = { updateM = m },
                    updating = s.downloads.firstOrNull { it.id == m.id },
                    onDelete = { deleteM = m },
                    onLoad = { vm.load(m) },
                    onRetry = { vm.retry(m) },
                    onWork = { workOf = m },
                    onUnload = { vm.unload(m) },
                    recommendedFor = if (s.settings.showRecs) recSet.recs.filter { it.id == m.id }.map { it.task }.distinct() else emptyList(),
                    // 👍 beside a model: why this one (all of them from there, or 👍 at the top).
                    onRecs = { recWhy = m },
                )
            }
            }
        }
    }
    JumpButtons(modelList, "model") // ⤒ ⤓ (5.8.67): one model up or down; twice quickly, top or end
    }
    deleteM?.let { m ->
        ScaledAlertDialog(
            onDismissRequest = { deleteM = null },
            title = { Text("Delete ${m.name}?") },
            text = {
                Text(
                    "This removes the model from the Tiiny" + (if (m.sizeBytes > 0) " and frees ${gbSize(m.sizeBytes)}" else "") +
                        ". You can download it again from the Store.",
                )
            },
            // The model as it is now, not as it was when the bin was tapped: one loaded meanwhile (by the helper, Always
            // ready, the NAS) isn't deleted from under its work (5.8.28).
            confirmButton = {
                val now = s.models.firstOrNull { it.id == m.id }
                val busyNow = now != null && now.status != "stopped"
                DangerButton("Delete", enabled = !busyNow, onClick = { vm.deleteModel(now ?: m); deleteM = null },
                    modifier = Modifier.whyOff(off(busyNow to "It was loaded meanwhile: unload it first.")), note = "Delete the model from the Tiiny; it can be downloaded again")
            },
            dismissButton = { TextButton(onClick = { deleteM = null }) { BtnLabel("Cancel", symbol = "✕") } },
        )
    }
    info?.let { m -> ModelInfoDialog(s.models.firstOrNull { it.id == m.id } ?: m, onReinstall = { vm.reinstall(s.models.firstOrNull { it.id == m.id } ?: m) }) { info = null } }
    recsFocus?.let { f -> RecsDialog(st, s.models, f) { recsFocus = null } }
    recWhy?.let { m ->
        RecWhyDialog(st, m.id, s.models, onClose = { recWhy = null }, onAll = {
            recsFocus = recSet.recs.filter { it.id == m.id }.map { it.task }.distinct(); recWhy = null
        })
    }
    renameM?.let { m ->
        var name by remember(m.id) { mutableStateOf(m.name) }
        ScaledAlertDialog(
            onDismissRequest = { renameM = null },
            title = { Text("Rename model") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                    Text("Only in this app. The Tiiny's name: ${m.fullName.ifBlank { m.name }}", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Name in this app") })
                }
            },
            confirmButton = { TextButton(onClick = { vm.renameModel(m.id, name); renameM = null }) { BtnLabel("Save", symbol = "✓", note = "Show the model under this name in the app") } },
            dismissButton = {
                run {
                    TextButton(onClick = { vm.renameModel(m.id, ""); renameM = null }) { BtnLabel("Use original", symbol = SIGN_REFRESH, note = "Back to the model's own name") }
                    TextButton(onClick = { renameM = null }) { BtnLabel("Cancel", symbol = "✕") }
                }
            },
        )
    }
}

/** A small "MoE" tag beside a mixture-of-experts model's name. */
@Composable
fun MoeBadge() {
    Text(
        tag("MoE"),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onTertiaryContainer,
        maxLines = 1,
        modifier = Modifier
            .padding(start = 6.dp)
            .background(MaterialTheme.colorScheme.tertiaryContainer, Corner.item)
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

/**
 * "About this model", as in Tiiny Studio: the model's own description plus what the Tiiny says about it. As wide as
 * the screen allows (up to 640 dp), so square and narrow screens both get a readable box, and a title that fits.
 */
@Composable
internal fun ModelInfoDialog(m: ModelInfo, onReinstall: (() -> Unit)? = null, onClose: () -> Unit) {
    val full = m.fullName.ifBlank { m.name }
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.92f).widthIn(max = 640.dp),
        title = {
            ClosableTitle(onClose) {
                Column {
                    Text(full.substringAfterLast('/'), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if ('/' in full) Text(full.substringBeforeLast('/'), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                if (m.fullName.isNotBlank() && m.fullName != m.name) {
                    Text("Shown in this app as \"${m.name}\"", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                Text("About this model", style = MaterialTheme.typography.titleSmall)
                Text(m.desc.replace("**", "").ifBlank { "The Tiiny has no description for this model." }, style = MaterialTheme.typography.bodyMedium)
                HorizontalDivider()
                val rows = listOfNotNull(
                    "Full name" to m.fullName.ifBlank { m.name },
                    versionDate(m.versionLabel)?.let { "Version" to it + if (m.needUpdate) " (update available)" else "" },
                    m.sizeBytes.takeIf { it > 0 }?.let { "Size on the Tiiny" to gbSize(it) },
                    "ID" to m.id,
                    m.typeShown.takeIf { it.isNotBlank() }?.let { "Type" to it },
                    m.input.takeIf { it.isNotBlank() }?.let { "Input" to it.replace(",", ", ") },
                    m.supported.takeIf { it.isNotEmpty() }?.let { "Supports" to it.joinToString(", ") },
                    m.abilities.takeIf { it.isNotEmpty() }?.let { "In this app" to it.joinToString(" · ") },
                    if (m.isMoE) "Architecture" to "Mixture of experts" + (m.activeParams?.let { ": about $it active per word" } ?: "") +
                        ", so it writes much faster than a dense model of its size" else null,
                    m.npuUsage?.let { "NPU" to "${pct(it)} of the NPU when loaded" + (RealShare.storeNote(m.id, it)?.let { r -> " as the Tiiny registered it at install; $r, and the app reckons with that." + (if (m.protected) "" else " Deleting the model and installing it again from the Store makes the Tiiny register the new share") } ?: RealShare.note(m.id, it)?.let { r -> " as the Tiiny registers it; $r from its first image on (measured by Tiiny support), and the app reckons with that. Deleting the model and installing it again from the Store can make the Tiiny register the real share" } ?: "") },
                    // What this Tiiny was seen to take (5.8.88): the Memory test's reading, or the rise seen in use.
                    MemLearn.line(m.id, Stats.npuMem?.second?.let { it / 1024 })?.let { "Measured" to it },
                    m.loadsIn?.let { "Loading" to "about ${fmtSec(it)}" },
                    if (m.thinks) "Thinking" to (if (m.alwaysThinks) "always reasons; depth Low to High on the chat's Thinking slider" else "Off to Max on the chat's Thinking slider") else null,
                    "Status" to when (m.status) {
                        "running" -> if (m.busy) "loaded, working" else "loaded"
                        "loading" -> "loading"
                        else -> "not loaded"
                    },
                )
                for ((k, v) in rows) {
                    Column {
                        Text(k, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(v, style = MaterialTheme.typography.bodySmall)
                    }
                }
                // A model that refused more than one image a message: said, and a tap to try 3 again (MultiImage).
                val ctx = androidx.compose.ui.platform.LocalContext.current
                var oneImage by remember(m.id) { mutableStateOf(m.seesImages && MultiImage.learnt(ctx, m.id)) }
                if (oneImage) {
                    HorizontalDivider()
                    Text(
                        "Takes 1 image per message (learnt: it refused more). A TiinyOS update allows 3 again by itself.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TextButton(onClick = { MultiImage.forget(ctx, m.id); oneImage = false }, modifier = Modifier.hint("Forget that this model refused several images: up to 3 per message again")) { Text("🖼 Allow 3 images again") }
                }
                // Sampling (5.8.27): the temperature while it thinks and the one for its answer, per model.
                if (m.isChat) {
                    HorizontalDivider()
                    SamplingBlock(m)
                }
                if (m.protected) Explain("Can't be deleted: TiinyOS needs it for its own file and chat search.") else if (onReinstall != null && m.status == "stopped") {
                    // For a model that keeps failing to load: deleted and downloaded again. Asks with a second tap.
                    HorizontalDivider()
                    DangerButton("Reinstall", onClick = { onReinstall(); onClose() }, symbol = "⟳", twice = true, note = "Deleted and downloaded again; tap twice",
                        asks = "Tap again: delete ${m.name} and download it again (${m.sizeBytes.takeIf { it > 0 }?.let { gbSize(it) } ?: "its full size"})")
                    Explain("For a model that keeps failing to load: deleted and downloaded again. Not while it's loaded.")
                }
            }
        },
        confirmButton = {},
    )
}

@Composable
internal fun ModelCard(
    m: ModelInfo,
    working: Boolean,
    unavailable: Boolean,
    favourite: Boolean,
    onFavourite: () -> Unit,
    onInfo: () -> Unit,
    onRename: () -> Unit,
    onStats: () -> Unit = {},
    onUpdate: () -> Unit,
    /** Its update under way (from the Tiiny's download list), shown instead of "Update available". */
    updating: Download? = null,
    onDelete: () -> Unit,
    onLoad: () -> Unit,
    onRetry: () -> Unit,
    onUnload: () -> Unit,
    /** ⏳ "Loaded · working" tapped: what it's doing (WorkDialog). */
    onWork: () -> Unit = {},
    /** The tasks this model is recommended for (👍 beside its name; tapped: the recommendations, those tasks marked). */
    recommendedFor: List<String> = emptyList(),
    onRecs: () -> Unit = {},
) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.height(IntrinsicSize.Min).padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 12.dp)) {
            Column(Modifier.weight(1f)) {
                // The name first; its buttons beside it when there's room, else on a line of their own (5.8.27: on a narrow
                // or large-print screen five buttons left the name one letter a line).
                FlowRow {
                    Text(m.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.align(Alignment.CenterVertically))
                    if (m.isMoE) Box(Modifier.align(Alignment.CenterVertically)) { MoeBadge() }
                    Row(Modifier.align(Alignment.CenterVertically), verticalAlignment = Alignment.CenterVertically) {
                        if (recommendedFor.isNotEmpty()) IconButton(onClick = onRecs, modifier = Modifier.hint("Recommended for").then(Modifier.size(36.dp))) {
                            // The same 👍 as at the top of the page (a line pictogram with line icons on).
                            SignText("👍", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { contentDescription = "Recommended: for what" })
                        }
                        IconButton(onClick = onInfo, modifier = Modifier.hint("About this model").then(Modifier.size(36.dp))) {
                            Icon(Icons.Filled.Info, contentDescription = "About this model", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = onRename, modifier = Modifier.hint("Rename in this app").then(Modifier.size(32.dp))) {
                            Icon(Icons.Filled.Edit, contentDescription = "Rename in this app", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = onStats, modifier = Modifier.hint("Statistics").then(Modifier.size(32.dp))) {
                            SignText("📊", style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { contentDescription = "Statistics of this model" })
                        }
                        if (m.status == "stopped" && !m.protected) IconButton(onClick = onDelete, modifier = Modifier.hint("Delete from the Tiiny").then(Modifier.size(32.dp))) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete from the Tiiny", tint = MaterialTheme.colorScheme.error.copy(alpha = 0.8f), modifier = Modifier.size(18.dp))
                        }
                    }
                }
                if (updating != null) {
                    // The update under way: its share, live from the Tiiny's download list.
                    Column(Modifier.fillMaxWidth()) {
                        Text(
                            when {
                                updating.failed -> "Update stopped by a problem"
                                updating.paused -> "Update paused" + (updating.progress?.let { " at ${Math.round(it)}%" } ?: "")
                                else -> "Updating " + (updating.progress?.let { "${Math.round(it)}%" } ?: "…")
                            },
                            style = MaterialTheme.typography.labelLarge, color = StatusColours.now.work,
                        )
                        updating.progress?.let { LinearProgressIndicator(progress = { (it / 100).toFloat() }, modifier = Modifier.fillMaxWidth(), color = StatusColours.now.work) }
                    }
                } else if (m.needUpdate) {
                    TextButton(
                        onClick = onUpdate,
                        colors = ButtonDefaults.textButtonColors(containerColor = StatusColours.now.work.copy(alpha = 0.15f), contentColor = StatusColours.now.work),
                    ) { BtnLabel("Update available", symbol = "⟳", note = "Download the newer version of this model") }
                }
                val meta = listOfNotNull(
                    m.typeShown.takeIf { it.isNotBlank() },
                    m.npuUsage?.let { "${pct(it)} NPU" + (RealShare.note(m.id, it)?.let { r -> " ($r)" } ?: "") },
                    m.loadsIn?.let { "loads in ~${fmtSec(it)}" },
                    m.sizeBytes.takeIf { it > 0 }?.let { gbSize(it) },
                ).joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (m.abilities.isNotEmpty()) {
                    SignText(tags(m.abilities), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                if (unavailable) {
                    ErrorLine(
                        "The Tiiny lists this model but can't load it, often a leftover copy. Delete it with the bin above to remove it.",
                    )
                }
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.height(Space.gap))
                Text(
                    when {
                        m.running -> if (m.busy) "Loaded · ${tag("working")} ›" else "Loaded"
                        // How far, and about how long still (from the Tiiny's own load time), when it says (5.8.21).
                        m.status == "loading" -> "Loading" + (m.loadProgress?.let { p -> " · $p%" + (m.loadsIn?.let { t -> " · about ${fmtSec(maxOf(1, t * (100 - p) / 100))} left" } ?: "") } ?: "…")
                        unavailable -> "Not available on the Tiiny"
                        else -> "Not loaded"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = if (m.running) StatusColours.now.work else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = if (m.busy && m.running) Modifier.clickable { onWork() } else Modifier,
                )
            }
            // The same fixed-width column on every card: the star always sits centred above the button.
            Column(
                // As wide as the text's size asks (5.9.5), as in the Store.
                Modifier.width((112 * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)).dp).fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = onFavourite, modifier = Modifier.hint("Favourite")) {
                    Text(
                        if (favourite) "★" else "☆",
                        style = MaterialTheme.typography.titleLarge,
                        color = if (favourite) StatusColours.now.wait else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Box(Modifier.fillMaxWidth().height(40.dp), contentAlignment = Alignment.Center) {
                    when {
                        working || m.status == "loading" -> Ring(big = true)
                        // Slim side padding (5.8.42), as in the Store: the sign and the word need the column's width.
                        m.running -> OutlinedButton(onClick = onUnload, modifier = Modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) { BtnLabel("Unload", symbol = "■", note = "Take the model off the NPU; it stays installed") }
                        unavailable -> TextButton(onClick = onRetry, modifier = Modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) { BtnLabel("Try again", symbol = SIGN_REFRESH, note = "Ask the Tiiny for this model again") }
                        else -> Button(onClick = onLoad, modifier = Modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) { BtnLabel("Load", symbol = SIGN_PLAY, note = "Load the model onto the NPU; " + (m.loadsIn?.let { "about ${fmtSec(it)}" } ?: "roughly 30 to 60 seconds")) }
                    }
                }
            }
        }
    }
}

/** A share button for a list: [text] builds what's sent (the list as shown), handed to Android's share sheet. */
@Composable
internal fun ShareListButton(text: () -> String) {
    val ctx = LocalContext.current
    IconButton(onClick = {
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
            .putExtra(android.content.Intent.EXTRA_TEXT, text())
        ctx.startActivity(android.content.Intent.createChooser(send, "Share the list"))
    }, modifier = Modifier.hint("Share the list as shown")) {
        Icon(androidx.compose.material.icons.Icons.Filled.Share, contentDescription = "Share the list as shown",
            tint = MaterialTheme.colorScheme.primary)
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
