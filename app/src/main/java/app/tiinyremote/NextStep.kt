package app.tiinyremote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

/**
 * An error with the likely next step as a button: the System test for a Tiiny that can't be reached, Settings for a
 * refused key, Models for a model that isn't loaded, Activity for a busy Tiiny, an NPU fault or a locked Tiiny.
 */
object NextStep {
    /** A button's label and where it goes (a Nav request). */
    data class Step(val label: String, val go: String)

    fun of(error: String): List<Step> {
        val e = error.lowercase()
        val out = ArrayList<Step>()
        if (Regex("unreachable|couldn't reach|can't reach|can't be reached|couldn't be reached|not reached|couldn't find|failed to connect|connection (refused|reset|lost)|timed? ?out|no route|network is unreachable|vpn").containsMatchIn(e))
            out += Step("🩺 System test", "systemtest")
        if (Regex("\\b(401|403)\\b|api key|unauthori[sz]ed|refused \\(http").containsMatchIn(e)) out += Step("$SIGN_SETTINGS Settings", "settings")
        if (Regex("not loaded|no (chat )?model (is )?(loaded|running)|load (it|the model) first|isn't loaded").containsMatchIn(e)) out += Step("$SIGN_MODELS Models", "models")
        if (Regex("npu fault|\\bbusy\\b|150004|another model (is )?loading|already working|\\blocked\\b|unlock").containsMatchIn(e))
            out += Step("$SIGN_ACTIVITY Activity", "activity") // the log, NPU faults and Unlock are there
        if (Regex("plain http").containsMatchIn(e)) out += Step("$SIGN_SETTINGS Settings", "settings")
        return out.distinctBy { it.go }.take(3)
    }
}

/** The next steps for [error], as buttons, and 🔬 Analyse (the last minutes of the log, explained in a new chat). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NextStepButtons(error: String, analyse: Boolean = true) {
    if (error.isBlank()) return
    // 🔬 Analyse reads the last minutes of the log: only for an error that just happened.
    val steps = NextStep.of(error) + listOfNotNull(NextStep.Step("🔬 Analyse", "analyse").takeIf { analyse })
    if (steps.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.tight)) {
        for (s in steps) TextButton(onClick = { Nav.request.value = s.go }, modifier = androidx.compose.ui.Modifier.hint(if (s.go == "analyse") "A model looks into the last minutes of the log, in a new chat" else "Opens the page where this is set right")) { SignText("$SIGN_LINK " + s.label) }
    }
}
