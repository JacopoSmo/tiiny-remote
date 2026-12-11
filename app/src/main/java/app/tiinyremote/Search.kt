package app.tiinyremote

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/**
 * 🔍 Search, the same everywhere (Chat, History, Code, Automate, Activity): a button that opens a field with the
 * keyboard up; ✕ or Back closes it and clears the search.
 */
object Find {
    /** Every word of [q] in [text] (case ignored); a blank search matches everything. */
    fun matches(text: String?, q: String): Boolean {
        val words = q.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return true
        val t = text?.lowercase() ?: return false
        return words.all { it in t }
    }

    /** Every word of [q] somewhere in [texts] together. */
    fun matchesAny(q: String, vararg texts: String?) = matches(texts.filterNotNull().joinToString("\n"), q)
}

@Composable
fun SearchButton(note: String = "Find words on this page", onClick: () -> Unit) {
    TextButton(onClick = onClick) { BtnLabel("Search", Icons.Filled.Search, note = note) }
}

/** The open search: the field, then [trailing] (e.g. "↑ ↓ 2 of 7"), then ✕. */
@Composable
fun SearchField(
    query: String, onQuery: (String) -> Unit, onClose: () -> Unit, hint: String = "Search",
    modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {},
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    BackHandler { onClose() }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            query, onQuery, singleLine = true,
            placeholder = { Text(hint) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            textStyle = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f).focusRequester(focus),
        )
        trailing()
        TextButton(onClick = onClose, modifier = Modifier.hint("Close the search").then(Modifier.semantics { contentDescription = "Close the search" })) { Text("✕") }
    }
}

/** "↑ ↓ 2 of 7": steps through the matches of a search ([at] counts from 0). */
@Composable
fun MatchStepper(count: Int, at: Int, onStep: (Int) -> Unit) {
    if (count == 0) { Text("none", style = MaterialTheme.typography.labelMedium); return }
    TextButton(onClick = { onStep((at - 1 + count) % count) }, modifier = Modifier.hint("Previous match").then(Modifier.semantics { contentDescription = "Previous match" })) { Text("↑") }
    Text("${at + 1} of $count", style = MaterialTheme.typography.labelMedium)
    TextButton(onClick = { onStep((at + 1) % count) }, modifier = Modifier.hint("Next match").then(Modifier.semantics { contentDescription = "Next match" })) { Text("↓") }
}

/**
 * For a list's count line while a search narrows it (5.8.28): " · search: "X"". A search left in a field that's out
 * of sight (scrolled away, or closed with its text kept) hid most of the list without a word.
 */
fun searchNote(query: String) = if (query.isBlank()) "" else " · search: \"${query.trim().take(24)}\""

/** ✕ beside the count line: ends the search from there. Nothing while there is none. */
@Composable
fun ClearSearch(query: String, onClear: () -> Unit) {
    if (query.isBlank()) return
    TextButton(onClick = onClear, modifier = Modifier.hint("Clear the search").then(Modifier.semantics { contentDescription = "Clear the search" })) { Text("✕") }
}
