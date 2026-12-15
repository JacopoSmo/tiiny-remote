package app.tiinyremote

import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * The message box keeps the cursor while you type (reported on 5.8.36, a tall phone with an on-screen keyboard: in
 * Chat and Code the keyboard closed at the first character). Typed one character at a time, as a keyboard does.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class MessageBoxTest {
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

    private fun texts(n: androidx.compose.ui.semantics.SemanticsNode): List<String> =
        listOfNotNull(
            n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString(" ") { it.text },
            n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)?.joinToString(" "),
            n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag),
        ) + n.children.flatMap { texts(it) }

    private fun typeInto(tab: Int) {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        // Not a first start: the welcome tour would open in front of the page and take the cursor itself.
        ctx.getSharedPreferences("nav", android.content.Context.MODE_PRIVATE).edit().putInt("last_tab", tab).putBoolean("tour_seen", true).commit()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitForIdle()
        // The message box is the last input on the page.
        val box = rule.onAllNodes(hasSetTextAction()).onLast()
        box.performClick()
        rule.waitForIdle()
        box.assertIsFocused()
        val idBefore = box.fetchSemanticsNode().id
        println("MessageBoxTest: box #$idBefore focused before typing")
        for (ch in listOf("H", "i", " ", "x")) {
            rule.onAllNodes(hasSetTextAction()).onLast().performTextInput(ch)
            rule.waitForIdle()
            val focused = rule.onAllNodes(androidx.compose.ui.test.isFocused(), useUnmergedTree = true).fetchSemanticsNodes()
            val boxFocused = rule.onAllNodes(hasSetTextAction()).onLast().fetchSemanticsNode().config
                .getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Focused) == true
            if (!boxFocused) throw AssertionError("After typing '$ch' the message box lost the cursor. Focused now: " +
                (if (focused.isEmpty()) "nothing" else focused.joinToString(" | ") { n -> "#${n.id} at ${n.boundsInRoot} texts=${texts(n)} parent=${n.parent?.let { texts(it).take(6) }}" }) +
                " ; roots: " + rule.onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes().size +
                " ; box at " + rule.onAllNodes(hasSetTextAction()).onLast().fetchSemanticsNode().let { "#${it.id} ${it.boundsInRoot}" } +
                " ; inputs on the page: " + rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().joinToString(" | ") { n -> "#${n.id} ${n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.EditableText)}" })
        }
    }

    @Test @Config(qualifiers = "w400dp-h900dp") fun chatTall() = typeInto(2)
    @Test @Config(qualifiers = "w400dp-h900dp") fun codeTall() = typeInto(8)
    @Test @Config(qualifiers = "w400dp-h420dp") fun chatSquare() = typeInto(2)
    @Test @Config(qualifiers = "w400dp-h420dp") fun codeSquare() = typeInto(8)
}
