package app.tiinyremote

import androidx.compose.ui.graphics.luminance
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.layout.size
import androidx.compose.ui.input.key.key
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// Code's file editor, code in colours, and the lines a step changed.

/** A file to read or edit yourself ("" = a new one, named here). */
@Composable
internal fun FileEditor(cv: CodeViewModel, path: String, onClose: () -> Unit) {
    val original = remember(path) { if (path.isEmpty()) "" else cv.read(path) }
    var name by remember(path) { mutableStateOf(path) }
    var text by remember(path) { mutableStateOf(original ?: "") }
    val toClipboard = copier()
    // A file that looks secret (.env, a key, a token or password in it): no screenshots while it's open (5.8.22).
    val secret = remember(name, text) { SecretFiles.looksSecret(name, text) }
    SecureWhile(secret)
    // Unsaved edits aren't dropped by a tap beside the window, ✕ or Back (5.8.31): asked first.
    var askLeave by remember { mutableStateOf(false) }
    val leave = { if (text != (original ?: "")) askLeave = true else onClose() }
    if (askLeave) ScaledAlertDialog(
        onDismissRequest = { askLeave = false },
        title = { Text("Close without saving?") },
        text = { Text("What you changed in this file isn't saved yet.") },
        confirmButton = { DangerButton("Discard changes", onClick = { askLeave = false; onClose() }, note = "Close the file; your changes are lost") },
        dismissButton = { TextButton(onClick = { askLeave = false }) { BtnLabel("Keep editing", symbol = "✕", note = "Back to the file, nothing is lost") } },
    )
    ScaledAlertDialog(
        onDismissRequest = leave,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
        modifier = Modifier.fillMaxWidth(0.96f),
        title = { ClosableTitle(leave) { Text(if (path.isEmpty()) "New file" else path, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                if (path.isEmpty()) OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Path, e.g. index.html or src/app.py") })
                if (original == null && path.isNotEmpty()) {
                    Text("This isn't a text file, so it can't be shown here.")
                } else {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp, max = Most.list),
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    )
                }
            }
        },
        confirmButton = {
            // A–Z (5.8.111): Copy, Delete, Save.
            if (path.isNotEmpty() && original != null) TextButton(onClick = { toClipboard(text) }) { BtnLabel("Copy", symbol = "⧉", note = "Copy the file's text") }
            if (path.isNotEmpty()) DangerButton("Delete", onClick = { cv.delete(path); onClose() }, twice = true, note = "Delete this file from the project; tap twice")
            if (original != null || path.isEmpty()) TextButton(
                onClick = { if (cv.write(name, text, isNew = path.isEmpty())) onClose() },
                enabled = name.isNotBlank() && (path.isEmpty() || text != original), modifier = Modifier.whyOff(off(name.isBlank() to "Give the file a name.", (path.isNotEmpty() && text == original) to "Nothing changed yet.")),
            ) { BtnLabel("Save", symbol = "✓", note = "Write the file into the project") }
        },
    )
}

/** ⤶ Wrap as kept: on unless switched off ("off"; before 5.8.162 off was kept as "", as never chosen is). */
internal fun wrapOn(kept: String) = kept != "off"

/**
 * [code] with its parts coloured by what they are (5.8.160, [CodeColours]): the language's own words, quoted texts,
 * comments and numbers, in colours for a dark or a light page. One colour, as before, for a language not known.
 */
@Composable
internal fun codeColoured(code: String, lang: String): AnnotatedString {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return remember(code, lang, dark) {
        val spans = CodeColours.spans(code, lang)
        if (spans.isEmpty()) AnnotatedString(code) else androidx.compose.ui.text.buildAnnotatedString {
            append(code)
            for (s in spans) addStyle(androidx.compose.ui.text.SpanStyle(color = codeColour(s.kind, dark)), s.start, s.end)
        }
    }
}

/** The colour of a part of code: purple for the language's words, green for texts, grey for comments, orange for numbers. */
internal fun codeColour(kind: CodeColours.Kind, dark: Boolean): androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color(
    when (kind) {
        CodeColours.Kind.KEYWORD -> if (dark) 0xFFC792EA else 0xFF7B1FA2
        CodeColours.Kind.STRING -> if (dark) 0xFFC3E88D else 0xFF2E7D32
        CodeColours.Kind.COMMENT -> if (dark) 0xFF8B949E else 0xFF6B7280
        CodeColours.Kind.NUMBER -> if (dark) 0xFFF78C6C else 0xFFC2410C
    },
)

/**
 * A change line by line (5.8.160): each line's number first ("-12" gone, "+12" new, "12" unchanged), lines gone on
 * red, new ones on green, "⋯" where unchanged lines are folded away. [lang] (a word of [CodeColours.langOf]): the
 * language whose colours the lines get; "" for none. [wrap] (the ⤶ chip): long lines go on under
 * themselves, beside the numbers; off, the whole scrolls sideways.
 */
@Composable
internal fun DiffLines(lines: List<EditDiff.Line>, wrap: Boolean, lang: String = "", modifier: Modifier = Modifier) {
    val width = remember(lines) { (lines.maxOfOrNull { EditDiff.label(it).length } ?: 1) }
    val red = MaterialTheme.colorScheme.error
    val green = StatusColours.now.good
    androidx.compose.foundation.lazy.LazyColumn(modifier.heightIn(max = Most.list).then(if (wrap) Modifier else Modifier.horizontalScroll(rememberScrollState()))) {
        items(lines.size) { i ->
            val l = lines[i]
            val tint = when (l.kind) { '-' -> red; '+' -> green; else -> null }
            Row((if (wrap) Modifier.fillMaxWidth() else Modifier).background(tint?.copy(alpha = 0.14f) ?: androidx.compose.ui.graphics.Color.Transparent)) {
                Text(
                    EditDiff.label(l).padStart(width) + " ", softWrap = false,
                    fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = tint ?: MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    // Coloured by what its parts are, each line by itself ([codeColoured]).
                    if (l.kind == '…') AnnotatedString("") else codeColoured(l.text, lang), softWrap = wrap, modifier = if (wrap) Modifier.weight(1f) else Modifier,
                    fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                    color = if (l.kind == ' ') MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}
