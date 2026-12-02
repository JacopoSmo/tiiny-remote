@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.tiinyremote

import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.filled.Info
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.DropdownMenuItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import android.content.Context
import java.util.Locale

/*
 * The Test page (sidebar, between Automate and Translate): the speed test (with the fast helper model it's about),
 * the quality test, and the NPU faults seen per pair of models. Tests run on the NAS agent when it's set up (so the phone can
 * sleep), else on the phone.
 */

@Composable
internal fun TestScreen(s: UiState, vm: MainViewModel, st: StudioViewModel) {
    val cur = s.settings
    var helper by remember(cur.helperModel) { mutableStateOf(cur.helperModel) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // The speed test is about the helper beside the main model: the helper is chosen here, under the test's heading.
        Text("Speed test", style = MaterialTheme.typography.titleMedium)
        Text("Fast helper model", style = MaterialTheme.typography.bodyLarge)
        // Chat models without the prompt enhancers (they rewrite image prompts; a test of them says nothing).
        val chatModels = s.models.filter { it.isChat && !it.isPromptEnhancer }
        // 👍 the recommended helpers (Settings → Display → Recommended models), a missing one offered below.
        val helperRecs = if (s.settings.showRecs) Recs.forTasks(listOf("helper")) else emptyList()
        // And those the speed tests found about as quick at a helper's job.
        val speedRecords by st.tests.speedHistory.collectAsState()
        val measuredOk = remember(speedRecords, chatModels, helperRecs) {
            if (s.settings.showRecs) st.tests.measuredHelpers(chatModels, helperRecs.map { it.id }.toSet()) else emptySet()
        }
        val helperM = chatModels.firstOrNull { it.id == helper }
        Row(verticalAlignment = Alignment.CenterVertically) {
          Box(Modifier.weight(1f)) {
        SettingDropdown(
            "Helper",
            // ● = loaded now, as in the chat's model menu; mixture-of-experts models carry their tag.
            listOf("" to "None (the chat model does everything)") + chatModels.map { m ->
                // No-break spaces: the ● stays in front of its name, even when a long name wraps.
                m.id to (if (m.running) "●\u00A0" else "") + m.name + (if (m.isMoE) "\u00A0\u00A0" + tag("MoE") else "") +
                    (if (helperRecs.any { it.id == m.id } || m.id in measuredOk) "\u00A0\u00A0👍" else "")
            },
            helper,
        ) {
            // Saved at once (no Save needed), like the display settings.
            helper = it
            vm.setDisplay(cur.copy(helperModel = it))
        }
          }
          // Load (▶) or unload (■) the chosen helper right here, as on the Models page; a swap is asked as there.
          if (helperM != null) Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
              when {
                  helperM.id in s.working || helperM.status == "loading" -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                  helperM.running -> IconButton(onClick = { vm.unload(helperM) }) { SignText("■", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                  else -> IconButton(onClick = { vm.load(helperM) }) {
                      Icon(Icons.Filled.PlayArrow, contentDescription = "Load ${helperM.name}", tint = MaterialTheme.colorScheme.primary)
                  }
              }
          }
        }
        helperRecs.firstOrNull { r -> chatModels.none { it.id == r.id } && helperRecs.none { h -> chatModels.any { it.id == h.id } } }?.let { r ->
            var ask by remember { mutableStateOf(false) }
            val shop = LocalModelShop.current
            LaunchedEffect(Unit) { if (shop?.store == null) shop?.loadStore() }
            TextButton(onClick = { ask = true }, enabled = shop?.downloading?.contains(r.id) != true) {
                Text("👍 " + (shop?.nameOf(r.id) ?: r.id) + " · " + r.why + (shop?.sizeOf(r.id)?.let { " · $it" } ?: "") + "  ⤓")
            }
            if (ask) DownloadAsk(listOf(r.id), "👍 " + r.why) { ask = false }
        }
        // The same model as main and helper would throw away each other's place in its memory (one chat at a time per
        // model): the app never uses a helper on its own chat model, and says so here.
        if (helper.isNotBlank() && helper == st.pick("chat")) Text(
            "This is also your chat model. A helper only helps beside a different one: with this model in the chat, it does everything itself.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        SignText(
            "A small chat model loaded beside your main one. It names chats, suggests follow-ups, condenses long chats and files, and runs Improve prompt, lyrics and tags. " +
                "It condenses web pages only if the speed test found it at least 25% faster ($SIGN_INFO). ▶ beside the menu loads it, ■ unloads it; the chat's options switch it on or off (⚡). Off or not loaded, the chat model does all this.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Auto thinking asks the helper", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "With Thinking on Auto, the helper picks Low, Medium or High per question. Off: the app decides from the question's length and words. A d3 decision model, when loaded (Settings → Always ready → Decision model), decides instead: in the decision test it was right more often and faster.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = cur.autoAsksHelper, onCheckedChange = { vm.setDisplay(cur.copy(autoAsksHelper = it)) })
        }
        // Helper or a d3 decision model for this? Only offered with a d3 model on the Tiiny (Store: vllm-sr/d3-lite).
        val d3 = s.models.filter { it.isDecider }.minByOrNull { it.npuUsage ?: 100.0 }
        val helperModel = chatModels.firstOrNull { it.id == helper }
        val decision by st.tests.decision.collectAsState()
        if (d3 != null && helperModel != null) {
            OutlinedButton(onClick = { st.tests.decisionTest(helperModel, d3) }, enabled = decision?.startsWith("Testing") != true, modifier = Modifier.fillMaxWidth()) {
                Text("🔀 Decision test: ${helperModel.name} or ${d3.name}?", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            decision?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        // Easy questions to the helper: d3 rates the question; an easy one gets the faster helper's answer.
        if (d3 != null && helperModel != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("🔀 Easy questions to the helper", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "With Thinking on Auto and ${d3.name} and ${helperModel.name} loaded, a question d3 rates easy (a greeting, a quick fact) " +
                        "is answered by the helper, which writes faster. Only in chats up to about two pages, with nothing attached and no web " +
                        "search; the chat keeps its model. The decision test shows which questions would go there.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = cur.easyToHelper, onCheckedChange = { vm.setDisplay(cur.copy(easyToHelper = it)) })
        }
        val speed by st.tests.speed.collectAsState()
        val small = chatModels.firstOrNull { it.id == helper && it.running }
        val big = chatModels.firstOrNull { it.running && it.id == st.pick("chat") && it.id != helper }
            ?: chatModels.firstOrNull { it.running && it.id != helper }
        var speedInfo by remember { mutableStateOf(false) }
        var history by remember { mutableStateOf(false) }
        // Several pairs at once: up to 3 helpers × up to 9 main models, each pair loaded and tested in turn.
        val byName = chatModels.sortedBy { it.name.lowercase() }
        var testHelpers by remember { mutableStateOf(st.tests.speedSet("helpers").filter { id -> chatModels.any { it.id == id } }) }
        var testMains by remember { mutableStateOf(st.tests.speedSet("mains").filter { id -> chatModels.any { it.id == id } }) }
        val pairs = testMains.sumOf { m -> testHelpers.count { it != m } }
        val batch = testHelpers.isNotEmpty() && testMains.isNotEmpty()
        val testing = speed?.startsWith("Testing") == true
        val ctx = LocalContext.current
        // On the NAS when it's set up (the phone can sleep meanwhile); 🌙 Tonight with the night shift on.
        val nas = remember(cur) { NightShift.ready(ctx) }
        // ✓ / ?: has this model been speed-tested in this role (as helper, as main model)?
        val speedLog by st.tests.speedHistory.collectAsState()
        val testedHelpers = remember(speedLog) { speedLog.map { it.small }.toSet() }
        val testedMains = remember(speedLog) { speedLog.map { it.big }.toSet() }
        fun mainList() = testMains.mapNotNull { id -> chatModels.firstOrNull { it.id == id } }
        fun helperList() = testHelpers.mapNotNull { id -> chatModels.firstOrNull { it.id == id } }
        fun pairList() = mainList().flatMap { m -> helperList().filter { it.id != m.id }.map { m to it } }
        Box {
            var pick by remember { mutableStateOf(false) }
            // A test on the NAS leaves the phone free: the next one can be chosen meanwhile (for 🌙 Tonight).
            OutlinedButton(onClick = { pick = true }, modifier = Modifier.fillMaxWidth(), enabled = !testing || nas) {
                Text(
                    "Models: " + (if (!batch) "the loaded pair" else
                        "${testHelpers.size} helper${if (testHelpers.size > 1) "s" else ""} × ${testMains.size} main · $pairs pair${if (pairs != 1) "s" else ""}") + "  ▾",
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            ScaledDropdownMenu(expanded = pick, onDismissRequest = { pick = false }) {
                DropdownMenuItem(
                    text = { Text("Only the loaded pair · clear the lists") },
                    onClick = { testHelpers = emptyList(); testMains = emptyList(); st.tests.setSpeedSet("helpers", testHelpers); st.tests.setSpeedSet("mains", testMains); pick = false },
                )
                // Two lists of checkboxes: (title, the chosen and the recommended, how many at most, save).
                // 👍: recommended as helper, or as chat model (Settings → Display → Recommended models).
                val recHelpers = if (s.settings.showRecs) Recs.forTasks(listOf("helper")).map { it.id }.toSet() + measuredOk else emptySet()
                val recMains = if (s.settings.showRecs) Recs.forTasks(Recs.tasksFor("chat")).map { it.id }.toSet() else emptySet()
                for ((title, lists, most, put) in listOf(
                    Quad("Helpers (up to 3)", testHelpers to recHelpers, 3) { l: List<String> -> testHelpers = l; st.tests.setSpeedSet("helpers", l) },
                    Quad("Main models (up to 9)", testMains to recMains, 9) { l: List<String> -> testMains = l; st.tests.setSpeedSet("mains", l) },
                )) {
                    val (chosen, recd) = lists
                    val tested = if (most == 3) testedHelpers else testedMains
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }, onClick = {}, enabled = false)
                    for (m in byName) {
                        val on = m.id in chosen
                        // A chosen helper stays choosable as a main model, greyed: it's tested with the other helpers only.
                        val alsoHelper = most == 9 && m.id in testHelpers
                        DropdownMenuItem(
                            text = {
                                MarkedModel(
                                    m.testKey in tested, on, m.name + (if (m.id in recd) "\u00A0\u00A0👍" else ""),
                                    if (alsoHelper) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f) else Color.Unspecified,
                                )
                            },
                            enabled = on || chosen.size < most,
                            onClick = { put(if (on) chosen - m.id else chosen + m.id) },
                        )
                    }
                }
            }
        }
        SettingDropdown(
            "Test runs",
            listOf(1, 3, 4, 5).map { n -> n.toString() to if (n == 1) "1 (quick, no statistics)" else "$n, averaged" },
            cur.speedRuns.toString(),
        ) { vm.setDisplay(cur.copy(speedRuns = it.toInt())) }
        if (history) SpeedHistoryDialog(st) { history = false }
        Row(verticalAlignment = Alignment.CenterVertically) {
            // The red Stop asks: after this step, or now.
            if (testing) {
                val stopping by st.tests.speedStopping.collectAsState()
                StopAsking(
                    "the speed test",
                    "After this step: the current measurement ends first (it isn't saved). Now: breaks off at once. " +
                        "Finished pairs stay in 📊 Statistics; models loaded before are loaded back.",
                    onStop = { st.tests.stopSpeedTest(now = true) },
                    modifier = Modifier.weight(1f),
                    text = if (stopping) "Stopping after this step…" else "Stop the speed test",
                    stopText = "Stop now",
                    extra = if (stopping) null else ("After this step" to { st.tests.stopSpeedTest(now = false) }),
                )
            }
            else if (batch) OutlinedButton(
                onClick = { if (nas) st.tests.speedOnNas(pairList(), cur.speedRuns, night = false) else st.tests.speedTestAll(mainList(), helperList(), cur.speedRuns) },
                enabled = pairs > 0 && !testing,
                modifier = Modifier.weight(1f),
            ) { Text("Speed tests: $pairs pair${if (pairs != 1) "s" else ""}, one after the other") }
            else OutlinedButton(
                onClick = {
                    if (big != null && small != null) {
                        if (nas) st.tests.speedOnNas(listOf(big to small), cur.speedRuns, night = false) else st.tests.speedTest(big, small, cur.speedRuns)
                    }
                },
                enabled = big != null && small != null && !testing,
                modifier = Modifier.weight(1f),
            ) { Text("Speed test: one at a time or both at once?") }
            // As in the quality test: start, 📊 Statistics, ⓘ.
            TextButton(onClick = { history = true }) { BtnLabel("Statistics", symbol = "📊") }
            IconButton(onClick = { speedInfo = true }) {
                Icon(Icons.Filled.Info, contentDescription = "Which models to use, and why", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (speedInfo) ModelChoiceInfo { speedInfo = false }
        // 🌙 Tonight: the same test in the night shift's queue on the NAS.
        TonightButton(
            onClick = {
                val l = if (batch) pairList() else listOfNotNull(if (big != null && small != null) big to small else null)
                st.tests.speedOnNas(l, cur.speedRuns, night = true)
            },
            enabled = if (batch) pairs > 0 else big != null && small != null,
        )
        Text(
            when {
                batch && pairs == 0 -> "Choose at least one helper and one other main model."
                batch -> (if (nas) "On the NAS: " else "") + "Tests $pairs pair${if (pairs != 1) "s" else ""} one after the other, ${if (cur.speedRuns == 1) "once" else "${cur.speedRuns} times"} each: " +
                    "only that pair is loaded for its test, your models are loaded back at the end. " +
                    "About ${Tools.fmtDuration(pairs * (cur.speedRuns * 3L + 2) * 60)}; it keeps going in the background. Each pair goes to 📊 Statistics."
                helper.isBlank() -> "Choose a helper first."
                small == null -> "Load the helper and your chat model to run the speed test."
                big == null -> "Load your chat model too to run the speed test."
                else -> (if (nas) "On the NAS: " else "") + "Tests ${big.name} and ${small.name}, alone and at the same time, " +
                    (if (cur.speedRuns == 1) "once (about 2 minutes). Results vary from run to run: 3–5 runs give a steadier average."
                    else "${cur.speedRuns} times with short pauses between, and averages the results (about ${cur.speedRuns * 2} minutes).")
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        speed?.let { SignText(it, style = MaterialTheme.typography.bodyMedium); if (QUEUED in it) { NasJobState(st, "speed"); QueueLink() } }
        // The pairs that didn't finish: again on their own, now or tonight.
        val failedPairs by st.tests.speedFailed.collectAsState()
        val again = failedPairs.mapNotNull { f ->
            val b = chatModels.firstOrNull { it.id == f.bigId }
            val h = chatModels.firstOrNull { it.id == f.smallId }
            if (b != null && h != null) b to h else null
        }
        if (failedPairs.isNotEmpty() && !testing) {
            Text(
                "Didn't finish: " + failedPairs.joinToString(", ") { "${it.bigName} + ${it.smallName}" } +
                    if (again.size < failedPairs.size) " (some of these models aren't on the Tiiny any more)" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = {
                    if (nas) st.tests.speedOnNas(again, cur.speedRuns, night = false)
                    else if (again.size == 1) st.tests.speedTest(again[0].first, again[0].second, cur.speedRuns)
                    else st.tests.speedTestPairs(again, cur.speedRuns)
                }, enabled = again.isNotEmpty()) { BtnLabel("Test only these again", symbol = SIGN_REFRESH) }
                TonightButton(onClick = { st.tests.speedOnNas(again, cur.speedRuns, night = true) }, enabled = again.isNotEmpty())
                ClearX(true, onClear = { st.tests.forgetSpeedFailed() }, what = "forget them")
            }
        }

        HorizontalDivider(Modifier.padding(vertical = 6.dp))
        QualitySection(s, st)
        HorizontalDivider(Modifier.padding(vertical = 6.dp))
        FaultSection()
    }
}

/** The ⓘ beside the speed test: dense vs. mixture-of-experts models, and which to use for what. */
@Composable
internal fun ModelChoiceInfo(onClose: () -> Unit) {
    ScaledAlertDialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.92f).widthIn(max = 640.dp),
        title = { ClosableTitle(onClose) { Text("Which model for what?") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Two kinds of chat models", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Dense, like Qwen3.8-27B: uses all its 27 billion parameters for every word. Usually more careful on " +
                        "hard reasoning, but on the Tiiny it writes only about 10 tokens (word pieces) per second.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "Mixture of experts (MoE), like the 35B-A3B models or gpt-oss-20b: holds 20–35 billion parameters " +
                        "but uses only about 3–4 billion per word (\"A3B\" = 3 billion active). It knows about as much, " +
                        "writes 2–2.5× faster (about 23 tokens per second on your Tiiny), but can be less thorough on long, " +
                        "tricky reasoning. Marked \"MoE\" in Models, with a filter of its own.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text("How to use them", style = MaterialTheme.typography.titleMedium)
                Text(
                    "• Everyday chat, web search, summaries, quick drafts: an A3B model.\n" +
                        "• Hard problems, careful writing, analysis you want double-checked: the dense 27B.\n" +
                        "• Helper: a small model that answers without thinking first, like Qwen3-4B-Instruct (25% NPU). It " +
                        "names chats and condenses long ones in about 20 s. gpt-oss-20b writes faster but thinks first, so " +
                        "a helper job takes it about twice as long. It also condenses web pages, but only when it's clearly " +
                        "faster than the chat model (see below).\n" +
                        "• Both fit beside any main model: 27B + Qwen3-4B about 77%, an A3B + Qwen3-4B about 74% of the NPU.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text("What the speed test measures", style = MaterialTheme.typography.titleMedium)
                Text(
                    "1. How fast each model writes alone. This decides who reads web pages. It barely changes " +
                        "between runs (a few percent), and the speeds are remembered.\n\n" +
                        "2. How much sooner two jobs finish when both models work at the same time instead of one after " +
                        "the other. It varies a lot between runs (the same pair measured 7% and 18%). It shows that the " +
                        "helper can name a chat and suggest follow-ups beside the chat model at no cost: so far every pair " +
                        "came out faster together. From 10% the test calls it \"worth it\". " +
                        "The same model twice brings nothing: the Tiiny takes a model's requests in turn.\n\n" +
                        "3. How fast the main model writes code. The Tiiny's speculative decoding (a small draft model " +
                        "guesses ahead, the model checks the guesses) gets about 6 tokens accepted per round for code against " +
                        "2 to 3 for prose (Tiiny support), so a 27B Turbo can write code much faster than it chats: the speed " +
                        "for Code.\n\n" +
                        "4. The model's own figures, where the Tiiny sends them: its writing speed alone, without the wait " +
                        "for the first word. From them: First word (how long a 300-token answer waits before it starts: " +
                        "reading the prompt, the Tiiny's start) and Draft gain (code against prose: how much the draft's " +
                        "guesses pay off). They come from the tests already run; a pair tested before they were kept shows " +
                        "— until tested again.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text("Web pages: the 25% rule", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Before answering, the helper shortens each web page it found to the parts that matter, and the " +
                        "chat model reads only those. It does this only when the helper writes at least 25% faster than " +
                        "the chat model, for example gpt-oss-20b beside the 27B (more than twice as fast). Beside an A3B " +
                        "model (as fast as gpt-oss) the chat model reads the pages itself.\n\n" +
                        "Drawbacks of condensing:\n" +
                        "• Details can get lost: exact numbers, dates, names, quotes or a side remark the helper didn't " +
                        "think important. The answer can then only be as good as the summary.\n" +
                        "• Mistakes add up: the smaller helper can misread a page, and the chat model can't notice, " +
                        "because it never sees the original.\n" +
                        "• An extra step: the helper has to read the whole page first. That only pays off when it's " +
                        "clearly faster, hence the strict 25%.\n" +
                        "When details matter, use the chat model alone (helper None) or pair the helper with an A3B model.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text("Test runs", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Run the test once for each chat model you pair with the helper. With 3–5 runs the results are " +
                        "averaged, the spread is shown, and the rules apply to the average, so one lucky or unlucky run " +
                        "doesn't decide. Clear outliers (far from the others, e.g. a hiccup on the Tiiny) are left out: " +
                        "1 of 3 or 4 runs, up to 2 of 5, so at least 3 always count. A short pause comes before every " +
                        "measurement. History keeps every test, to compare pairs and models over time.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text("What it sends, word for word", style = MaterialTheme.typography.titleMedium)
                Text("Writing speed: each model alone, then both at once, is asked", style = MaterialTheme.typography.titleSmall)
                PromptBox(SpeedTexts.STORY)
                Text("Writing code: the main model alone (speculative decoding guesses code better than prose, so it's often faster)", style = MaterialTheme.typography.titleSmall)
                PromptBox(SpeedTexts.CODE)
                Text("Helper job: both models condense the same chat, as the app asks", style = MaterialTheme.typography.titleSmall)
                PromptBox(CONDENSE_SYSTEM + "\n\n" + SpeedTexts.JOB_TEXT)
                Text("Repeated start: the chat above four times as a long reference (about 10,000 tokens), asked twice, then a new question", style = MaterialTheme.typography.titleSmall)
                PromptBox(SpeedTexts.PREFIX_Q1 + "\n" + SpeedTexts.PREFIX_Q2)
                Text(
                    "Staying useful: these texts measure the Tiiny, not how clever a model is, so they don't wear out like quality " +
                        "tasks do. They're changed only if what you use the app for changes, e.g. much longer chats.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {},
    )
}

/** Four values in one, for a list of rows. */
internal data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

/** The quality test: which models, who grades, start or stop, the latest result and 📊 Quality statistics. */
@Composable
internal fun QualitySection(s: UiState, st: StudioViewModel) {
    val t = st.tests
    val chatModels = s.models.filter { it.isChat && !it.isPromptEnhancer }.sortedBy { it.name.lowercase() }
    val quality by t.quality.collectAsState()
    var chosen by remember { mutableStateOf(t.qualitySet().filter { id -> chatModels.any { it.id == id } }) }
    var results by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    val testing = quality?.startsWith("Testing") == true
    val history0 by t.qualityHistory.collectAsState()
    var graderTick by remember { mutableStateOf(0) }
    val ctx = LocalContext.current
    val nas = remember(s.settings) { NightShift.ready(ctx) }
    val tonight = remember(s.settings) { NightShift.tonight(ctx, s.settings) }
    val recMains = if (s.settings.showRecs) Recs.forTasks(Recs.tasksFor("chat")).map { it.id }.toSet() else emptySet()
    val freshSets by t.freshSets.collectAsState()
    var setId by remember(freshSets) { mutableStateOf(t.chosenTaskSet().id) }
    val set = t.taskSet(setId)
    // The same grader as the tests by themselves: the Reference's kept one, else the best model by quality so far.
    val judge = remember(s.models, history0, setId, graderTick) { t.graderFor(setId, s.models) }
    val history by t.qualityHistory.collectAsState()
    // ✓ / ?: has this model been graded on the chosen set of tasks?
    val gradedHere = remember(history, setId) { history.filter { it.set == setId && !it.average.isNaN() }.map { it.model }.toSet() }
    Text("Quality test", style = MaterialTheme.typography.titleMedium)
    Box {
        var pick by remember { mutableStateOf(false) }
        // A test on the NAS leaves the phone free: the next one can be chosen meanwhile (for 🌙 Tonight).
        OutlinedButton(onClick = { pick = true }, modifier = Modifier.fillMaxWidth(), enabled = !testing || nas) {
            Text(
                "Models: " + (if (chosen.isEmpty()) "choose up to 9" else "${chosen.size} chosen") + "  ▾",
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        ScaledDropdownMenu(expanded = pick, onDismissRequest = { pick = false }) {
            DropdownMenuItem(text = { Text("Clear the list") }, onClick = { chosen = emptyList(); t.setQualitySet(chosen); pick = false })
            HorizontalDivider()
            for (m in chatModels) {
                val on = m.id in chosen
                DropdownMenuItem(
                    text = {
                        MarkedModel(m.testKey in gradedHere, on, m.name + (if (m.id in recMains) "  👍" else ""))
                    },
                    enabled = on || chosen.size < 9,
                    onClick = { chosen = if (on) chosen - m.id else chosen + m.id; t.setQualitySet(chosen) },
                )
            }
        }
    }
    // Which tasks: the Reference (fixed, comparable over months) or the current Quality set the best model wrote.
    SettingDropdown(
        "Tasks",
        t.taskSets().map { it.id to (it.title + if (it.id != QualityMath.REFERENCE) " · by ${it.by}" else "") },
        setId,
    ) { setId = it; t.chooseTaskSet(it) }
    // The Reference keeps its grader, so its results compare over months; it can be changed here.
    if (setId == QualityMath.REFERENCE && judge != null) {
        val graders = remember(s.models) { t.testable(s.models) }
        SettingDropdown("Reference graded by", graders.map { it.id to it.name }, judge.id) { id ->
            graders.firstOrNull { it.id == id }?.let { t.setReferenceGrader(it); graderTick++ }
        }
        Text(
            "Kept, so Reference results compare over months. Another grader: Gaps (if on) grades the Reference results again by it.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    val latestInSet = remember(history, setId) {
        history.filter { it.set == setId }.groupBy { it.model }.mapValues { (_, l) -> l.maxBy { it.at } }.values.toList()
    }
    val fresh by t.fresh.collectAsState()
    val writing = fresh?.startsWith("Writing") == true
    if (QualityMath.tooEasy(latestInSet)) Text(
        "Most models score 9 or more on these tasks: they no longer tell the models apart. A new, harder Quality set helps.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
    )
    // The Quality set is written by the best model by quality (not the fastest).
    val writer = remember(history, s.models) { t.bestModel(s.models) }
    if (writer != null) Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { t.makeFreshSet(writer, night = false) }, enabled = !writing && !testing) { BtnLabel("New Quality set", symbol = "✦") }
        TonightButton(onClick = { t.makeFreshSet(writer, night = true) }, enabled = !writing)
    }
    fresh?.let { SignText(it, style = MaterialTheme.typography.bodySmall); if (QUEUED in it) { NasJobState(st, "fresh"); QueueLink() } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (testing) StopAsking(
            "the quality test",
            "Nothing is graded yet, so nothing is kept. Models loaded before are loaded back.",
            onStop = { t.stopQualityTest(now = true) },
            modifier = Modifier.weight(1f),
            text = "Stop the quality test",
        ) else OutlinedButton(
            onClick = {
                val models = chosen.mapNotNull { id -> chatModels.firstOrNull { it.id == id } }
                if (judge != null) {
                    val judge2 = t.secondGrader(s.models, judge, models)
                    if (nas) t.qualityOnNas(models, judge, night = false, judge2 = judge2) else t.qualityTest(models, judge, judge2 = judge2)
                }
            },
            enabled = chosen.isNotEmpty() && judge != null,
            modifier = Modifier.weight(1f),
        ) { Text("Quality test: ${chosen.size} model${if (chosen.size != 1) "s" else ""}") }
        TextButton(onClick = { results = true }) { BtnLabel("Statistics", symbol = "📊") }
        IconButton(onClick = { info = true }) {
            Icon(Icons.Filled.Info, contentDescription = "What the quality test asks", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Text(
        when {
            judge == null -> "No chat model on the Tiiny to grade the answers."
            chosen.isEmpty() -> "Choose the models to compare. Each answers the same ${set.tasks.size} tasks; then ${judge.name} grades them."
            else -> (if (nas) "On the NAS: " else "") + "Each model answers the same ${set.tasks.size} tasks; then ${judge.name} grades each task's " +
                "answers side by side, without knowing who wrote which" + (if (chosen.any { it == judge.id }) {
                    val j2 = t.secondGrader(s.models, judge, chosen.mapNotNull { id -> chatModels.firstOrNull { it.id == id } })
                    j2?.let { "; its own answers by ${it.name}" } ?: ""
                } else "") + ". About ${Tools.fmtDuration((chosen.size * set.tasks.size * 60L) + set.tasks.size * 120L + chosen.size * 60L)}; " +
                "it keeps going in the background, and your models are loaded back at the end."
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (judge != null) TonightButton(
        onClick = {
            val models = chosen.mapNotNull { id -> chatModels.firstOrNull { it.id == id } }
            t.qualityOnNas(models, judge, night = true, judge2 = t.secondGrader(s.models, judge, models))
        },
        enabled = chosen.isNotEmpty(),
    )
    quality?.let { SignText(it, style = MaterialTheme.typography.bodyMedium); if (QUEUED in it) { NasJobState(st, "quality"); QueueLink() } }
    // The recent tests' missing answers and grades: asked again on their own, for the models you mark; the rest kept.
    val incomplete by t.incomplete.collectAsState()
    val nasQueue by st.nasQueue.collectAsState()
    if (!testing || nas) for (lq in incomplete) IncompleteQuality(lq, s, t, nas, tonight, t.againJob(lq.at, nasQueue))
    AutoTestSwitches(s, t, nas, tonight)
    if (results) QualityResultsDialog(st) { results = false }
    if (info) QualityTasksInfo(set) { info = false }
}

/**
 * One quality test still missing answers or grades: which, a chip per model with missing answers (all marked at first),
 * and "Ask only these again" for the marked ones (or Tonight); ✕ forgets it. Answers are independent of each other, so
 * asking some again later doesn't bias them; a task with a new answer is graded again with all its answers side by
 * side, by the same grader, so its grades stay comparable within the test.
 */
@Composable
private fun IncompleteQuality(lq: Tests.LastQuality, s: UiState, t: Tests, nas: Boolean, tonight: Boolean, queued: NasAgent.NasJob?) {
    val (answers, grades) = remember(lq) { QualityMath.missing(lq.raw, t.taskSet(lq.raw.set).tasks) }
    // Prompt enhancers aren't asked again: they rewrite prompts instead of answering them (their chips stay off).
    val (models, grader) = t.modelsOf(lq, s.models.filter { it.isChat }).let { (l, g) -> l.filter { !it.isPromptEnhancer } to g }
    val tasks = t.taskSet(lq.raw.set).tasks
    val selfGraded = remember(lq) { QualityMath.selfGraded(lq.raw, tasks) }
    val second = if (selfGraded && grader != null) t.judge2Of(lq, s.models.filter { it.isChat }, grader) else null
    val missingBy = answers.map { it.first }.distinct()
    var marked by remember(lq.at) { mutableStateOf(missingBy.filter { n -> models.any { it.testKey == n } }.toSet()) }
    // Grades only (no answer missing): the test's models as they were, for the grader to see all answers.
    val ask = if (missingBy.isEmpty()) models else models.filter { it.testKey in marked }
    val fmt = remember { java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.ENGLISH) }
    val missing = listOfNotNull(
        answers.takeIf { it.isNotEmpty() }?.let { "${it.size} answer${if (it.size != 1) "s" else ""}" },
        grades.takeIf { it.isNotEmpty() }?.let { "${it.size} grade${if (it.size != 1) "s" else ""}" },
    ).joinToString(" and ")
    Row(verticalAlignment = Alignment.Top) {
        Text(
            "The test of ${fmt.format(java.util.Date(lq.at))} (${t.taskSet(lq.raw.set).title}) " + listOfNotNull(
                missing.ifBlank { null }?.let {
                    "is missing $it; missing ones count as 1 until asked again" + if (missingBy.isNotEmpty()) ". Mark the models to ask." else "."
                },
                if (selfGraded) "${lq.raw.judgeName} graded its own answers" + (second?.let { "; ${it.name} can grade them, from the answers kept." } ?: ".") else null,
            ).joinToString(" "),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        // Forgotten, its kept answers are gone (nothing can be asked or graded again): two taps.
        ClearX(true, onClear = { t.forgetIncomplete(lq.at) }, what = "forget this test")
    }
    // Already asked again (queued or running on the NAS): said, and not offered a second time.
    if (queued != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SignText(
                (if (queued.status == "running") "Being asked again on the NAS now" else "Asked again: in the NAS queue" +
                    if (queued.whenToRun == "night") " (🌙 tonight)" else "") + ".",
                modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
            )
            QueueLink()
        }
        return
    }
    if (missingBy.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (name in missingBy) {
            val n = answers.count { it.first == name }
            FilterChip(
                selected = name in marked,
                onClick = { marked = if (name in marked) marked - name else marked + name },
                label = { Text("$name ($n)") },
                enabled = models.any { it.testKey == name },
            )
        }
    }
    // Only the grader's own answers to grade (nothing missing): by the second grader, nothing asked again.
    if (missing.isEmpty() && selfGraded) {
        if (second != null && grader != null) Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { if (nas) t.qualityOnNas(emptyList(), grader, night = false, again = lq, judge2 = second) else t.qualityTest(emptyList(), grader, lq, second) }) {
                BtnLabel("Grade them by ${second.name}", symbol = SIGN_REFRESH)
            }
            TonightButton(onClick = { t.qualityOnNas(emptyList(), grader, night = true, again = lq, judge2 = second) })
        }
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = {
            if (grader != null) {
                val judge2 = t.judge2Of(lq, s.models.filter { it.isChat }, grader)
                if (nas) t.qualityOnNas(ask, grader, night = false, again = lq, judge2 = judge2) else t.qualityTest(ask, grader, lq, judge2)
            }
        }, enabled = grader != null && ask.isNotEmpty()) { BtnLabel("Ask only these again", symbol = SIGN_REFRESH) }
        if (grader != null) TonightButton(onClick = { t.qualityOnNas(ask, grader, night = true, again = lq, judge2 = t.judge2Of(lq, s.models.filter { it.isChat }, grader)) }, enabled = ask.isNotEmpty())
    }
}

/**
 * The three levels, by themselves on the NAS: Quick check (the floor: day or night, whenever the Tiiny is free; new
 * and updated models too), Reference and Quality (models without results, in a night shift with nothing else queued).
 */
@Composable
private fun AutoTestSwitches(s: UiState, t: Tests, nas: Boolean, tonight: Boolean) {
    var on by remember { mutableStateOf(listOf(QualityMath.QUICK, QualityMath.REFERENCE, "quality", "gaps").associateWith { t.autoOn(it) }) }
    val history by t.qualityHistory.collectAsState()
    val freshSets by t.freshSets.collectAsState()
    HorizontalDivider(Modifier.padding(vertical = 4.dp))
    Text("By themselves on the NAS", style = MaterialTheme.typography.titleSmall)
    val chats = remember(s.models) { t.testable(s.models) }
    val speedLog by t.speedHistory.collectAsState()
    val gapCount = remember(s.models, history, speedLog, freshSets) { t.gaps(s.models).count }
    fun open(set: String) = chats.count { m -> history.none { it.set == set && it.model == m.testKey && !it.average.isNaN() } }
    for ((level, title, text, needsNight) in listOf(
        Quad(QualityMath.QUICK, "Quick check", "The floor: 3 tasks with one right answer, checked by the app. Every chat model once, and again after an update; whenever the Tiiny is free, day or night. ${open(QualityMath.QUICK)} not checked yet.", false),
        Quad(QualityMath.REFERENCE, "Reference", "The 8 fixed tasks (strong or weak). Models without results run in a night shift with nothing else queued, up to 8 a night. ${open(QualityMath.REFERENCE)} without results.", true),
        Quad("quality", "Quality", freshSets.firstOrNull()?.let { q -> "The current Quality set (the best among the strong). The same, up to 4 a night. ${open(q.id)} without results." }
            ?: "No Quality set yet: ✦ New Quality set above (or once a month by itself with the night shift on).", true),
        Quad("gaps", "Gaps", "Results out of date or incomplete, tested again in a night shift with nothing else queued, one kind a night, the recommended models first: Reference results of models updated since (up to 8) or graded by another grader than today's, Quality results of updated models (up to 4), speed pairs with \u201c—\u201d columns or an updated model (up to 8). Each gap is tried once. ${gapCount} open.", true),
    )) {
        val can = if (needsNight) tonight else nas
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(
                    text + if (!can) (if (needsNight) " Needs the NAS agent and the night shift (Settings)." else " Needs the NAS agent (Settings → Automate).") else "",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = on.getValue(level), enabled = can || on.getValue(level), onCheckedChange = {
                t.setAuto(level, it)
                on = on + (level to it)
                // Switched on: asked at once, not at the next round (every 10 minutes).
                if (it) t.autoTests(s.models, tonight, asked = true)
            })
        }
    }
}


/** "graded by Qwen3.8-27B", or "checked by the app" for tasks with one right answer. */
internal fun gradedBy(judge: String) = if (judge == CHECKED_BY) "checked by the app" else "graded by $judge"

/** 📊 Quality statistics: each model's latest grades, per task, and every test. */
@Composable
internal fun QualityResultsDialog(st: StudioViewModel, onClose: () -> Unit) {
    val all by st.tests.qualityHistory.collectAsState()
    ScaledAlertDialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.96f).widthIn(max = 720.dp),
        title = { ClosableTitle(onClose) { Text("Quality statistics") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (all.isEmpty()) Text("No quality test yet.", style = MaterialTheme.typography.bodyMedium)
                // Per level (grades compare only within one set of tasks): each model's latest grade, a column per task.
                for (set in st.tests.statSets()) {
                    val inSet = all.filter { it.set == set.id }
                    if (inSet.isEmpty()) continue
                    val latest = inSet.groupBy { it.model }.values.map { l -> l.maxBy { it.at } }
                    fun g(v: Double?) = v?.takeIf { !it.isNaN() }?.let { SpeedMath.f(it) } ?: "—"
                    StatsTable(
                        set.title, latest,
                        listOf(
                            StatCol<QualityRecord>("Model", 150.dp, { it.model }),
                            StatCol("Grade", 56.dp, { g(it.average) }, { it.average }),
                        ) + set.tasks.map { t ->
                            StatCol<QualityRecord>(t.title, 84.dp, { g(it.perTask[t.id]) + if (t.id in it.noThink) " ✱" else "" }, { it.perTask[t.id] })
                        } + listOf(
                            StatCol("s per answer", 80.dp, { if (it.secs.isNaN()) "—" else SpeedMath.f(it.secs) }, { it.secs }, higherBetter = false),
                            StatCol("Graded by", 120.dp, { it.judge }),
                            StatCol("Where", 56.dp, { (if (it.by == "nas") "NAS" else "phone") + if (it.note.isNotBlank()) " ⚠" else "" }),
                        ),
                        listOf(
                            StatSort("Best", compareByDescending<QualityRecord> { it.average.real() ?: -1.0 }),
                            StatSort("Fastest", compareBy<QualityRecord> { it.secs.real() ?: Double.MAX_VALUE }),
                        ),
                    )
                    if (set.id != QualityMath.QUICK && QualityMath.tooEasy(latest)) Text(
                        "Too easy now: most score 9 or more. Make a new Quality set on the Test page.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                    )
                    HorizontalDivider()
                }
                val latest = all.groupBy { it.model to it.set }.values.map { l -> l.maxBy { it.at } }
                if (all.size > latest.size) {
                    val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMM HH:mm", java.util.Locale.ENGLISH)
                    StatsTable(
                        "Every test", all,
                        listOf(
                            StatCol<QualityRecord>("When", 92.dp, { java.time.Instant.ofEpochMilli(it.at).atZone(java.time.ZoneId.systemDefault()).format(fmt) }),
                            StatCol("Model", 150.dp, { it.model }),
                            StatCol("Tasks", 110.dp, { st.tests.taskSet(it.set).title }),
                            StatCol("Grade", 56.dp, { if (it.average.isNaN()) "—" else SpeedMath.f(it.average) }),
                            StatCol("Graded by", 120.dp, { it.judge }),
                        ),
                        listOf(
                            StatSort("Newest", compareByDescending<QualityRecord> { it.at }),
                            StatSort("By model", compareBy<QualityRecord> { it.model.lowercase() }.thenByDescending { it.at }),
                        ),
                    )
                }
                Text(
                    "Grade: 1–10, the average of the tasks; 🏆 the best of a column. ✱ answered without thinking: the model's " +
                        "thinking used up all its room without an answer, so it was asked once more with thinking off. Grades compare only within one set of tasks and " +
                        "with the same grader. The grader sees each task's answers side by side as A, B, C… in a shuffled order, not who " +
                        "wrote them; tasks with one right answer are checked by the app's code instead. One test is a small sample: " +
                        "differences under about one point are within chance. A grader that is also among the tested models may favour " +
                        "its own style. ⚠ an NPU fault or a hot Tiiny during the test.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            StatsActions("Quality statistics", { qualityText(st, all) }, all.isNotEmpty(), { st.tests.clearQualityHistory() }, onClose)
        },
    )
}

/** The quality statistics as text, to share: per set the latest grade per model with its tasks, then every test. */
internal fun qualityText(st: StudioViewModel, all: List<QualityRecord>): String = buildString {
    val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMM HH:mm", java.util.Locale.ENGLISH)
    for (set in st.tests.statSets()) {
        val inSet = all.filter { it.set == set.id }
        if (inSet.isEmpty()) continue
        append(set.title).append(": latest grade per model (1–10)\n")
        for (r in inSet.groupBy { it.model }.mapValues { (_, l) -> l.maxBy { it.at } }.values.sortedByDescending { if (it.average.isNaN()) -1.0 else it.average }) {
            append(r.model).append(": ").append(SpeedMath.f(r.average)).append(" · ${SpeedMath.f(r.secs)} s per answer · ${gradedBy(r.judge)}")
                .append(if (r.note.isNotBlank()) " · ⚠ ${r.note}" else "").append('\n')
            append("   ").append(set.tasks.joinToString(" · ") { t ->
                "${t.title} ${r.perTask[t.id]?.takeIf { !it.isNaN() }?.let { SpeedMath.f(it) } ?: "—"}" + if (t.id in r.noThink) " ✱ (without thinking)" else ""
            }).append('\n')
        }
        append('\n')
    }
    append("Every test\n")
    for (r in all) append(java.time.Instant.ofEpochMilli(r.at).atZone(java.time.ZoneId.systemDefault()).format(fmt))
        .append("  ${r.model}: ${SpeedMath.f(r.average)} · ${gradedBy(r.judge)}\n")
    if (all.isEmpty()) append("(none yet)\n")
}

/** The ⓘ beside the quality test: the tasks, and how grading works. */
@Composable
private fun QualityTasksInfo(set: QualitySet, onClose: () -> Unit) {
    ScaledAlertDialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.96f).widthIn(max = 720.dp),
        title = { ClosableTitle(onClose) { Text("What the quality test asks") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "${set.title}" + (if (set.id != QualityMath.REFERENCE) ", written by ${set.by}" else "") + ": ${set.tasks.size} tasks, word for word.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                for (task in set.tasks) {
                    Text(task.title, style = MaterialTheme.typography.titleSmall)
                    PromptBox(task.prompt)
                    Text(
                        if (task.check.isNotBlank()) "Checked by the app's code (one right answer, no grader): ${task.rubric}" else "What the grader checks: ${task.rubric}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider()
                Text("The grader's instruction", style = MaterialTheme.typography.titleSmall)
                PromptBox(QualityMath.GRADE_INTRO.trim() + "\n\n[the task, what a good answer does, then each answer as A, B, C…]\n\n" + QualityMath.GRADE_OUTRO)
                Text("For a new Quality set, the best model by quality is asked", style = MaterialTheme.typography.titleSmall)
                PromptBox(QualityMath.freshPrompt(set.tasks))
                Text(
                    "Three levels. Quick check, the floor: the 3 tasks with one right answer (Arithmetic, Data extraction, Following " +
                        "instructions), checked by the app's code, so no grader is loaded. Reference: those 3 and 5 graded tasks; it " +
                        "never changes, so its grades stay comparable over months (strong or weak). Quality: the best model by quality " +
                        "writes 5 harder graded tasks, and the app adds 3 harder ones with one right answer it makes itself, so their " +
                        "answers are right by construction (the best among the strong). A new Quality set replaces the one before: when " +
                        "the tasks get too easy (three in four models, at least 3, at 9 or more), or once a month with the night shift on. Each model answers " +
                        "as in a chat, with its own thinking; no answer (an error) counts as 1.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {},
    )
}

/** A prompt shown word for word, in a box like the set-up guides' commands, with Copy. */
@Composable
internal fun PromptBox(text: String) {
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    Column(
        Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant, androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
            .padding(8.dp),
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(text)) }, modifier = Modifier.align(Alignment.End)) {
            BtnLabel("Copy", symbol = "⧉")
        }
    }
}

/** Marks a message about something put in tonight's queue: [QueueLink] goes with it. */
internal const val QUEUED = "tonight's queue"

/** How the NAS job a line waits for is doing right now: running (with its step) or failed; nothing while it waits. */
@Composable
internal fun NasJobState(st: StudioViewModel, line: String) {
    val pending by st.tests.pending.collectAsState()
    val queue by st.nasQueue.collectAsState()
    val j = queue.firstOrNull { it.id == pending[line] } ?: return
    when (j.status) {
        "running" -> SignText(
            "Running on the NAS now" + j.progress.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty(),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
        )
        "failed" -> SignText(
            "Failed on the NAS: ${j.summary.take(200)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
        )
    }
}

/** "Open the queue →": to Settings → Night shift, where the queue is listed. */
@Composable
internal fun QueueLink() {
    TextButton(onClick = { Nav.request.value = "nightqueue" }) { Text("Open the queue →") }
}

/** Settings → Night shift: the NAS agent works the night queue in the hours set here; the queue itself. */
@Composable
internal fun NightShiftSettings(s: UiState, vm: MainViewModel, st: StudioViewModel) {
    val cur = s.settings
    val ctx = LocalContext.current
    val nas = remember(cur) { NightShift.ready(ctx) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Use the night shift", style = MaterialTheme.typography.bodyLarge)
            Text(
                "In these hours the NAS agent works through the night queue (🌙 Tonight beside a start button in Create, and on the Test page). " +
                    "It loads the models each job needs and puts yours back after. In the morning the results are in the app and a report comes as a notice.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Without the NAS agent there's no one to work at night: greyed (on still turns off).
        Switch(checked = cur.nightShift, enabled = nas || cur.nightShift, onCheckedChange = { vm.setDisplay(cur.copy(nightShift = it)) })
    }
    if (!cur.nightShift && !nas) Text(
        "Needs the NAS agent: Automate → Connectors → NAS agent.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (cur.nightShift) {
        if (!nas) Text(
            "It needs the NAS agent (2.0 or newer): Automate → Connectors → NAS agent.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val hours = (0..23).map { it.toString() to "%02d:00".format(it) }
            Box(Modifier.weight(1f)) { SettingDropdown("From", hours, cur.nightFrom.toString()) { vm.setDisplay(cur.copy(nightFrom = it.toInt())) } }
            Box(Modifier.weight(1f)) { SettingDropdown("To", hours, cur.nightTo.toString()) { vm.setDisplay(cur.copy(nightTo = it.toInt())) } }
        }
        if (nas) NightQueue(st)
    }
}

/** Settings → In the background → Load ahead: Off, Suggest or Automatic, and 📊 what it has learned. */
@Composable
internal fun LoadAheadSettings(s: UiState, vm: MainViewModel) {
    val cur = s.settings
    var stats by remember { mutableStateOf(false) }
    Text("Load ahead", style = MaterialTheme.typography.bodyLarge)
    Text(
        "Learns when you use which model and loads it shortly before, so you don't wait for loading. It needs one to two " +
            "weeks of use to guess well. Suggest: a line offers to load. Automatic: loads by itself, into free room only (it never unloads a model).",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val options = listOf("off" to "Off", "suggest" to "Suggest (a line offers to load)", "auto" to "Automatic (never unloads a model in use)")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            SettingDropdown("", options, cur.loadAhead, shown = { v -> options.firstOrNull { it.first == v }?.second?.substringBefore(" (") ?: v }) {
                vm.setDisplay(cur.copy(loadAhead = it))
            }
        }
        TextButton(onClick = { stats = true }) { BtnLabel("Statistics", symbol = "📊") }
    }
    if (stats) LoadAheadDialog { stats = false }
}

/**
 * Load ahead's Suggest line (Chat and Start): a model you usually use in the coming hour, not loaded yet, offered
 * with ▶ Load; ✕ hides it for this hour.
 */
@Composable
internal fun LoadAheadLine(s: UiState, vm: MainViewModel) {
    if (s.settings.loadAhead != "suggest" || s.device != DeviceState.ONLINE) return
    val ctx = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(60_000); tick++ } }
    val due = remember(tick, s.models) {
        LoadAhead.dueNow(ctx).mapNotNull { slot -> s.models.firstOrNull { it.id == slot.model && !it.onNpu && it.id !in s.working } }
    }
    val m = due.firstOrNull() ?: return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SignText(
            "🕘 You usually use ${m.name} around now",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = { vm.load(m) }) { BtnLabel("Load", symbol = "▶") }
        IconButton(onClick = { LoadAhead.dismiss(ctx, m.id); tick++ }) {
            Icon(Icons.Filled.Close, contentDescription = "Not now", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The NPU faults seen, per pair of models (Test page), and the warnings silenced. */
@Composable
internal fun FaultSection() {
    val ctx = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    val faults = remember(tick) { FaultLog.all(ctx) }
    val silenced = remember(tick) { FaultLog.silenced(ctx) }
    val pairs = FaultMath.pairs(faults).entries.sortedByDescending { it.value.first }
    Text("NPU faults", style = MaterialTheme.typography.titleMedium)
    val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMM HH:mm", java.util.Locale.ENGLISH)
    if (faults.isEmpty()) Text(
        "None seen. When the Tiiny reports one (the NPU then restarts), the models on the NPU at that moment are noted here.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    for ((pair, v) in pairs) {
        val (n, last) = v
        Text(
            "$pair: $n fault${if (n != 1) "s" else ""}, last ${java.time.Instant.ofEpochMilli(last).atZone(java.time.ZoneId.systemDefault()).format(fmt)}" +
                (FaultMath.hottestFor(faults, pair)?.let { " · hottest then ${Math.round(it)} °C" } ?: "") +
                if (pair in silenced) " · not warned" else "",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    val alone = faults.count { it.models.size < 2 }
    if (alone > 0) Text("$alone fault${if (alone != 1) "s" else ""} with one or no big model on the NPU.", style = MaterialTheme.typography.bodySmall)
    if (faults.isNotEmpty()) Text(
        "From two faults on, loading such a pair asks first: unload one first (they then work one after the other), load anyway, or don't warn again.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (silenced.isNotEmpty() || faults.isNotEmpty()) Row {
        if (silenced.isNotEmpty()) TextButton(onClick = { FaultLog.unsilenceAll(ctx); tick++ }) { Text("Warn again for every pair") }
        if (faults.isNotEmpty()) DangerButton("Forget the faults", onClick = { FaultLog.clear(ctx); tick++ }, twice = true)
    }
}

/** A queued (or running, or failed) NAS job: when, how far, and what it will do. */
@Composable
private fun NasJobDialog(j: NasAgent.NasJob, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val time = java.text.SimpleDateFormat("EEE HH:mm", java.util.Locale.getDefault())
    ScaledAlertDialog(
        onDismissRequest = onClose,
        title = { SignText((if (j.whenToRun == "night") "🌙 " else "") + j.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    listOfNotNull(
                        when (j.status) {
                            "running" -> "Running" + (j.progress.ifBlank { null }?.let { ": $it" } ?: "")
                            "failed" -> "Failed: ${j.summary}"
                            else -> if (j.whenToRun == "night") "Waiting for the night shift" else "Waiting for the Tiiny to be free"
                        },
                        "Sent ${time.format(java.util.Date(j.created))}" + (j.started.takeIf { it > 0 }?.let { ", started ${time.format(java.util.Date(it))}" } ?: ""),
                        if (j.status != "failed") JobTime.text(ctx, j) else null,
                    ).joinToString("\n"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(j.about.ifBlank { "What it will do wasn't kept for this job: it was sent before app 5.3.7 and agent 2.5.3." })
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}

/** The NAS agent's queue: what waits for the night (or runs), each with ✕ to take it out; tap one for what it will do. */
@Composable
internal fun NightQueue(st: StudioViewModel) {
    val queue by st.nasQueue.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // Read again every 5 s while shown: a running job's step and characters move on (read once, it lagged behind
    // what ⏳ in the status panel showed, which reads every 3 s).
    LaunchedEffect(Unit) {
        st.syncNas()
        while (true) { kotlinx.coroutines.delay(5000); st.refreshQueue() }
    }
    SignText(
        if (queue.isEmpty()) "Queue on the NAS: empty." else "Queue on the NAS: ${queue.size} job${if (queue.size != 1) "s" else ""}" +
            queue.count { it.status == "failed" }.let { n -> if (n > 0) " ($n failed: $SIGN_REFRESH tries one again)" else "" },
        style = MaterialTheme.typography.bodyMedium,
    )
    var shown by remember { mutableStateOf<NasAgent.NasJob?>(null) }
    var out by remember { mutableStateOf<NasAgent.NasJob?>(null) }
    shown?.let { j -> NasJobDialog(queue.firstOrNull { it.id == j.id } ?: j) { shown = null } }
    for (j in queue) Row(verticalAlignment = Alignment.CenterVertically) {
        // Tap the entry: what it will do (which models, for what, the prompt).
        SignText(
            (if (j.status == "failed") "✗ " else if (j.whenToRun == "night") "🌙 " else "") + j.title +
                when (j.status) {
                    "running" -> " · running${j.progress.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""}"
                    "failed" -> " · failed: ${j.summary.take(120)}"
                    else -> ""
                },
            modifier = Modifier.weight(1f).clickable { shown = j }.padding(vertical = 6.dp),
            style = MaterialTheme.typography.bodySmall,
            color = if (j.status == "failed") MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color.Unspecified,
        )
        // A failed one: queued again as it was (now or tonight, as first sent).
        if (j.status == "failed") IconButton(onClick = {
            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    NasAgent.retryJob(NightShift.connectors(ctx), j.id)
                    ctx.getSharedPreferences("nas_failed", android.content.Context.MODE_PRIVATE).edit().remove(j.id).apply()
                } catch (e: Exception) {
                    ApiLog.add("Couldn't queue \"${j.title}\" again: ${e.message}", "Automate", isProblem = true)
                }
                st.syncNas()
            }
        }) { SignText(SIGN_REFRESH, color = MaterialTheme.colorScheme.primary) }
        IconButton(onClick = { out = j }) { Icon(Icons.Filled.Close, contentDescription = "Take it out", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    // ✕ asks first: a job taken out by mistake (a night's quality test) can't be put back.
    out?.let { j ->
        fun takeOut() = scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                NasAgent.deleteJob(NightShift.connectors(ctx), j.id)
                // Sent by Gaps: its gaps are open again (else they'd count as tried and never come back).
                st.tests.gapsUntry(j.id)
            } catch (e: Exception) {
                ApiLog.add("Couldn't take \"${j.title}\" out of the NAS queue: ${e.message}", "Automate", isProblem = true)
            }
            st.syncNas()
        }
        if (j.status == "running") StopAsk(
            "\"${j.title}\"",
            "It's running: it stops at once and is taken out of the queue, unfinished. Your models are loaded back afterwards.",
            onStop = { takeOut() }, onClose = { out = null }, stopText = "Stop and take out",
        ) else ScaledAlertDialog(
            onDismissRequest = { out = null },
            title = { Text("Take \"${j.title}\" out of the queue?") },
            text = { Text(if (j.status == "failed") "It failed; taken out, it can't be tried again." else "It won't run" + (if (j.whenToRun == "night") " tonight" else "") + "; to run it later, send it again.") },
            confirmButton = { TextButton(onClick = { takeOut(); out = null }) { Text("Take it out", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { out = null }) { Text("Keep it") } },
        )
    }
}


/**
 * One line of the tests' model lists: ✓/?, the box, the name. Each in its own column, so a long name wraps under
 * itself (with the box and mark kept beside it) instead of pushing the box onto a line of its own.
 */
@Composable
private fun MarkedModel(known: Boolean, on: Boolean, name: String, color: Color = Color.Unspecified) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TestedMark(known)
        Text(if (on) "☑" else "☐", color = color, modifier = Modifier.padding(end = 6.dp))
        Text(name, color = color, modifier = Modifier.weight(1f, fill = false))
    }
}

/** Before a model in the tests' model lists: green ✓ tested already, amber ? not tested yet (in this role, or set). */
@Composable
internal fun TestedMark(known: Boolean) {
    Box(
        Modifier.padding(end = 8.dp).size(18.dp).semantics { contentDescription = if (known) "tested" else "not tested yet" },
        contentAlignment = Alignment.Center,
    ) {
        if (known) Icon(Icons.Filled.Check, contentDescription = null, tint = Color(0xFF43A047), modifier = Modifier.size(18.dp))
        else Text("?", color = Color(0xFFF9A825), fontWeight = FontWeight.Bold)
    }
}
