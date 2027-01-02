package app.tiinyremote

import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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

/**
 * Screen tests: the app opened as on a phone and its menus read back, so an order that slips (A to Z, the groups in
 * Chat's options) shows in CI, not on the phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF) // as in StartTest: no Conscrypt native library on the test machine
class ScreenTest {
    @get:Rule val rule = createEmptyComposeRule()
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(ctx)
    }

    @After
    fun tearDown() {
        scenario?.close()
    }

    private fun open(tab: Int) {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        ctx.getSharedPreferences("nav", android.content.Context.MODE_PRIVATE).edit().putInt("last_tab", tab).commit()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitForIdle()
    }

    private fun textOf(n: SemanticsNode): String =
        (n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text } ?: "") + " " +
            (n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ") ?: "")

    /** Every text under [n], in screen order (each node once). */
    private fun texts(n: SemanticsNode): List<String> =
        listOf(textOf(n).trim()).filter { it.isNotEmpty() } + n.children.flatMap { texts(it) }

    /** The open menu's lines. */
    private fun menu(): List<String> {
        rule.waitForIdle()
        return rule.onAllNodes(isPopup()).fetchSemanticsNodes().flatMap { root -> root.children.flatMap { texts(it) } }
    }

    /** Which of [want] show in [lines], in the order they show (each the first line holding it). */
    private fun orderOf(lines: List<String>, want: List<String>): List<String> =
        want.mapNotNull { w -> lines.indexOfFirst { w in it }.takeIf { it >= 0 }?.let { it to w } }.sortedBy { it.first }.map { it.second }

    @Test
    @Config(qualifiers = "w400dp-h420dp") // square: Chat's options are one menu
    fun chatOptionsInGroups() {
        open(2)
        rule.onNodeWithTag("chat_options").performClick()
        val lines = menu()
        val want = listOf("Can make things", "Encrypt", "Helper", "Keep chat model", "Read answers aloud", "Suggestions", "Web search", "Mode", "Thinking", "New chat", "Search", "Share", "Summarise")
        assertEquals("Chat options as shown: $lines", want, orderOf(lines, want))
    }

    @Test
    @Config(qualifiers = "w400dp-h800dp") // tall: Chat's options are a row of chips
    fun chatChipsInGroups() {
        open(2)
        val row = rule.onNodeWithTag("chat_options_row").fetchSemanticsNode()
        val lines = row.children.flatMap { texts(it) }
        // Helper and Search show only with a helper model and a chat that has messages: not on a fresh app.
        val want = listOf("Can make things", "Encrypt", "Keep chat model", "Read answers aloud", "Suggestions", "Web search", "Mode", "Thinking", "New chat", "Share", "Summarise")
        assertEquals("Chat chips as shown: $lines", want, orderOf(lines, want))
    }

    /** 5.9.4: on a tall phone "Read answers aloud" wasn't there at all; its chip keeps the one setting of all chats. */
    @Test
    @Config(qualifiers = "w400dp-h800dp")
    fun readAnswersAloudOnATallPhone() {
        open(2)
        fun kept(): String {
            var v = ""
            scenario!!.onActivity { v = androidx.lifecycle.ViewModelProvider(it)[StudioViewModel::class.java].setting(ReadLive.SETTING, "0") }
            return v
        }
        assertEquals("0", kept())
        rule.onNodeWithText("Read answers aloud", substring = true).performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals("1", kept())
    }

    @Test
    @Config(qualifiers = "w400dp-h800dp")
    fun attachMenuAtoZ() {
        open(2)
        rule.onNodeWithContentDescription("Attach an image or a file").performClick()
        val lines = menu()
        val want = listOf("Camera", "Files", "Gallery", "Photos")
        assertEquals("Attach menu as shown: $lines", want, orderOf(lines, want))
    }

    /** In a row that scrolls sideways (chips): its buttons may go past the edge on purpose. */
    private fun inSideScroll(n: SemanticsNode): Boolean {
        var p: SemanticsNode? = n.parent
        while (p != null) {
            if (p.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange) != null) return true
            p = p.parent
        }
        return false
    }

    /** On a narrow phone with big text (5.8.22: a slab phone pushed Activity's Share and Clear off the screen), no button ends past the screen's edge. */
    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun narrowScreenKeepsButtonsOnScreen() {
        org.robolectric.RuntimeEnvironment.setFontScale(1.3f)
        for (tab in listOf(0, 2)) {
            open(tab)
            val roots = rule.onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes()
            val width = roots.maxOf { it.size.width }.toFloat()
            // Unclipped: where the button really ends (boundsInRoot is cut at the screen's edge).
            val off = rule.onAllNodes(androidx.compose.ui.test.hasClickAction()).fetchSemanticsNodes()
                .filter { n -> n.size.width > 0 && n.positionInRoot.x + n.size.width > width + 1 && !inSideScroll(n) }
                .map { n -> textOf(n).trim() + " ends at ${n.positionInRoot.x + n.size.width} of $width" }
            assertEquals("Tab $tab: buttons past the screen's edge: $off", emptyList<String>(), off)
            scenario?.close()
        }
    }
}
