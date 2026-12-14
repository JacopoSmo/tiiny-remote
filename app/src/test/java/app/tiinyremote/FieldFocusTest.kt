package app.tiinyremote

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.onPreviewKeyEvent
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
                "own" -> OutlinedTextField(v, { v = it }) // the app's own, with its ✕
                // With another control before the input (alone, an input that loses the cursor gets it straight back).
                "p1", "p2", "p3", "p4", "p5", "p6", "p7" -> androidx.compose.foundation.layout.Column {
                    androidx.compose.material3.IconButton(onClick = {}) { Text("first") }
                    val btn: @androidx.compose.runtime.Composable () -> Unit = { androidx.compose.material3.IconButton(onClick = {}) { Text("x") } }
                    when (kind) {
                        "p1" -> androidx.compose.material3.OutlinedTextField(v, { v = it })
                        "p2" -> androidx.compose.material3.OutlinedTextField(v, { v = it }, placeholder = { Text("Message") })
                        "p3" -> androidx.compose.material3.OutlinedTextField(v, { v = it }, trailingIcon = if (v.isNotEmpty()) x else null)
                        "p4" -> androidx.compose.material3.OutlinedTextField(v, { v = it }, trailingIcon = if (v.isNotEmpty()) btn else null)
                        "p5" -> androidx.compose.material3.OutlinedTextField(v, { v = it }, trailingIcon = { if (v.isNotEmpty()) btn() })
                        "p6" -> androidx.compose.material3.OutlinedTextField(v, { v = it }, maxLines = 5)
                        else -> OutlinedTextField(v, { v = it }) // the app's own: its ✕ comes with the text
                    }
                }
                "r1", "r2", "r3", "r4", "r5", "r6" -> {
                    val body: @androidx.compose.runtime.Composable () -> Unit = {
                        androidx.compose.foundation.layout.Column {
                            androidx.compose.material3.IconButton(onClick = {}) { Text("first") }
                            if (kind == "r2") OutlinedTextField(v, { v = it }, trailingIcon = if (v.isNotEmpty()) { { ClearX(true, { v = "" }) } } else null)
                            else androidx.compose.foundation.layout.Row {
                                androidx.compose.material3.IconButton(onClick = {}, modifier = if (kind == "r3") androidx.compose.ui.Modifier else androidx.compose.ui.Modifier.hint("Attach")) { Text("+") }
                                when (kind) {
                                    "r5" -> OutlinedTextField(v, { v = it }, modifier = androidx.compose.ui.Modifier.weight(1f))
                                    "r6" -> OutlinedTextField(v, { v = it }, modifier = androidx.compose.ui.Modifier.weight(1f), trailingIcon = { if (v.isNotEmpty()) ClearX(true, { v = "" }) })
                                    else -> OutlinedTextField(v, { v = it },
                                        modifier = if (kind == "r4") androidx.compose.ui.Modifier else androidx.compose.ui.Modifier.weight(1f),
                                        trailingIcon = if (v.isNotEmpty()) { { ClearX(true, { v = "" }) } } else null)
                                }
                            }
                        }
                    }
                    if (kind == "r1") body() else AppTheme { body() }
                }
                // The message row, piece by piece (5.8.41): which piece takes the cursor away?
                else -> AppTheme {
                    androidx.compose.foundation.layout.Column {
                        androidx.compose.material3.IconButton(onClick = {}) { Text("first") }
                        androidx.compose.foundation.layout.Row {
                            androidx.compose.material3.IconButton(onClick = {}, modifier = androidx.compose.ui.Modifier.hint("Attach")) { Text("+") }
                            OutlinedTextField(
                                v, { v = it }, placeholder = { Text("Message") }, maxLines = 5,
                                modifier = androidx.compose.ui.Modifier.weight(1f).then(
                                    if ("key" in kind) androidx.compose.ui.Modifier.onPreviewKeyEvent { false } else androidx.compose.ui.Modifier),
                                trailingIcon = if (v.isNotEmpty()) { { ClearX(true, { v = "" }) } } else null,
                            )
                            if ("edit" in kind) androidx.compose.material3.IconButton(onClick = {}, enabled = v.isNotBlank(),
                                modifier = androidx.compose.ui.Modifier.hint("Improve").then(androidx.compose.ui.Modifier.whyOff(off(v.isBlank() to "Type first.")))) { Text("e") }
                            if ("swap" in kind) {
                                if (v.isBlank()) androidx.compose.material3.IconButton(onClick = {}) { Text("mic") }
                                else androidx.compose.material3.Button(onClick = {}) { BtnLabel("Send", symbol = "▶", note = "Send it") }
                            }
                            if ("send" in kind) androidx.compose.material3.Button(onClick = {}, enabled = v.isNotBlank(),
                                modifier = androidx.compose.ui.Modifier.whyOff(off(v.isBlank() to "Type first."))) { BtnLabel("Send", symbol = "▶", note = "Send it") }
                        }
                    }
                }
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
    @Test fun afterAButtonBare() = type("p1")
    @Test fun afterAButtonPlaceholder() = type("p2")
    @Test fun afterAButtonTextSignComes() = type("p3")
    @Test fun afterAButtonButtonSignComes() = type("p4")
    @Test fun afterAButtonButtonSignInAFixedSlot() = type("p5")
    @Test fun afterAButtonFiveLines() = type("p6")
    @Test fun afterAButtonAppsOwn() = type("p7")
    @Test fun rowWithoutTheTheme() = type("r1")
    @Test fun themeNoRow() = type("r2")
    @Test fun rowWithoutTheNoteOnItsNeighbour() = type("r3")
    @Test fun rowWithoutWeight() = type("r4")
    @Test fun rowWithTheInputsOwnSign() = type("r5")
    @Test fun rowWithAFixedSlotForTheSign() = type("r6")
    @Test fun rowPlain() = type("row")
    @Test fun rowWithKeyWatch() = type("row key")
    @Test fun rowWithImproveGreyed() = type("row edit")
    @Test fun rowWithMicBecomingSend() = type("row swap")
    @Test fun rowWithSendGreyed() = type("row send")
}
