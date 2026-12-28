package app.tiinyremote

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/**
 * Layout on a narrow phone with big text (5.8.41; reported from a Xiaomi 12T: the Store's count line stood in a
 * sliver beside five buttons, broken letter by letter, and "Download" was cut to "Downl"). Every page is opened with
 * sample models in it and each text is measured:
 *  - squeezed: a text of some length left so little width that it breaks into four lines or more;
 *  - cut: a button's word that ends in … or is broken across lines. (A word clipped without … can't be told here:
 *    the layout's own "overflow" mark is set for nearly every text in this test's text measuring.)
 * Menus and windows: the second test opens each from its button (5.8.44). The pages are measured a second time with
 * Labels on "Words only" (5.8.76). Not covered: "Pictograms only", the app's own Size setting, windows that open only
 * from inside another window, and screens that need content of their own (a project's preview, a chat with messages).
 * Real text measuring (GraphicsMode NATIVE), else widths mean nothing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h700dp")
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NarrowLayoutTest {
    @get:Rule val rule = createEmptyComposeRule()
    private var scenario: ActivityScenario<MainActivity>? = null
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Before
    fun setUp() {
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(ctx)
        org.robolectric.RuntimeEnvironment.setFontScale(1.3f)
    }

    @After
    fun tearDown() {
        scenario?.close()
    }

    private fun sample() {
        val vm = androidx.lifecycle.ViewModelProvider(
            ctx as TiinyApp, androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.getInstance(ctx as TiinyApp),
        )[MainViewModel::class.java]
        val names = listOf("gemma-4-26B-A4B-it", "gemma-4-26B-A4B-it-Turbo", "Qwen3.6-35B-A3B-Abliterated-Heretic", "Z-Image-Turbo", "whisper-large-v3-turbo")
        // Live figures too (5.8.42): without them the status bar shows neither its percentages nor 🌡, and its row
        // was never really measured ("74%" stood as three lines on a real phone).
        vm._stats.value = DeviceStats(npuUtil = 74.0, npuMemUsedMb = 28_000.0, npuMemTotalMb = 48_000.0, npuTempC = 70.0, npuPowerW = 12.3,
            cpuPct = 36.0, ramUsedGb = 7.0, ramTotalGb = 33.0)
        vm._state.value = vm._state.value.copy(
            device = DeviceState.ONLINE, // the lists show only with the Tiiny online
            // "Set up" (only in this state, nothing is saved), else the status bar isn't on the page at all. An address
            // on this machine that refuses at once, should anything try it.
            settings = vm._state.value.settings.copy(tiinyUrl = "http://127.0.0.1:9", apiKey = "sample"),
            models = names.mapIndexed { i, n ->
                ModelInfo(id = n, name = n, type = if (i < 3) "Image-Text-to-Text" else if (i == 3) "Text-to-Image" else "Automatic Speech Recognition",
                    npuUsage = 37.0 + i, loadTimeSec = 40, status = if (i == 0) "running" else "stopped", busy = false,
                    supported = listOf("Tool Use", "Reasoning"), thinkingSupported = true, sizeBytes = 13_800_000_000L)
            },
            store = names.map { n ->
                StoreModel(id = "$n-store", name = "$n-store", type = "Image-Text-to-Text", params = "26B", npuUsage = 37.0, sizeBytes = 13_800_000_000L,
                    desc = "A sample model.", input = "Text,Image", output = "Text", supported = listOf("Tool Use", "Reasoning"), thinks = true,
                    versionLabel = "2026-11-02", contextWindow = 131072)
            },
        )
    }

    private fun open(tab: Int) {
        scenario?.close()
        ctx.getSharedPreferences("nav", android.content.Context.MODE_PRIVATE).edit().putInt("last_tab", tab).putBoolean("tour_seen", true).commit()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitForIdle()
        sample()
        rule.waitForIdle()
    }

    private fun words(n: SemanticsNode): String = n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty()

    private fun inButton(n: SemanticsNode): Boolean {
        var p: SemanticsNode? = n
        while (p != null) {
            if (p.config.getOrNull(SemanticsActions.OnClick) != null) return true
            p = p.parent
        }
        return false
    }

    /** What's wrong on the page as it stands now. */
    private fun faults(where: String): List<String> {
        sample() // again: a refresh in between may have found no Tiiny and emptied the lists
        rule.waitForIdle()
        val density = ctx.resources.displayMetrics.density
        val out = ArrayList<String>()
        for (root in rule.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes()) {
            fun walk(n: SemanticsNode) {
                val t = words(n)
                if (t.isNotBlank() && n.size.width > 0) {
                    val layouts = ArrayList<TextLayoutResult>()
                    n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
                    val l = layouts.firstOrNull()
                    val widthDp = n.size.width / density
                    if (l != null && t.length >= 8 && l.lineCount >= 4 && widthDp < 90) out += "$where: SQUEEZED to ${widthDp.toInt()} dp, ${l.lineCount} lines: \"${t.take(50)}\""
                    // Cut: the word is wider than its place (clipped or ending in …), or one word broken across lines.
                    val ellipsis = l != null && (0 until l.lineCount).any { l.isLineEllipsized(it) }
                    if (l != null && inButton(n) && t.length <= 24 && (ellipsis || (l.lineCount > 1 && ' ' !in t.trim())))
                        out += "$where: CUT in its button (${widthDp.toInt()} dp wide, ${l.lineCount} line(s)${if (ellipsis) ", ends in …" else ""}): \"$t\""
                    // Clipped without …: one line that needs more width than it was given.
                    if (l != null && inButton(n) && l.lineCount == 1 && t.length <= 24 && !ellipsis && l.multiParagraph.maxIntrinsicWidth > l.size.width + 2f)
                        out += "$where: CLIPPED (needs ${(l.multiParagraph.maxIntrinsicWidth / density).toInt()} dp, has ${widthDp.toInt()}): \"$t\""
                    if (l != null && t.startsWith("Mem ")) out += "SEEN $where: the status bar's memory line is ${widthDp.toInt()} dp wide: \"$t\""
                    if (l != null && "models" in t && " of " in t) out += "SEEN $where: the count line is ${widthDp.toInt()} dp wide in ${l.lineCount} line(s): \"${t.take(60)}\""
                }
                n.children.forEach { walk(it) }
            }
            walk(root)
        }
        return out.distinct()
    }

    /** Every page, with a search typed in where there is one, and the Store: what is squeezed or cut, and the SEEN lines. */
    private fun pageFaults(): List<String> {
        val found = ArrayList<String>()
        val pages = listOf(0 to "Models", 1 to "Create", 2 to "Chat", 3 to "Activity", 4 to "Settings", 5 to "Automate", 6 to "Gallery", 7 to "Translate", 8 to "Code", 9 to "Start", 10 to "Tests")
        for ((tab, name) in pages) {
            open(tab)
            found += faults(name)
            // With a search typed in: the count lines get longer and a ✕ joins their buttons.
            val inputs = rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes()
            if (tab in listOf(0, 3, 6) && inputs.isNotEmpty()) {
                runCatching { rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("gemma") }
                rule.waitForIdle()
                found += faults("$name, searching")
            }
            if (tab == 0) {
                runCatching { rule.onAllNodes(hasText("Store", substring = true)).onFirst().performClick() }
                rule.waitForIdle()
                sample()
                rule.waitForIdle()
                found += faults("Models, Store")
                runCatching { rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("gemma") }
                rule.waitForIdle()
                found += faults("Models, Store, searching")
            }
        }
        return found
    }

    /**
     * Wrapped rows of chips stand one gap of the table apart, no more (5.8.79). Before, each chip (drawn 32 high) had
     * 48 reserved, which left an empty band of 16 between the rows: measured on a phone's screenshot of Activity as
     * rows 102 px apart for chips 68 px high. Measured here on Activity's chips for the log's kinds.
     */
    @Test
    fun chipRowsStandOneGapApart() {
        open(3)
        val density = ctx.resources.displayMetrics.density
        val boxes = ArrayList<androidx.compose.ui.geometry.Rect>()
        for (root in rule.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes()) {
            fun walk(n: SemanticsNode) {
                if (n.config.getOrNull(SemanticsProperties.Selected) != null && n.config.getOrNull(SemanticsProperties.Role) == androidx.compose.ui.semantics.Role.Checkbox)
                    boxes += n.boundsInRoot
                n.children.forEach { walk(it) }
            }
            walk(root)
        }
        val rows = boxes.groupBy { Math.round(it.top) }.toSortedMap()
        assertEquals("Activity's chips should wrap into several rows on a narrow phone: $rows", true, rows.size >= 2)
        val heights = boxes.map { Math.round(it.height / density) }.distinct()
        assertEquals("A chip takes its own 32 and no reserve around it", listOf(32), heights)
        val gaps = rows.keys.zipWithNext().map { (a, b) -> Math.round((b - a) / density) - 32 }.distinct()
        assertEquals("Between two rows of chips", listOf(Math.round(Space.TALL.gap.value)), gaps)
    }

    @Test
    fun everyPageOnANarrowPhone() {
        val found = pageFaults()
        val seen = found.filter { it.startsWith("SEEN ") }.distinct()
        val bad = found.filter { !it.startsWith("SEEN ") }.distinct()
        println("NarrowLayoutTest found ${bad.size}:\n" + (bad + seen).joinToString("\n") { "NARROW| $it" })
        // The count lines must have been on the page, else the check looked at an empty list.
        assertEquals("The sample models' count lines weren't shown: $seen", true, seen.any { "Store" in it } && seen.any { it.startsWith("SEEN Models:") || it.startsWith("SEEN Models, searching") })
        assertEquals("The status bar's sample figures weren't shown: $seen", true, seen.any { "memory line" in it })
        assertEquals("Texts squeezed or cut on a narrow phone:\n" + (bad + seen).joinToString("\n"), 0, bad.size)
    }

    /**
     * The same pages with Settings → Labels on "Words only" (5.8.76): no pictograms, so every button is at its widest.
     * Until then only the setting the app starts with (pictogram and word) was measured.
     */
    @Test
    fun everyPageWithWordsOnly() {
        ctx.getSharedPreferences("tiiny_remote", android.content.Context.MODE_PRIVATE).edit().putString("labels", "words").commit()
        val bad = pageFaults().filter { !it.startsWith("SEEN ") }.distinct()
        println("NarrowLayoutTest, words only, found ${bad.size}:\n" + bad.joinToString("\n") { "NARROWWORDS| $it" })
        assertEquals("Texts squeezed or cut on a narrow phone with Labels on Words only:\n" + bad.joinToString("\n"), 0, bad.size)
    }

    /** A button's words: its own text and description, and those of what is inside it. */
    private fun label(n: SemanticsNode): String {
        val parts = ArrayList<String>()
        fun walk(x: SemanticsNode) {
            words(x).takeIf { it.isNotBlank() }?.let { parts += it }
            x.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ")?.takeIf { it.isNotBlank() }?.let { parts += it }
            x.children.forEach { walk(it) }
        }
        walk(n)
        return parts.distinct().joinToString(" ").trim()
    }

    /** Buttons that open a menu or a window: a ▾, a button with a picture alone, or one of the words below. */
    private val openerWords = listOf("Change", "Bug reporter", "What's new", "Options", "More", "Types", "Sort", "Legend", "Telemetry", "Start settings", "Filter", "Advanced", "Set up", "Guide", "Help")
    private val opener = androidx.compose.ui.test.SemanticsMatcher("opens a menu or a window") { n ->
        if (n.config.getOrNull(SemanticsActions.OnClick) == null) return@SemanticsMatcher false
        val own = words(n)
        val all = label(n)
        all.isNotBlank() && all.length <= 60 && (all.trimEnd().endsWith("▾") || (own.isBlank() && n.children.none { words(it).isNotBlank() } && all.isNotBlank()) || openerWords.any { all.startsWith(it) })
    }

    /**
     * Menus and windows (5.8.44): on every page each button that opens one is pressed, and what opens is measured like
     * the page. Only what really opened something counts (another window on the screen). The page is started anew
     * after each, so nothing a button did stays.
     */
    @Test
    fun menusAndWindowsOnANarrowPhone() {
        val bad = ArrayList<String>()
        var opened = 0
        val pages = listOf(0 to "Models", 1 to "Create", 2 to "Chat", 3 to "Activity", 4 to "Settings", 5 to "Automate", 6 to "Gallery", 7 to "Translate", 8 to "Code", 9 to "Start", 10 to "Tests")
        for ((tab, name) in pages) {
            open(tab)
            val base = faults(name).map { it.substringAfter(": ") }.toSet()
            val labels = rule.onAllNodes(opener, useUnmergedTree = true).fetchSemanticsNodes().map { label(it) }
            var fresh = true
            for ((i, what) in labels.withIndex().take(40)) {
                if (!fresh) open(tab)
                fresh = true
                val nodes = rule.onAllNodes(opener, useUnmergedTree = true)
                val now = nodes.fetchSemanticsNodes()
                if (i >= now.size || label(now[i]) != what) continue // the page changed under us: skipped
                val rootsBefore = rule.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().size
                val ok = runCatching { nodes[i].performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle() }.isSuccess
                fresh = false
                if (!ok) continue
                val rootsAfter = runCatching { rule.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().size }.getOrDefault(0)
                if (rootsAfter <= rootsBefore) {
                    // Nothing opened and the page's buttons are as before: no need to start the page anew.
                    fresh = runCatching { rule.onAllNodes(opener, useUnmergedTree = true).fetchSemanticsNodes().map { label(it) } == labels }.getOrDefault(false)
                    continue
                }
                opened++
                bad += runCatching { faults("$name › ${what.take(30)}") }.getOrDefault(emptyList())
                    .filter { !it.startsWith("SEEN ") && it.substringAfter(": ") !in base }
            }
        }
        val found = bad.distinct()
        println("NarrowLayoutTest menus and windows: $opened opened, found ${found.size}:\n" + found.joinToString("\n") { "NARROWMENU| $it" })
        assertEquals("No menu or window was opened: the check looked at nothing", true, opened >= 10)
        assertEquals("Texts squeezed or cut in menus and windows on a narrow phone:\n" + found.joinToString("\n"), 0, found.size)
    }
}
