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

/** The speed test's batch: helpers × main models, each pair tested in turn (5.8.31: 12 main models, was 9). */
internal const val SPEED_HELPERS_MOST = 3
internal const val SPEED_MAINS_MOST = 12

/** Tests → Speed test: the helper model (chosen here), what it is used for, and the speed test of one pair or several. */
@Composable
internal fun SpeedSection(s: UiState, vm: MainViewModel, st: StudioViewModel) {
    val cur = s.settings
    var helper by remember(cur.helperModel) { mutableStateOf(cur.helperModel) }
    Text("Fast helper model", style = MaterialTheme.typography.bodyLarge)
    // Chat models without the prompt enhancers (they rewrite image prompts; a test of them says nothing).
    val chatModels = s.models.filter { it.isChat }
    // 👍 the recommended helpers (Settings → Display → Recommended models), a missing one offered below.
    val helperRecs = if (s.settings.showRecs) Recs.forTasks(listOf("helper")) else emptyList()
    // And those the speed tests found about as quick at a helper's job.
    val speedRecords by st.tests.speedHistory.collectAsState()
    if (speedRecords.isNotEmpty()) CopyAsText(s, "Speed tests (newest first)") { speedLines(speedRecords) }
    val measuredOk = remember(speedRecords, chatModels, helperRecs) {
        if (s.settings.showRecs) st.tests.measuredHelpers(chatModels, helperRecs.map { it.id }.toSet()) else emptySet()
    }
    val helperM = chatModels.firstOrNull { it.id == helper }
    Row(verticalAlignment = Alignment.CenterVertically) {
      Box(Modifier.weight(1f)) {
    SettingDropdown(
        "Helper",
        // ● = loaded now, as in the chat's model menu; mixture-of-experts models carry their tag.
        listOf("" to "None") + chatModels.map { m ->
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
              helperM.running -> IconButton(onClick = { vm.unload(helperM) }, modifier = Modifier.hint("Unload")) { SignText("■", color = MaterialTheme.colorScheme.onSurfaceVariant) }
              else -> IconButton(onClick = { vm.load(helperM) }, modifier = Modifier.hint("Load ${helperM.name}")) {
                  Icon(Icons.Filled.PlayArrow, contentDescription = "Load ${helperM.name}", tint = MaterialTheme.colorScheme.primary)
              }
          }
      }
    }
    // Loaded by itself beside a chat model it's useful for (the 25% rule), if it fits without unloading anything.
    if (helperM != null) Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Load automatically when useful", style = MaterialTheme.typography.bodyLarge)
            Explain("Loads ${helperM.name} beside a chat model it's at least 25% faster than (speed test), if it fits; nothing " +
                    "is unloaded for it. Not during tests. Unloaded by you (■), it waits until other chat models load.")
        }
        Switch(checked = cur.autoHelper, onCheckedChange = { vm.setDisplay(cur.copy(autoHelper = it)) })
    }
    helperRecs.firstOrNull { r -> chatModels.none { it.id == r.id } && helperRecs.none { h -> chatModels.any { it.id == h.id } } }?.let { r ->
        var ask by remember { mutableStateOf(false) }
        val shop = LocalModelShop.current
        LaunchedEffect(Unit) { if (shop?.store == null) shop?.loadStore() }
        TextButton(onClick = { ask = true }, enabled = shop?.downloading?.contains(r.id) != true, modifier = Modifier.whyOff(off((shop?.downloading?.contains(r.id) == true) to "Downloading already…")).hint("Download the recommended helper model; asks first")) {
            Text("👍 " + (shop?.nameOf(r.id) ?: r.id) + " · " + r.why + (shop?.sizeOf(r.id)?.let { " · $it" } ?: "") + "  ⇓")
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
            Explain("With Thinking on Auto, the helper picks Low, Medium or High per question, in Chat and Code. Off: the app decides from the question's length and words. The decision model, when loaded (Tests → Decision test), decides instead.")
        }
        Switch(checked = cur.autoAsksHelper, onCheckedChange = { vm.setDisplay(cur.copy(autoAsksHelper = it)) })
    }
    val speed by st.tests.speed.collectAsState()
    val small = chatModels.firstOrNull { it.id == helper && it.running }
    val big = chatModels.firstOrNull { it.running && it.id == st.pick("chat") && it.id != helper }
        ?: chatModels.firstOrNull { it.running && it.id != helper }
    var speedInfo by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf(false) }
    // Several pairs at once: up to 3 helpers × up to 12 main models (5.8.31; 9 before), each pair loaded and tested in turn.
    val byName = chatModels.sortedBy { it.name.lowercase() }
    // Read again once the model list is there (5.8.28: opened before it arrived, the saved selection came up empty).
    var testHelpers by remember(chatModels.isEmpty()) { mutableStateOf(st.tests.speedSet("helpers").filter { id -> chatModels.any { it.id == id } }) }
    var testMains by remember(chatModels.isEmpty()) { mutableStateOf(st.tests.speedSet("mains").filter { id -> chatModels.any { it.id == id } }) }
    val pairs = testMains.sumOf { m -> testHelpers.count { it != m } }
    val batch = testHelpers.isNotEmpty() && testMains.isNotEmpty()
    val testing = speed?.startsWith("Testing") == true
    val ctx = LocalContext.current
    // On the NAS when it's set up (the phone can sleep meanwhile); 🌙 Tonight with the night shift on.
    val nasReady = remember(cur) { NightShift.ready(ctx) }
    val nas = TestWhere.nas("speed", nasReady) // "Runs on" (5.8.90): the NAS agent unless the phone was chosen
    // ✓ / ?: has this model been speed-tested in this role (as helper, as main model)?
    val speedLog by st.tests.speedHistory.collectAsState()
    val testedHelpers = remember(speedLog) { speedLog.map { it.small }.toSet() }
    val testedMains = remember(speedLog) { speedLog.map { it.big }.toSet() }
    fun mainList() = testMains.mapNotNull { id -> chatModels.firstOrNull { it.id == id } }
    fun helperList() = testHelpers.mapNotNull { id -> chatModels.firstOrNull { it.id == id } }
    fun pairList() = mainList().flatMap { m -> helperList().filter { it.id != m.id }.map { m to it } }
    RunsOnChoice("speed", "Speed test", nasReady)
    Box {
        var pick by remember { mutableStateOf(false) }
        // A test on the NAS leaves the phone free: the next one can be chosen meanwhile (for 🌙 Tonight).
        OutlinedButton(onClick = { pick = true }, modifier = Modifier.whyOff(off((testing && !nas) to WhyOff.TESTING)).fillMaxWidth().hint("Choose the main models and helpers to test as pairs"), enabled = !testing || nas) {
            Text(
                "Models: " + (if (!batch) "the loaded pair" else
                    "${testHelpers.size} helper${if (testHelpers.size > 1) "s" else ""} × ${testMains.size} main · $pairs pair${if (pairs != 1) "s" else ""}") + "  ▾",
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        ScaledDropdownMenu(expanded = pick, onDismissRequest = { pick = false }) {
            MenuTop("Models for the test") { pick = false }
            DropdownMenuItem(
                text = { Text("Clear the lists (only the loaded pair)") },
                onClick = { testHelpers = emptyList(); testMains = emptyList(); st.tests.setSpeedSet("helpers", testHelpers); st.tests.setSpeedSet("mains", testMains) },
            )
            // Two lists of checkboxes: (title, the chosen and the recommended, how many at most, save).
            // 👍: recommended as helper, or as chat model (Settings → Display → Recommended models).
            val recHelpers = if (s.settings.showRecs) Recs.forTasks(listOf("helper")).map { it.id }.toSet() + measuredOk else emptySet()
            val recMains = if (s.settings.showRecs) Recs.forTasks(Recs.tasksFor("chat")).map { it.id }.toSet() else emptySet()
            for ((title, lists, most, put) in listOf(
                Quad("Helpers (up to $SPEED_HELPERS_MOST)", testHelpers to recHelpers, SPEED_HELPERS_MOST) { l: List<String> -> testHelpers = l; st.tests.setSpeedSet("helpers", l) },
                Quad("Main models (up to $SPEED_MAINS_MOST)", testMains to recMains, SPEED_MAINS_MOST) { l: List<String> -> testMains = l; st.tests.setSpeedSet("mains", l) },
            )) {
                val (chosen, recd) = lists
                // Which of the two lists this is, by its title (5.8.31): it was told apart by its size limit (3 or 9), which a
                // changed limit would have broken without a word.
                val helpersList = title.startsWith("Helpers")
                val tested = if (helpersList) testedHelpers else testedMains
                HorizontalDivider()
                DropdownMenuItem(text = { Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }, onClick = {}, enabled = false)
                for (m in byName) {
                    val on = m.id in chosen
                    // A chosen helper stays choosable as a main model, greyed: it's tested with the other helpers only.
                    val alsoHelper = !helpersList && m.id in testHelpers
                    WideMenuItem(
                        text = {
                            MarkedModel(
                                m.testKey in tested, on, m.name,
                                if (alsoHelper) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f) else Color.Unspecified,
                                marks = if (m.id in recd) "\u00A0\u00A0👍" else "",
                            )
                        },
                        enabled = on || chosen.size < most, modifier = Modifier.whyOff(off((!on && chosen.size >= most) to "At most $most models: take one off first.")),
                        onClick = { put(if (on) chosen - m.id else chosen + m.id) },
                    )
                }
            }
            MarksKey("✓" to "tested already", "?" to "not yet", "☑" to "chosen", "👍" to "recommended", "greyed" to "chosen as a helper too", modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
        }
    }
    SettingDropdown(
        "Test runs",
        listOf(1, 3, 4, 5).map { n -> n.toString() to if (n == 1) "1 (quick, no statistics)" else "$n, averaged" },
        cur.speedRuns.toString(),
    ) { vm.setDisplay(cur.copy(speedRuns = it.toInt())) }
    if (history) SpeedHistoryDialog(st) { history = false }
    StaleNote(s, st.tests, "speed")
    Text(
        when {
            batch && pairs == 0 -> "Choose at least one helper and one other main model."
            batch -> (if (nas) "On the NAS: " else "") + "Tests ${count(pairs, "pair")} one after the other, ${if (cur.speedRuns == 1) "once" else "${cur.speedRuns} times"} each: " +
                "only that pair is loaded for its test, your models are loaded back at the end. " +
                TestTime.speed(ctx, pairList().map { (b, h) -> TestTime.pair(b.testKey, h.testKey) }, cur.speedRuns).said("pair") + "; it keeps going in the background. Each pair goes to 📊 Statistics."
            helper.isBlank() -> "Choose a helper first."
            small == null -> "Load the helper and your chat model to run the speed test."
            big == null -> "Load your chat model too to run the speed test."
            else -> (if (nas) "On the NAS: " else "") + "Tests ${big.name} and ${small.name}, alone and at the same time, " +
                (if (cur.speedRuns == 1) "once. Results vary from run to run: 3–5 runs give a steadier average. "
                else "${cur.speedRuns} times with short pauses between, and averages the results. ") +
                TestTime.speed(ctx, listOf(TestTime.pair(big.testKey, small.testKey)), cur.speedRuns).said("pair") + "."
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    // One layout for every test's start (5.8.88, the Temperature test's): what it does and how long above, then the
    // wide ▶ with 📊 and ⓘ beside it (StartRow), 🌙 Tonight beside them (5.8.114).
    StartRow(start = {
        // The red Stop asks: after this step, or now.
        if (testing) {
            val stopping by st.tests.speedStopping.collectAsState()
            StopAsking(
                "the speed test",
                "After this step: the current measurement ends first (it isn't saved). Now: breaks off at once. " +
                    "Finished pairs stay in 📊 Statistics; models loaded before are loaded back.",
                onStop = { st.tests.stopSpeedTest(now = true) },
                text = if (stopping) "Stopping after this step…" else "Stop the speed test",
                tag = if (stopping) "after this step" else null, // 5.8.91: with pictograms only nothing said the stop was pending
                stopText = "Stop now",
                extra = if (stopping) null else ("After this step" to { st.tests.stopSpeedTest(now = false) }),
            )
        }
        else if (batch) OutlinedButton(
            onClick = { if (nas) st.tests.speedOnNas(pairList(), cur.speedRuns, night = false) else st.tests.phoneStart("The speed test") { st.tests.speedTestAll(mainList(), helperList(), cur.speedRuns) } },
            enabled = pairs > 0 && !testing,
            modifier = Modifier.whyOff(off((pairs == 0) to "Pick a main model and a helper first.", testing to WhyOff.TESTING)).hint("Each pair is measured alone and both at once"),
        ) { BtnLabel(/* shown beside: the Models button above says how many pairs */ "Speed tests: " + count(pairs, "pair") + ", one after the other", symbol = SIGN_PLAY) }
        else OutlinedButton(
            onClick = {
                if (big != null && small != null) {
                    if (nas) st.tests.speedOnNas(listOf(big to small), cur.speedRuns, night = false) else st.tests.phoneStart("The speed test") { st.tests.speedTest(big, small, cur.speedRuns) }
                }
            },
            enabled = big != null && small != null && !testing,
            modifier = Modifier.whyOff(off((big == null || small == null) to "Pick a main model and a helper first.", testing to WhyOff.TESTING)).hint("Measures the loaded pair: each alone, then both at once"),
        ) { BtnLabel("Speed test: one at a time or both at once?", symbol = SIGN_PLAY) }
    }) {
        // As in the other tests: start, then 📊 Statistics and 🌙 Tonight (A to Z), the ⓘ last.
        TextButton(onClick = { history = true }) { BtnLabel("Statistics", symbol = "📊", note = "All speed results so far, pair by pair") }
        // 🌙 Tonight beside them (5.8.114: it stood on a line of its own under the row). A to Z, the ⓘ last.
        TonightButton(
            onClick = {
                val l = if (batch) pairList() else listOfNotNull(if (big != null && small != null) big to small else null)
                st.tests.speedOnNas(l, cur.speedRuns, night = true)
            },
            enabled = if (batch) pairs > 0 else big != null && small != null,
            whyNot = "Pick a main model and a helper first.",
        )
        IconButton(onClick = { speedInfo = true }, modifier = Modifier.hint("Which models to use, and why")) {
            Icon(androidx.compose.material.icons.Icons.Filled.Info, contentDescription = "Which models to use, and why", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (speedInfo) ModelChoiceInfo { speedInfo = false }
    speed?.let {
        SignText(it, style = MaterialTheme.typography.bodyMedium); if (it.isQueued()) { NasJobState(st, "speed"); QueueLink() }
        // A failed test: its likely fix as a button (5.8.21).
        // A test you stopped isn't a failure (5.8.31): no fix is offered for it.
        if (!it.contains("stopped by you", ignoreCase = true) && Regex("(?i)failed|couldn't|can't|error|stopped").containsMatchIn(it)) NextStepButtons(it, analyse = true)
    }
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
        androidx.compose.foundation.layout.FlowRow(verticalArrangement = Arrangement.Center) { // 🌙 Tonight goes on the next line when it doesn't fit (5.8.76)
            TextButton(onClick = {
                if (nas) st.tests.speedOnNas(again, cur.speedRuns, night = false)
                else st.tests.phoneStart("The speed test") { st.tests.speedTestPairs(again, cur.speedRuns) }
            }, enabled = again.isNotEmpty(), modifier = Modifier.whyOff(off(again.isEmpty() to "None of these models is on the Tiiny any more."))) { BtnLabel("Test only these again", symbol = SIGN_REFRESH, note = "Only the pairs whose test failed") }
            TonightButton(onClick = { st.tests.speedOnNas(again, cur.speedRuns, night = true) }, enabled = again.isNotEmpty(), whyNot = "None of these models is on the Tiiny any more.")
            ClearX(true, onClear = { st.tests.forgetSpeedFailed() }, what = "forget them")
        }
    }

}
