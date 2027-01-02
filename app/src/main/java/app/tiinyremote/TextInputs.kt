package app.tiinyremote

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation

/**
 * Every input window of the app (5.8.31): Material's own, with a ✕ at its end that clears it, in two taps (the first
 * turns it red, the second clears), whenever there is something to clear. The app's files use this one and not
 * Material's (inputs.py checks it), so a new input gets its ✕ without being thought of. An input that brings its own
 * sign at the end keeps that one; [clear] false: the caller shows the ✕ elsewhere (the long fields, at their foot).
 */
@Composable
fun OutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    clear: Boolean = true,
) {
    val x: @Composable (() -> Unit)? = trailingIcon
        ?: if (clear && enabled && !readOnly && value.isNotEmpty()) { { ClearX(true, { onValueChange("") }) } } else null
    androidx.compose.material3.OutlinedTextField(
        value = value, onValueChange = onValueChange, modifier = modifier, enabled = enabled, readOnly = readOnly, textStyle = textStyle,
        label = label, placeholder = placeholder, leadingIcon = leadingIcon, trailingIcon = x, supportingText = supportingText, isError = isError,
        visualTransformation = visualTransformation, keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
        singleLine = singleLine, maxLines = maxLines, minLines = minLines,
    )
}

/** The same for an input that keeps its cursor's place itself; its ✕ is the caller's (it must reset the place too). */
@Composable
fun OutlinedTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
) {
    androidx.compose.material3.OutlinedTextField(
        value = value, onValueChange = onValueChange, modifier = modifier, enabled = enabled, readOnly = readOnly, textStyle = textStyle,
        label = label, placeholder = placeholder, leadingIcon = leadingIcon, trailingIcon = trailingIcon, supportingText = supportingText, isError = isError,
        visualTransformation = visualTransformation, keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
        singleLine = singleLine, maxLines = maxLines, minLines = minLines,
    )
}

/**
 * Saves a text with the screen only while it's short (5.8.41). Android's saved state holds about 1 MB for the whole
 * app: a long document's translation in it crashed the app as it went to the background. A long text is kept in
 * memory under [key] instead: it's still there after turning the phone, and gone only if Android ends the app.
 */
fun longTextSaver(key: String): Saver<MutableState<String?>, String> = Saver(
    save = { st ->
        val v = st.value
        when {
            v == null -> { LongTexts.held.remove(key); "N" }
            v.length <= LongTexts.SHORT -> { LongTexts.held.remove(key); "S$v" }
            else -> { LongTexts.held[key] = v; "H" }
        }
    },
    restore = { saved ->
        mutableStateOf(when (saved.firstOrNull()) { 'S' -> saved.drop(1); 'H' -> LongTexts.held[key]; else -> null })
    },
)

object LongTexts {
    const val SHORT = 50_000
    val held = java.util.concurrent.ConcurrentHashMap<String, String>()
}
