package app.tiinyremote

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

/**
 * Folders in the Gallery (5.8.122, decided 27 Dec 2026): groups of your own, like folders on a computer. An entry is
 * in one folder or in none; "All" shows everything; the kinds, the search and the headings by day work inside a
 * folder. Removing a folder never removes what is in it. They are called folders, not groups: "No groups" is
 * already the Gallery's word for a list without date headings.
 */
object GalleryFolders {
    const val MOST_LETTERS = 30
    /** The filter's value for entries in no folder (a folder's name can't be this: names are trimmed and not blank). */
    const val NONE = " "

    /** Names without blanks and doubles (a name differing only in capitals is the same folder), A to Z. */
    fun sorted(names: List<String>): List<String> = names.map { it.trim() }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }.sortedBy { it.lowercase() }

    /** A typed name as it is kept: trimmed, one line, at most [MOST_LETTERS] letters. */
    fun clean(typed: String): String = typed.replace(Regex("\\s+"), " ").trim().take(MOST_LETTERS).trim()

    /** Why [typed] can't be a new folder's name beside [existing] (renaming [renaming] to itself in other capitals is fine); null: it can. */
    fun whyNot(typed: String, existing: List<String>, renaming: String? = null): String? {
        val name = clean(typed)
        return when {
            name.isBlank() -> "Give the folder a name."
            existing.any { it.equals(name, true) && !it.equals(renaming, true) } -> "A folder with this name exists already."
            else -> null
        }
    }

    /** The folder a picker shows from what was [kept] ("" every folder): one that is gone since counts as every folder. */
    fun picked(kept: String, folders: List<String>): String? = when {
        kept == NONE -> NONE
        kept.isNotBlank() && kept in folders -> kept
        else -> null
    }

    /** Does an entry in [folder] show under the chosen [filter]? (null: every folder; [NONE]: only entries in no folder.) */
    fun shows(filter: String?, folder: String): Boolean = when (filter) {
        null -> true
        NONE -> folder.isBlank()
        else -> folder == filter
    }

    fun moved(n: Int, folder: String) = if (folder.isBlank()) "${count(n, "item")} taken out of ${if (n == 1) "its folder" else "their folders"}." else "${count(n, "item")} moved to \"$folder\"."
    fun removed(name: String, inside: Int) = "Folder \"$name\" removed" + (if (inside > 0) "; its ${count(inside, "item")} ${if (inside == 1) "is" else "are"} in no folder now." else ".")
}

/** The Gallery's folders, for the screen. */
fun StudioViewModel.newFolder(typed: String): String? {
    val name = GalleryFolders.clean(typed)
    if (GalleryFolders.whyNot(name, store.folders()) != null) return null
    store.addFolder(name)
    _folders.value = store.folders()
    return name
}

fun StudioViewModel.moveToFolder(entries: List<ResultEntry>, folder: String) {
    if (entries.isEmpty()) return
    store.moveTo(entries.map { it.id }.toSet(), folder)
    _results.value = store.all()
    _folders.value = store.folders()
    note(GalleryFolders.moved(entries.size, folder))
}

fun StudioViewModel.renameFolder(old: String, typed: String): String? {
    val name = GalleryFolders.clean(typed)
    if (name == old) return old
    if (GalleryFolders.whyNot(name, store.folders(), renaming = old) != null) return null
    store.renameFolder(old, name)
    _results.value = store.all()
    _folders.value = store.folders()
    return name
}

fun StudioViewModel.removeFolder(name: String) {
    val inside = store.removeFolder(name)
    _results.value = store.all()
    _folders.value = store.folders()
    note(GalleryFolders.removed(name, inside))
}

/** Asks for a folder's name: a new folder ([old] null) or a new name for [old]. Says why a name can't be taken. */
@Composable
internal fun FolderNameDialog(old: String?, existing: List<String>, onClose: () -> Unit, onDone: (String) -> Unit) {
    var name by remember(old) { mutableStateOf(old.orEmpty()) }
    val why = GalleryFolders.whyNot(name, existing, renaming = old)
    ScaledAlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (old == null) "New folder" else "Rename folder") },
        text = {
            Column {
                OutlinedTextField(value = name, onValueChange = { name = it.take(GalleryFolders.MOST_LETTERS) }, singleLine = true, label = { Text("Name") })
                Explain(if (old == null) "A folder of your own in the Gallery. An item is in one folder or in none; removing a folder never removes what is in it."
                    else "What is in the folder stays in it.")
                if (why != null && name.isNotBlank()) Text(why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = { onDone(name) }, enabled = why == null, modifier = Modifier.whyOff(why)) {
                BtnLabel(if (old == null) "Create" else "Save", symbol = "✓", note = if (old == null) "Make the folder" else "Keep the folder's new name")
            }
        },
        dismissButton = { TextButton(onClick = onClose) { BtnLabel("Cancel", symbol = "✕") } },
    )
}
