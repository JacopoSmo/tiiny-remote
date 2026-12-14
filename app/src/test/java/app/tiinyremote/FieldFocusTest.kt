package app.tiinyremote

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Narrows down the message box losing the cursor at the first character (MessageBoxTest): one input alone, with the
 * sign at its end coming only once there is text (as the message boxes have it), always there, or not at all.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class FieldFocusTest {
    @get:Rule val rule = createEmptyComposeRule()

    private fun type(kind: String) {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent {
            var v by remember { mutableStateOf("") }
            val x: @androidx.compose.runtime.Composable () -> Unit = { Text("x") }
            when (kind) {
                "comes" -> androidx.compose.material3.OutlinedTextField(v, { v = it }, trailingIcon = if (v.isNotEmpty()) x else null)
                "always" -> androidx.compose.material3.OutlinedTextField(v, { v = it }, trailingIcon = { if (v.isNotEmpty()) Text("x") })
                "none" -> androidx.compose.material3.OutlinedTextField(v, { v = it })
                else -> OutlinedTextField(v, { v = it }) // the app's own, with its ✕
            }
        }
        rule.waitForIdle()
        val box = rule.onNode(hasSetTextAction())
        box.performClick()
        rule.waitForIdle()
        box.assertIsFocused()
        box.performTextInput("H")
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).assertIsFocused()
    }

    @Test fun signComesWithText() = type("comes")
    @Test fun signAlwaysThere() = type("always")
    @Test fun noSign() = type("none")
    @Test fun appsOwnInput() = type("own")
}
