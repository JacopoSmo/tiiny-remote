package app.tiinyremote

import androidx.compose.material.icons.filled.Delete
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Asks for a project's name: a new one ([current] null) or a new name for one. */
@Composable
internal fun ProjectNameDialog(current: String?, onDone: (String?) -> Unit) {
    var name by remember { mutableStateOf(current ?: "") }
    ScaledAlertDialog(
        onDismissRequest = { onDone(null) },
        title = { Text(if (current == null) "New project" else "Rename project") },
        text = { OutlinedTextField(name, { name = it.take(60) }, singleLine = true, label = { Text("Name") }) },
        confirmButton = { TextButton(onClick = { onDone(name.trim()) }, enabled = name.isNotBlank(), modifier = Modifier.whyOff(off(name.isBlank() to "Give it a name."))) { if (current == null) BtnLabel("Create", symbol = "＋", note = "Make the project") else BtnLabel("Save", symbol = "✓", note = "Keep the new name") } },
        dismissButton = { TextButton(onClick = { onDone(null) }) { BtnLabel("Cancel", symbol = "✕") } },
    )
}

/**
 * A project: its chats (open one, or start a new one in it) and its files (add, remove). Every question in its chats
 * gets the pieces of these files that match it.
 */
@Composable
internal fun ProjectDialog(st: StudioViewModel, project: Project, onOpenChat: (String) -> Unit, onClose: () -> Unit) {
    val tick by st.projectTick.collectAsState()
    val chats by st.chatList.collectAsState()
    val list by st.projectList.collectAsState()
    val p = list.find { it.id == project.id } ?: project
    val docs = remember(tick, p.id) { st.projects.docs(p.id) }
    // Reading and adding go on in the view model (5.9.1), so closing this window doesn't drop the files picked.
    val busy = st.projectReading.collectAsState().value[p.id]
    val note = st.projectNote.collectAsState().value[p.id]
    // A note that was shown goes with the window; one that comes after it is closed waits for the next time.
    androidx.compose.runtime.DisposableEffect(p.id) { onDispose { st.projectSaid(p.id, null) } }
    val same by st.projectAsked.collectAsState()
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) { st.projectSaid(p.id, null); st.readProjectFiles(p.id, uris) }
    }
    // A name the project already has: asked before the old copy is replaced (5.8.110; it was replaced silently).
    same[p.id]?.let { a ->
        val names = SameName.names(a.files.map { it.name }, a.has)
        ConfirmDelete(
            SameName.title(names), SameName.text(names, a.files.count { it.name !in names }),
            onDelete = { st.answerProjectFiles(p.id, replace = true) },
            onCancel = { st.answerProjectFiles(p.id, replace = false) },
            deleteText = "Replace", cancelText = "Keep the old", cancelNote = "The project keeps its file; the new one of that name is skipped",
        )
    }
    if (renaming) ProjectNameDialog(p.name) { n -> renaming = false; if (n != null) st.renameProject(p.id, n) }
    if (deleting) ConfirmDelete(
        "Delete ${p.name}?", "The project's copies of its files go; your original files stay where they are. Its chats stay, as ordinary chats.",
        onDelete = { deleting = false; st.deleteProject(p.id); onClose() }, onCancel = { deleting = false },
    )
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = onClose,
        title = { ClosableTitle(onClose) { Text("📁 ${p.name}", maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text("Chats", style = MaterialTheme.typography.titleMedium)
                val mine = chats.filter { it.project == p.id }
                if (mine.isEmpty()) Text("None yet: ＋ New chat starts one.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                for (c in mine) Text(
                    c.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().clickable { onOpenChat(c.id) }.padding(vertical = 6.dp),
                )
                OutlinedButton(onClick = { st.newChatIn(p.id); onClose() }, modifier = Modifier.padding(top = 4.dp)) { BtnLabel("New chat", symbol = SIGN_ADD, tag = "Chat", note = "A new chat in this project: it gets the project's files") } // two ＋ here: each keeps a word with pictograms only
                HorizontalDivider(Modifier.padding(vertical = 10.dp))
                Text("Files", style = MaterialTheme.typography.titleMedium)
                Explain("Each question gets the pieces of these files that match it: by meaning with an embedding model on the Tiiny " +
                        "(the one Always ready keeps: your pick, else the 👍 one, else the smallest installed; loaded if it fits), otherwise by words. The project keeps its own copy of each file's text, on this phone; ✕ removes that copy, never your original.")
                // ↶ Undo the last ✕ (5.8.21).
                val undo by st.projectUndo.collectAsState()
                undo?.takeIf { it.first == p.id }?.let { (_, d, _) -> UndoBar("Removed ${d.name}", onUndo = { st.undoProjectFile() }, onClose = { st.projectUndoSeen() }) }
                for (d in docs) Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("📄 ${d.name}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${"%,d".format(java.util.Locale.ENGLISH, d.chars)} characters" + (if (d.cut) " (cut)" else "") +
                                (if (d.flag.isNotBlank()) " · ⚠ looks like it gives the model instructions: answers run without tools and web" else ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (d.flag.isNotBlank()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { st.removeProjectFile(p.id, d.id) }, modifier = Modifier.hint("Take this file out of the project")) { Text("✕") }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    OutlinedButton(onClick = {
                        runCatching { pick.launch(Docs.MIMES) }.onFailure { st.projectSaid(p.id, "The phone's file picker didn't open: ${it.message}") }
                    }, enabled = busy == null, modifier = Modifier.whyOff(off((busy != null) to WhyOff.WORKING))) { BtnLabel("Add files", symbol = SIGN_ADD, tag = "Files", note = "Pick files on the phone: the project keeps a copy of their text, your files stay as they are") }
                    busy?.let {
                        Spacer(Modifier.width(Space.gap))
                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(Space.gap))
                        Text(it, style = MaterialTheme.typography.bodySmall)
                    }
                }
                note?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                Explain("Up to ${Projects.MAX_DOCS} files, ${Projects.MAX_TOTAL / 1_000_000} million characters together.", modifier = Modifier.padding(top = 4.dp))
            }
        },
        confirmButton = {
            run {
                TextButton(onClick = { deleting = true }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error), modifier = Modifier.hint("Delete this project; asks first")) { BtnLabel("Delete", androidx.compose.material.icons.Icons.Filled.Delete) }
                TextButton(onClick = { renaming = true }) { BtnLabel("Rename", symbol = SIGN_EDIT, note = "Give the project another name") }
            }
        },
    )
}
