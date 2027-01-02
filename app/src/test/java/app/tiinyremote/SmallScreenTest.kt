package app.tiinyremote

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** Windows and rows on a square screen (the Unihertz Titan 2's shape): what must stay on it does. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h400dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // texts measured with their real widths
@ConscryptMode(ConscryptMode.Mode.OFF)
class SmallScreenTest {
    @get:Rule val rule = createEmptyComposeRule()

    /** One for all: what is shown next takes the place of what was shown before. */
    private val activity by lazy { Robolectric.buildActivity(ComponentActivity::class.java).setup().get() }

    private fun show(what: @Composable () -> Unit) {
        activity.setContent { AppTheme { what() } }
        rule.waitForIdle()
    }

    private fun bottom(n: SemanticsNode) = n.positionInRoot.y + n.size.height

    /** The Tests page's guide has the most steps (5.9.5: its long ones split), and its text takes the height that is left. */
    @Test
    fun everyStepOfTheLongestGuideFitsASquareScreen() {
        val steps = (0..11).map { pageGuide(it).second }.maxBy { it.size }
        show { GuideOverlay("Tests", steps) {} }
        val height = rule.onAllNodes(isRoot()).fetchSemanticsNodes().maxOf { it.size.height }
        for ((i, s) in steps.withIndex()) {
            val last = i == steps.lastIndex
            val next = rule.onNode(hasText(if (last) "Done" else "Next") and hasClickAction())
            val n = next.fetchSemanticsNode()
            assertTrue("Step ${i + 1}: its button ends at ${bottom(n)} of $height", bottom(n) <= height)
            // The step's title is on the screen, and its text has room to be read (it scrolls).
            val title = rule.onAllNodes(hasText(s.title), useUnmergedTree = true).fetchSemanticsNodes().first()
            assertTrue("Step ${i + 1}: its title is cut", title.boundsInRoot.height >= title.size.height - 1 && title.positionInRoot.y >= 0)
            val text = rule.onAllNodes(hasText(s.text.drop(3).take(30), substring = true), useUnmergedTree = true).fetchSemanticsNodes().maxBy { it.size.height }
            val seen = text.boundsInRoot.height
            assertTrue("Step ${i + 1}: $seen of its text's ${text.size.height} can be seen", seen >= minOf(80f, text.size.height.toFloat()))
            if (!last) { next.performClick(); rule.waitForIdle() }
        }
    }

    /** As many dots as steps, each wide enough to be seen and tapped. */
    @Test
    fun theDotsOfAGuideKeepTheirWidth() {
        for (steps in (0..11).map { pageGuide(it).second }) {
            show { androidx.compose.runtime.key(steps) { GuideOverlay("Page", steps) {} } }
            val dots = rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().filter { it.size.height == 32 && it.size.width <= 14 }
            assertEquals(steps.size, dots.size)
            assertTrue("${steps.size} steps: a dot has ${dots.minOf { it.size.width }}", dots.all { it.size.width >= 8 })
        }
    }

    /** Explanations off hides what a switch does, never how it stands. */
    @Test
    fun aSwitchSaysHowItStandsWithoutExplanations() {
        for (explain in listOf(true, false)) {
            show {
                CompositionLocalProvider(LocalUi provides UiPrefs(explain = explain)) {
                    Column { SettingSwitch("Gaps", "What it does.", false, state = "3 open.") {} }
                }
            }
            rule.onNodeWithText("Gaps").fetchSemanticsNode()
            rule.onNodeWithText("3 open.").fetchSemanticsNode()
            assertEquals(if (explain) 1 else 0, rule.onAllNodes(hasText("What it does.")).fetchSemanticsNodes().size)
        }
    }
}
