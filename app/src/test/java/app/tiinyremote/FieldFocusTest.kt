package app.tiinyremote

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * An input keeps the cursor at the first character (5.8.41). What lost it in Chat and Code: a sign handed to the app's
 * input only once there is text ("trailingIcon = if (…) {…} else null"), which built the input anew: the cursor went
 * to the first button on the page and the keyboard closed. The two ways that keep it are checked here (a button
 * stands before the input: alone, an input that loses the cursor gets it straight back and the fault doesn't show).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class FieldFocusTest {
    @get:Rule val rule = createEmptyComposeRule()

    private fun type(fixedSlot: Boolean) {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent {
            var v by remember { mutableStateOf("") }
            AppTheme {
                Column {
                    IconButton(onClick = {}) { Text("first") }
                    Row {
                        IconButton(onClick = {}, modifier = Modifier.hint("Attach")) { Text("+") }
                        if (fixedSlot) OutlinedTextField(v, { v = it }, modifier = Modifier.weight(1f), trailingIcon = { if (v.isNotEmpty()) ClearX(true, { v = "" }) })
                        else OutlinedTextField(v, { v = it }, modifier = Modifier.weight(1f))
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

    @Test fun theInputsOwnSignKeepsTheCursor() = type(fixedSlot = false)
    @Test fun aFixedSlotForTheSignKeepsTheCursor() = type(fixedSlot = true)

    /** The losing way stays out of the app: no input is handed a sign under a condition. */
    @Test
    fun noSignHandedInOnlyWithText() {
        val src = listOf(java.io.File("src/main/java"), java.io.File("app/src/main/java")).first { it.isDirectory }
        val found = src.walkTopDown().filter { it.extension == "kt" }.flatMap { f ->
            f.readLines().mapIndexedNotNull { i, l ->
                val code = l.substringBefore("//").trim()
                if (!code.startsWith("*") && Regex("""\b(trailingIcon|leadingIcon)\s*=\s*if\s*\(""").containsMatchIn(code)) "${f.name}:${i + 1}" else null
            }
        }.toList()
        assertEquals("A sign handed to an input only under a condition builds the input anew when it comes (the cursor is lost). " +
            "Leave the ✕ to the app's input, or pass a fixed slot: trailingIcon = { if (…) … }", emptyList<String>(), found)
    }
}
