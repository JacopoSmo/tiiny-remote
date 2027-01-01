@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.tiinyremote

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** What any screen needs to offer a model from the Store: the list, what's on the Tiiny, and Download. */
class ModelShop(
    val store: List<StoreModel>?,
    val installed: Set<String>,
    val downloading: Set<String>,
    val showRecs: Boolean,
    val download: (String, String) -> Unit,
    val loadStore: () -> Unit,
) {
    fun storeModel(id: String) = store?.firstOrNull { it.id == id }
    fun sizeOf(id: String) = storeModel(id)?.sizeBytes?.takeIf { it > 0 }?.let { "%.1f GB".format(java.util.Locale.ENGLISH, it / 1e9) }
    fun nameOf(id: String) = storeModel(id)?.name ?: id.substringAfterLast('/')
}

val LocalModelShop = staticCompositionLocalOf<ModelShop?> { null }

/**
 * Asks once before a download: the model, why, its size and NPU share, and what's free on the Tiiny. [ids] may be
 * several ("Download all missing"): the sizes are added up.
 */
@Composable
internal fun DownloadAsk(ids: List<String>, why: String?, onClose: () -> Unit) {
    val shop = LocalModelShop.current ?: return onClose()
    // A few seconds after the screen opens (5.8.21): the start needs the models first, the Store can follow.
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(4_000); if (shop.store == null) shop.loadStore() }
    val total = ids.sumOf { shop.storeModel(it)?.sizeBytes ?: 0L }
    val free = Stats.freeGb
    val fit = DownloadRoom.fit(total, free)
    val tooBig = fit == DownloadRoom.Fit.TOO_BIG
    ScaledAlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (ids.size == 1) "Download ${shop.nameOf(ids[0])}?" else "Download ${ids.size} models?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                why?.let { Text(it) }
                if (ids.size > 1) for (id in ids) Text("• ${shop.nameOf(id)}" + (shop.sizeOf(id)?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodySmall)
                Text(
                    (if (total > 0) "%.1f GB".format(java.util.Locale.ENGLISH, total / 1e9) else "Size not known yet") +
                        (if (ids.size == 1) shop.storeModel(ids[0])?.npuUsage?.let { " · ${Math.round(it)}% of the NPU when loaded" } ?: "" else "") +
                        (free?.let { " · free on the Tiiny: ${Math.round(it)} GB" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (tooBig || fit == DownloadRoom.Fit.TIGHT) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (tooBig) Text(DownloadRoom.TOO_BIG, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                else if (fit == DownloadRoom.Fit.TIGHT && free != null) Text(DownloadRoom.tight(total, free), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                Explain("The Tiiny downloads it over its own Wi-Fi; Models shows the progress. If it fails, the app tries once more by itself after 5 minutes.")
            }
        },
        confirmButton = {
            TextButton(enabled = !tooBig, modifier = Modifier.whyOff(off(tooBig to DownloadRoom.WHY_OFF)), onClick = {
                ids.forEach { shop.download(it, shop.nameOf(it)) }
                onClose()
            }) { BtnLabel("Download", symbol = "⇓", note = "Start: the Tiiny downloads it over its own Wi-Fi") }
        },
        dismissButton = { TextButton(onClick = onClose) { BtnLabel("Cancel", symbol = "✕") } },
    )
}

/** One proposed change: the function, the pick now and the one proposed with its evidence, who agreed; Accept or keep. */
@Composable
private fun ProposalRow(p: RecReview.Proposal, shop: ModelShop?) {
    val ctx = LocalContext.current
    fun name(id: String) = shop?.nameOf(id) ?: id.substringAfterLast('/')
    Column(Modifier.fillMaxWidth().padding(top = Space.gap)) {
        Text(Recs.TASKS.firstOrNull { it.key == p.task }?.label ?: p.task, style = MaterialTheme.typography.titleSmall)
        Text("Now: " + p.now.joinToString(", ") { name(it) }.ifBlank { "no pick" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        for (r in p.picks) Text("Proposed: ${name(r.id)} · ${r.why.ifBlank { "no reason given" }}", style = MaterialTheme.typography.bodySmall)
        Text(
            if (p.alone) "One reviewer only: ${p.by.joinToString(", ")}" + (if (p.of > 1) " (of ${p.of})" else "") + "."
            else "${p.by.size} of ${p.of} reviewers agree: ${p.by.joinToString(", ")}.",
            style = MaterialTheme.typography.bodySmall, color = if (p.alone) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        androidx.compose.foundation.layout.FlowRow(verticalArrangement = Arrangement.Center) {
            TextButton(onClick = { Recs.accept(ctx, p) }) { BtnLabel("Accept", symbol = "✓", note = "Put this pick into the recommended set; the other functions stay") }
            TextButton(onClick = { Recs.keep(ctx, p) }) { BtnLabel("Keep as it is", symbol = "✕", note = "The set's pick stays; this proposal goes") }
        }
    }
}

/**
 * The recommended set as a table: one row per task, the model, why, and ✓ (on the Tiiny), ⇓ (downloadable) or …
 * (downloading). Download all missing; and Update with the Tiiny's AI, a review that proposes changes (5.8.115).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecsDialog(st: StudioViewModel, models: List<ModelInfo>, focus: List<String> = emptyList(), onClose: () -> Unit) {
    val shop = LocalModelShop.current
    val set by Recs.set.collectAsState()
    val busy by st.recBusy.collectAsState()
    val result by st.recResult.collectAsState()
    val ctx = LocalContext.current
    var ask by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(4_000); if (shop?.store == null) shop?.loadStore() }
    ask?.let { DownloadAsk(it, null) { ask = null } }
    var whyId by remember { mutableStateOf<String?>(null) }
    whyId?.let { RecWhyDialog(st, it, models, onClose = { whyId = null }) }
    // 5.8.164: each model's Truth result that still counts (by model id), shown beside its picks.
    val graded by st.tests.qualityHistory.collectAsState()
    val truth = remember(graded, models) {
        st.tests.truthLatest(models).mapNotNull { (key, r) -> models.firstOrNull { it.testKey == key }?.let { it.id to TruthMath.row(r) } }.toMap()
    }
    val missing = set.recs.map { it.id }.distinct().filter { shop != null && it !in shop.installed && it !in shop.downloading && shop.storeModel(it) != null }
    val reviewer = Recs.reviewer(models)
    // Built by hand rather than AlertDialog: its button area (24 dp + button + 24 dp) is too tall under a long list.
    // Counted as an open dialog, with the note bubble inside it (a long-press note showed behind it otherwise).
    androidx.compose.runtime.DisposableEffect(Unit) { UndoLayer.open.value++; onDispose { UndoLayer.open.value-- } }
    // The broad form, as the statistics windows (5.8.116): the reasons grew, and at the narrow default width they wrapped into many short lines.
    BasicAlertDialog(onDismissRequest = onClose, modifier = Modifier.fillMaxWidth(0.96f).widthIn(max = 720.dp),
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
      Surface(shape = AlertDialogDefaults.shape, color = AlertDialogDefaults.containerColor, tonalElevation = AlertDialogDefaults.TonalElevation) {
       Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 6.dp)) {
        ClosableTitle(onClose) { Text("👍 Recommended models", style = MaterialTheme.typography.headlineSmall, color = AlertDialogDefaults.titleContentColor) }
        Spacer(Modifier.size(Space.section))
        NoteInline()
            Column(Modifier.weight(1f, fill = false).heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
                Text(
                    "As of ${set.asOf} · by ${set.by}" + (if (set.approved) ", with changes you approved" else "") + ". ✓ on your Tiiny · ⇓ tap to download · … downloading.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // What the last review proposes (5.8.115): nothing is in the set until it is accepted here.
                val proposals by Recs.proposals.collectAsState()
                if (proposals.isNotEmpty()) {
                    Spacer(Modifier.size(Space.gap))
                    Text("The review proposes " + count(proposals.size, "change") + ". Nothing changes until you accept it.", style = MaterialTheme.typography.titleSmall)
                    for (p in proposals) ProposalRow(p, shop)
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                }
                // Where a pick is from, as three chapters (5.8.122; since 5.8.113 it stood after every function's title,
                // which made each title two or three lines long).
                var chapterSaid = ""
                for (t in RecChapters.sorted(Recs.TASKS.map { it.key }, set.recs.filter { it.tested }.map { it.task }.toSet()) { k -> Recs.TASKS.firstOrNull { it.key == k }?.label ?: k }.mapNotNull { k -> Recs.TASKS.firstOrNull { it.key == k } }) {
                    val recs = set.recs.filter { it.task == t.key }
                    // A function the built-in set names no model for (Scientific work, 5.8.126) keeps its row and says so.
                    if (recs.isEmpty() && t.key !in Recs.NO_BUILT_IN) continue
                    val chapter = RecChapters.of(t.key, recs.any { it.tested })
                    if (chapter != chapterSaid) {
                        chapterSaid = chapter
                        HorizontalDivider(Modifier.padding(top = 10.dp, bottom = 4.dp), thickness = 2.dp)
                        Text(chapter, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    } else HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    Text(
                        t.label + (if (t.kept) " · kept loaded" else ""), style = MaterialTheme.typography.titleSmall,
                        color = if (t.key in focus) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                    if (recs.isEmpty()) Text("No pick yet. ✦ Update with the Tiiny's AI looks for one in the Store; you accept it or not.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    for (r in recs) {
                        val have = shop?.installed?.contains(r.id) == true
                        val loading = shop?.downloading?.contains(r.id) == true
                        // Tap a pick: why that one (as 👍 beside a model on the Models page).
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).clickable { whyId = r.id }) {
                                Text((if (r.tested) "🏆 " else "") + (shop?.nameOf(r.id) ?: r.id.substringAfterLast('/')), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    // The NPU share comes from the Store; a reason that already names it would show it twice.
                                    run {
                                        val npu = shop?.storeModel(r.id)?.npuUsage
                                        val why = if (npu != null) r.why.replace(Regex("""[,;·]?\s*\d+\s*% NPU"""), "").trim() else r.why
                                        why + (shop?.sizeOf(r.id)?.let { " · $it" } ?: "") + (npu?.let { " · ${Math.round(it)}% NPU" } ?: "")
                                    },
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                // 5.8.164: what the Truth test found for this pick, where it has a result that still counts.
                                truth[r.id]?.let { Text(TruthMath.warning(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            }
                            when {
                                have -> Text("✓", color = MaterialTheme.colorScheme.primary)
                                loading -> Text("…")
                                shop?.storeModel(r.id) != null -> TextButton(onClick = { ask = listOf(r.id) }, modifier = Modifier.hint("Download")) { Text("⇓") }
                                else -> Text("—", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                val reviewers = remember(models, set) { Recs.reviewers(models) }
                Explain("Update with the Tiiny's AI: " + (if (reviewers.isEmpty()) "needs a chat model on the Tiiny."
                        else reviewers.joinToString(", ") { it.name } + (if (reviewers.size == 1) " reads" else " read, one after the other,") +
                            " the Store's list where something is new. " + (if (reviewers.size == 1) "Its changes are" else "A change two of them agree on is") +
                            " proposed here when it names its evidence; you accept it or keep the pick. In the background, or 🌙 tonight on the NAS."),
                    modifier = Modifier.padding(top = 6.dp))
                // One row that wraps (5.8.114): beside each other while they fit, below each other when they do not. A to Z by their words.
                androidx.compose.foundation.layout.FlowRow(verticalArrangement = Arrangement.Center, horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
                    var resetAsk by remember { mutableStateOf(false) }
                    if (!Recs.isBuiltIn(set) || set.approved) TextButton(onClick = { resetAsk = true }, enabled = busy == null, modifier = Modifier.whyOff(off((busy != null) to WhyOff.WORKING))) { BtnLabel("Built-in set", symbol = SIGN_REFRESH, note = "Back to the recommendations the app came with; asks first") }
                    if (resetAsk) ConfirmDelete(
                        "Back to the built-in recommendations?", "The reviewed set (and why each model was picked) goes for good; the built-in one comes back.",
                        onDelete = { resetAsk = false; Recs.reset(ctx) }, onCancel = { resetAsk = false }, deleteText = "Back to built-in",
                    )
                    if (missing.isNotEmpty()) OutlinedButton(onClick = { ask = missing }) { BtnLabel("Download missing (${missing.size})", symbol = "⇓", tag = "${missing.size}", note = "Download the recommended models you don't have yet; asks first") }
                    // The review on the NAS in the night shift: the phone needn't stay on (an update stopped it once).
                    TonightButton(
                        enabled = busy == null && reviewer != null && shop?.store != null,
                        whyNot = off((busy != null) to WhyOff.WORKING, (reviewer == null) to "No chat model to review with.", (shop?.store == null) to "The Store isn't loaded yet."),
                        onClick = { st.reviewRecommendationsTonight(shop?.store.orEmpty(), models) },
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            enabled = busy == null && reviewer != null && shop?.store != null, modifier = Modifier.whyOff(off((busy != null) to WhyOff.WORKING, (reviewer == null) to "No chat model to review with.", (shop?.store == null) to "The Store isn't loaded yet.")),
                            onClick = { st.reviewRecommendations(shop?.store.orEmpty(), models) },
                        ) { BtnLabel("Update with the Tiiny's AI", symbol = "✦", note = "Chat models on the Tiiny review the Store's list in turn and propose changes for you to accept; this takes a while") }
                        var prompt by remember { mutableStateOf(false) }
                        IconButton(onClick = { prompt = true }, modifier = Modifier.hint("What the Tiiny's AI is asked")) {
                            Icon(androidx.compose.material.icons.Icons.Filled.Info, contentDescription = "What the Tiiny's AI is asked", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (prompt) RecsPromptInfo(st) { prompt = false }
                    }
                    busy?.let {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(Space.gap))
                            StopAsking(
                                "the review", "The recommendations stay as they are; models unloaded for it are loaded back.",
                                onStop = { st.stopReview() },
                            )
                        }
                    }
                }
                busy?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                result?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                // The review on the NAS: waiting (the queued message), running (its step, read every 5 s), or done.
                val note by Recs.nasNote.collectAsState()
                val queue by st.nasQueue.collectAsState()
                val job = queue.firstOrNull { NightShift.isRecs(it.title) }
                if (note != null || job != null) LaunchedEffect(job?.id) { while (true) { st.refreshQueue(); kotlinx.coroutines.delay(5000) } }
                when {
                    job?.status == "running" -> SignText("🌙 On the NAS now: ${job.progress.ifBlank { "starting" }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    job?.status == "failed" -> Text("The review on the NAS failed: ${job.summary.take(160)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    else -> note?.let { SignText(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                }
            }
        Spacer(Modifier.size(Space.section))
       }
      }
    }
}

/** ⓘ beside "Update with the Tiiny's AI": the review's instruction and question, word for word. */
@Composable
private fun RecsPromptInfo(st: StudioViewModel, onClose: () -> Unit) {
    val measured = remember {
        Measured.summary(st.tests.speedHistory.value, st.tests.qualityHistory.value, st.chatSpeeds.value)
    }
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.96f).widthIn(max = 720.dp),
        title = { ClosableTitle(onClose) { Text("What the Tiiny's AI is asked") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                Text("Its instruction", style = MaterialTheme.typography.titleSmall)
                PromptBox(Recs.SYSTEM)
                Text("Its question", style = MaterialTheme.typography.titleSmall)
                PromptBox(Recs.userPrompt("Store (asked in 4 rounds: chat and text, images, voice and reading, music · 3D · video · search; each round gets its tasks and only the models of those kinds, one line each: id · type · size · NPU share · download size · context · abilities · date · description)", measured, budget = "NPU budget: <what the kept-loaded picks take together, and how much is left for a main model with 1 point to spare>"))
                Text("Then, from the web", style = MaterialTheme.typography.titleSmall)
                PromptBox(Recs.RESEARCH_HEAD + "\n<per model: the results entered as data and the benchmark table rows (with numbers) of its Hugging Face model card, or of the card of the model it was made from; if none, sentences naming it with a benchmark and a number from benchmark sites only (Artificial Analysis, LMArena, LiveBench…); else \"no benchmark numbers found\".>")
                PromptBox(Recs.COMPARE_HEAD + "\n<per task, one search for its first two benchmarks and its three likeliest candidates, e.g. \"OmniDocBench OCRBench GLM-OCR Unlimited-OCR PP-OCRv6-Medium\"; from leaderboards and papers only, the sentences that name a candidate and hold a number>")
                Explain("Before each round the app (or the NAS, at night) looks up its candidates on the web: the current picks, the " +
                        "models measured here, then the newest, up to 14 chat models and 8 of each other kind. Per task it searches for " +
                        "leaderboards and papers that compare several of them. The model thinks it over and looks things up itself where " +
                        "it decides a pick (searches, pages, model cards; up to ${Recs.LOOKUPS} per round, follow-ups included). " +
                        "It answers in JSON; the app keeps only models that are in the Store and tasks it knows, two per task at most. " +
                        "Your own measurements outrank the web wherever a model was measured; quality comes first, speed second, and " +
                        "the NPU share counts mainly for what runs side by side (the helper beside a main model).")
            }
        },
        confirmButton = {},
    )
}



/**
 * 👍 beside a model: why this one. For each task it's recommended for: the reason given and by whom, what was measured
 * on this Tiiny (quality per set of tasks, speeds), how it fits (NPU share, size, load time), and the other pick for
 * the task with its numbers, so the choice can be checked rather than taken on trust.
 */
@Composable
internal fun RecWhyDialog(st: StudioViewModel, id: String, models: List<ModelInfo>, onClose: () -> Unit, onAll: (() -> Unit)? = null) {
    val set by Recs.set.collectAsState()
    // On the Tiiny, or only in the Store (a pick not downloaded yet): its facts from whichever has it.
    val m = models.firstOrNull { it.id == id }
    val shop = LocalModelShop.current
    val store = shop?.storeModel(id)
    val quality by st.tests.qualityHistory.collectAsState()
    val speed by st.tests.speedHistory.collectAsState()
    // The Truth results that still count (not one of an older version of a model): the same the picks are reckoned from.
    val truthNow = remember(quality, models) { st.tests.truthLatest(models) }
    val mine = set.recs.filter { it.id == id }
    fun short(id: String) = id.substringAfterLast('/')
    fun nameOf(id: String) = models.firstOrNull { it.id == id }?.name ?: short(id)
    fun keyOf(id: String) = models.firstOrNull { it.id == id }?.testKey ?: short(id)
    /** What was measured for a model: quality per set (latest), speeds (medians). */
    fun measured(id: String): List<String> {
        val key = keyOf(id)
        // (The Science and Truth tests' results have lines of their own, below: right of counted, no grade.)
        val q = quality.filter { it.model == key && !it.average.isNaN() && !QualityMath.isApart(it.set) }.groupBy { it.set }.mapNotNull { (setId, l) ->
            val r = l.maxBy { it.at }
            val name = when (setId) { QualityMath.REFERENCE -> "Reference"; QualityMath.QUICK -> "Quick check"; else -> "Quality set" }
            "$name ${SpeedMath.f(r.average)} of 10 (" + (if (r.judge == CHECKED_BY) "checked by the app" else if (r.judge == key) "graded by itself" else "graded by ${r.judge}") + ")"
        }
        val writes = speed.flatMap { r -> listOfNotNull(r.bigRate.takeIf { r.big == key && !it.isNaN() }, r.smallRate.takeIf { r.small == key && !it.isNaN() }) }
        val code = speed.filter { it.big == key && !it.bigCodeRate.isNaN() }.map { it.bigCodeRate }
        val job = speed.flatMap { r -> listOfNotNull(r.smallJob.takeIf { r.small == key && !it.isNaN() }, r.bigJob.takeIf { r.big == key && !it.isNaN() }) }
        return q + listOfNotNull(
            ScienceMath.rows(quality.filter { it.model == key }).firstOrNull()?.let { "Science test: ${ScienceMath.rightSaid(it)}" },
            // 5.8.164: the Truth test's newest result that still counts.
            truthNow[key]?.let { TruthMath.warning(TruthMath.row(it)).removePrefix("⚖ ") },
            writes.takeIf { it.isNotEmpty() }?.let { "writes ${SpeedMath.f(SpeedMath.median(it))} tok/s" },
            code.takeIf { it.isNotEmpty() }?.let { "code ${SpeedMath.f(SpeedMath.median(it))} tok/s" },
            job.takeIf { it.isNotEmpty() }?.let { "helper job ${SpeedMath.f(job.average())} s" },
        )
    }
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        // The broad form too (5.8.116), so it matches the list it opens from.
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.96f).widthIn(max = 720.dp),
        title = { ClosableTitle(onClose) { Text("👍 " + (m?.name ?: shop?.nameOf(id) ?: short(id))) } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.section)) {
                for (r in mine) {
                    val task = Recs.TASKS.firstOrNull { it.key == r.task } ?: continue
                    val picks = set.recs.filter { it.task == r.task }
                    // Chat and code: the first pick for quality, the second the faster one (as the review is told).
                    val i = picks.indexOf(r)
                    // Only for a reviewed set (5.8.113): the built-in set of 25 Dec orders its picks by this Tiiny's figures, and its
                    // second chat pick isn't the faster one; a pick the tests put first says so itself.
                    val role = if (task.key in setOf("chat", "chatfast") && picks.size > 1 && !Recs.isBuiltIn(set) && picks.none { it.tested }) (if (i == 0) " (best quality)" else " (faster, slight quality cost)") else ""
                    Text(task.label + (if (picks.size > 1) " · pick ${i + 1} of ${picks.size}$role" else ""), style = MaterialTheme.typography.titleSmall)
                    Text("What it's for: ${task.what}." + if (task.kept) " Kept loaded in the background beside the main models, so a small NPU share counts most, then quality and speed; a useless one is skipped however small, and one needing 1–2% more wins if clearly better or faster." else if (task.key in setOf("chat", "chatfast")) " Quality first, speed a close second: of two of comparable quality, the faster one is the second pick." else " Normal use, one model at a time: quality counts most, then speed.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        "Why: \"${r.why}\" — " + if (r.tested) "this Tiiny's own tests." else if (Recs.isBuiltIn(set)) "${set.by}, ${set.asOf}." else "${set.by}'s review, ${set.asOf}.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    // The other pick(s) for the same task, with their numbers, to compare.
                    for (o in picks.filter { it.id != id }) {
                        Text(
                            "Also picked: ${nameOf(o.id)} (\"${o.why}\")" + measured(o.id).takeIf { it.isNotEmpty() }?.joinToString("; ", prefix = ": ").orEmpty() + ".",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                HorizontalDivider()
                val here = measured(id)
                Text(
                    "Measured on your Tiiny: " + if (here.isEmpty()) "nothing yet (the speed and quality tests on the Tests page measure it)." else here.joinToString("; ") + ".",
                    style = MaterialTheme.typography.bodyMedium,
                )
                // The benchmark numbers found in the last review that looked it up (model card, its original's, benchmark sites).
                val ctx = androidx.compose.ui.platform.LocalContext.current
                val web = remember(id, set) { Recs.findingsOf(ctx, id) }
                if (web != null) {
                    Text("What the web said (review of ${set.asOf})", style = MaterialTheme.typography.titleSmall)
                    Text(web, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    "How it fits: " + listOfNotNull(
                        (m?.npuUsage ?: store?.npuUsage)?.let { "${Math.round(it)}% of the NPU" },
                        (m?.sizeBytes?.takeIf { it > 0 } ?: store?.sizeBytes?.takeIf { it > 0 })?.let { "%.1f GB".format(java.util.Locale.ROOT, it / 1e9) },
                        m?.loadsIn?.let { "loads in about $it s" },
                        (m?.versionLabel ?: store?.versionLabel)?.ifBlank { null }?.let { "version $it" },
                    ).joinToString(" · ") + "." + if (m == null) " Not on your Tiiny yet (⇓ in the list downloads it)." else "",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                onAll?.let { TextButton(onClick = it) { BtnLabel("All recommended models", symbol = "👍", note = "The whole list of recommendations, and why each was picked") } }
            }
        },
        confirmButton = {},
    )
}
