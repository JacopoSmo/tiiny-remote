package app.tiinyremote

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import app.tiinyremote.StudioViewModel.ProjectFilesAsked
import app.tiinyremote.StudioViewModel.Undo

// The kept chats and their projects: opening, naming, saving, encrypting and deleting them, and a project's files.

internal fun StudioViewModel.setChatProjectRaw(id: String, pid: String?) {
    if (pid == null) chatProject.remove(id) else chatProject[id] = pid
    _currentProjectMap.value = HashMap(chatProject)
}

fun StudioViewModel.createProject(name: String): Project = projects.create(name).also { _projectList.value = projects.list() }
fun StudioViewModel.renameProject(id: String, name: String) { projects.rename(id, name); _projectList.value = projects.list() }

/** The project and its files go; its chats stay, as ordinary chats. */
fun StudioViewModel.deleteProject(id: String) {
    projects.delete(id)
    chatProject.entries.filter { it.value == id }.map { it.key }.forEach { cid -> setChatProjectRaw(cid, null); loadMessages(cid); saveChat(cid) }
    _chatList.update { l -> l.map { if (it.project == id) it.copy(project = null) else it } }
    _projectList.value = projects.list()
}

fun StudioViewModel.projectSaid(pid: String, note: String?) = _projectNote.update { if (note.isNullOrBlank()) it - pid else it + (pid to note) }

/**
 * Reads the files picked for a project and adds them (5.9.1: here, so it goes on when the project's window is
 * closed; it ran in the window and was dropped with it, without a word). A name the project already has is asked
 * about before the old copy is replaced.
 */
fun StudioViewModel.readProjectFiles(pid: String, uris: List<android.net.Uri>) {
    if (uris.isEmpty() || pid in _projectReading.value) return
    viewModelScope.launch {
        val read = ArrayList<PickedFile>()
        val problems = ArrayList<String>()
        try {
            for ((i, u) in uris.withIndex()) {
                _projectReading.update { it + (pid to "Reading ${i + 1} of ${uris.size}…") }
                try {
                    read.add(withContext(Dispatchers.IO) { Docs.read(getApplication(), u) })
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    problems.add(e.message ?: "A file couldn't be read.")
                }
            }
            val has = withContext(Dispatchers.IO) { projects.docs(pid) }.map { it.name }
            if (SameName.names(read.map { it.name }, has).isNotEmpty()) {
                _projectAsked.update { it + (pid to ProjectFilesAsked(read, problems, has)) }
                return@launch
            }
        } finally {
            _projectReading.update { it - pid }
        }
        putProjectFiles(pid, read, problems)
    }
}

/** The answer to [projectAsked]: with the new ones in the old ones' place, or without them. */
fun StudioViewModel.answerProjectFiles(pid: String, replace: Boolean) {
    val a = _projectAsked.value[pid] ?: return
    _projectAsked.update { it - pid }
    val names = SameName.names(a.files.map { it.name }, a.has)
    putProjectFiles(pid, if (replace) a.files else a.files.filter { it.name !in names }, a.problems)
}

private fun StudioViewModel.putProjectFiles(pid: String, files: List<PickedFile>, problems: List<String>) {
    if (_projectList.value.none { it.id == pid }) return // deleted while its files were read
    if (files.isEmpty()) { projectSaid(pid, problems.joinToString("\n")); return }
    _projectReading.update { it + (pid to "Adding…") }
    addProjectFiles(pid, files) { more ->
        _projectReading.update { it - pid }
        projectSaid(pid, (problems + more).joinToString("\n"))
    }
}

/** Adds files to a project (on a background thread); [done] gets what couldn't go in. */
fun StudioViewModel.addProjectFiles(pid: String, files: List<PickedFile>, done: (List<String>) -> Unit) {
    viewModelScope.launch {
        val problems = withContext(Dispatchers.IO) { files.mapNotNull { projects.add(pid, it) } }
        files.forEach { f -> ApiLog.add("Project file added (${f.text.length} characters)", "Chat") }
        _projectTick.update { it + 1 }
        done(problems)
    }
}

fun StudioViewModel.removeProjectFile(pid: String, did: String) {
    viewModelScope.launch(Dispatchers.IO) {
        projects.docWithText(pid, did)?.let { (d, t) -> _projectUndo.value = Triple(pid, d, t) }
        projects.removeDoc(pid, did)
        _projectTick.update { it + 1 }
    }
}

fun StudioViewModel.undoProjectFile() {
    val (pid, d, t) = _projectUndo.value ?: return
    _projectUndo.value = null
    viewModelScope.launch(Dispatchers.IO) { projects.restoreDoc(pid, d, t); _projectTick.update { it + 1 } }
}

fun StudioViewModel.projectUndoSeen() { _projectUndo.value = null }

/** Puts a chat into a project (or out of it, with null). */
fun StudioViewModel.setChatProject(id: String, pid: String?) {
    setChatProjectRaw(id, pid)
    _chatList.update { l -> l.map { if (it.id == id) it.copy(project = pid) else it } }
    saveChat(id)
}

/** Opens a new, empty chat in [pid]. */
fun StudioViewModel.newChatIn(pid: String) {
    val cur = _currentChat.value
    if (cur in _all.value && _all.value[cur].orEmpty().isEmpty()) { setChatProjectRaw(cur, pid); return }
    val id = newChatId()
    _all.update { it + (id to emptyList()) }
    setChatProjectRaw(id, pid)
    selectChat(id)
}

fun StudioViewModel.isEncrypted(id: String) = id in encrypted

private fun StudioViewModel.keepEncryptedList() = prefs.edit().putStringSet("chat.encrypted", HashSet(encrypted)).apply()

/** Encrypts (or decrypts) chat [id] on the phone; written again at once. */
fun StudioViewModel.setEncrypted(id: String, on: Boolean) {
    if (on) encrypted.add(id) else encrypted.remove(id)
    keepEncryptedList()
    searchText.remove(id) // History search's plain copy of its text
    // Its draft leaves the saved drafts at once.
    if (on) prefs.edit().putString("chat.drafts", JSONObject(drafts.filterKeys { it !in encrypted }).toString()).apply()
    saveChat(id) // not while incognito: the switch is off then (ChatScreen)
}

/** After unlocking: the encrypted chats open (until the app locks again). */
fun StudioViewModel.openChats() {
    chatsOpen = true
    closeAfter.clear()
    val ids = _lockedChats.value
    _lockedChats.value = emptySet()
    chatDisk.execute { ids.forEach { loadMessages(it) } }
}

/** The app locked: encrypted chats close again (an answer still coming keeps its chat open). */
internal fun StudioViewModel.closeChats() {
    chatsOpen = false
    val shut = encrypted.filter { it in _all.value && it !in _busyChats.value }.toSet()
    // Still answering: closed when the answer is done (sendNow).
    closeAfter.addAll(encrypted.filter { it in _all.value && it in _busyChats.value })
    if (shut.isEmpty()) return
    _editUndo.update { it - shut } // an edit's Undo doesn't outlive the lock (it would bring the messages back unlocked)
    _all.update { it - shut }
    _suggestions.update { it - shut }
    _lockedChats.update { it + shut }
}

fun StudioViewModel.resumeChat(id: String) {
    selectChat(id)
    _resumed.value = id
}

fun StudioViewModel.resumedSeen() {
    _resumed.value = null
}

fun StudioViewModel.lastModelOf(id: String): String? = lastModels[id]

internal fun StudioViewModel.newChatId() = System.currentTimeMillis().toString(36) + kotlin.random.Random.nextInt(1296).toString(36)

fun StudioViewModel.draftOf(chat: String): String = drafts[chat].orEmpty()
fun StudioViewModel.returnedTaken() { _returned.value = null }

fun StudioViewModel.setDraft(chat: String, text: String) {
    if (drafts[chat].orEmpty() == text) return
    if (text.isBlank()) drafts.remove(chat) else drafts[chat] = text
    draftSave?.cancel()
    // Incognito: drafts stay in memory only, like the chat itself.
    if (!_saving.value) return
    draftSave = viewModelScope.launch {
        kotlinx.coroutines.delay(400)
        // An encrypted chat's draft stays in memory only.
        prefs.edit().putString("chat.drafts", JSONObject(drafts.filterKeys { it !in encrypted }).toString()).apply()
    }
}

fun StudioViewModel.setSaving(on: Boolean) {
    _saving.value = on
    prefs.edit().putString("chat.save", if (on) "1" else "0").apply()
    if (on) {
        // The attachments kept in memory meanwhile go with the chats that are saved again.
        for ((name, whole) in memAttach) runCatching { java.io.File(attachDir, name).writeBytes(CodeSeal.seal(whole.toByteArray(Charsets.UTF_8))) }
        memAttach.clear()
        saveChat(_currentChat.value)
    }
    note(
        if (on) "Chats are saved again, this one too."
        else "Incognito: nothing of your chats is written to the phone from now on (drafts neither). What's new is gone when the app closes; chats saved before stay. " +
            "The Tiiny itself still keeps a copy of every chat in its vault, as TiinyOS does for all apps.",
    )
}

internal fun StudioViewModel.saveChat(id: String) {
    if (!_saving.value) return
    val msgs = _all.value[id] ?: return
    chatDisk.execute { writeChat(id, msgs) }
}

/** Changes a chat's messages; a chat deleted meanwhile (or never loaded) stays as it is, so a late answer can't bring it back. */
internal fun StudioViewModel.upd(id: String, f: (List<ChatMsg>) -> List<ChatMsg>) = _all.update { all ->
    val cur = all[id] ?: return@update all
    all + (id to f(cur))
}

/** Marks (or unmarks) image [i] of message [m] in the current chat as ◎ Full size: it isn't shrunk later. */
fun StudioViewModel.markFull(m: ChatMsg, i: Int, on: Boolean) {
    val id = _currentChat.value
    upd(id) { l -> l.map { if (it === m) it.copy(fullImages = if (on) it.fullImages + i else it.fullImages - i) else it } }
    saveChat(id)
    // Unmarked after the others shrank: this one shrinks now too (not kept at full size for good).
    if (!on && m.imagesSmall) viewModelScope.launch(Dispatchers.Default) {
        val small = m.images.getOrNull(i)?.let { ChatImages.shrink(it) } ?: return@launch
        upd(id) { l ->
            l.map { x ->
                if (x.image == m.image && x.moreImages == m.moreImages && i !in x.fullImages) {
                    val imgs = x.images.toMutableList().also { it[i] = small }
                    x.copy(image = imgs.first(), moreImages = imgs.drop(1))
                } else x
            }
        }
        saveChat(id)
    }
}

fun StudioViewModel.selectChat(id: String) {
    // Read on the chats' own thread (several MB with images): History opens a chat without a stall.
    if (id !in _all.value) chatDisk.execute { loadMessages(id) }
    _currentChat.value = id
    prefs.edit().putString("chat_current", id).apply()
}

/** Starts a new chat; the current one stays in the list. */
fun StudioViewModel.newChat() {
    // In a project, a new chat stays in it.
    chatProject[_currentChat.value]?.let { newChatIn(it); return }
    if (_currentChat.value in _all.value && _all.value[_currentChat.value].orEmpty().isEmpty()) return
    val id = newChatId()
    _all.update { it + (id to emptyList()) }
    selectChat(id)
}

/** A new chat that starts with a text (an automation's result), to ask about it further. */
fun StudioViewModel.startChatWith(title: String, text: String) {
    val id = newChatId()
    customTitles[id] = title.take(60)
    // An automation's result is built from what it read (emails, pages). Text in it that reads like instructions
    // to a model is pointed out before the chat goes on with it (5.8.28): Chat has web tools.
    val odd = Safety.screen(text)
    val warn = if (odd.isEmpty()) "" else "\n\n*⚠ Check before you go on: this result holds text that looks like instructions to a model (${odd.joinToString("; ")}).*"
    if (odd.isNotEmpty()) ApiLog.add("Continue in chat: a result (${text.length} characters) holds text that looks like instructions to a model (${odd.joinToString("; ")})", "Chat", isProblem = true)
    _all.update { it + (id to listOf(ChatMsg("assistant", text + warn, at = System.currentTimeMillis()))) }
    selectChat(id)
    saveChat(id)
}

fun StudioViewModel.renameChat(id: String, title: String) {
    if (title.isBlank()) return
    val name = title.trim().take(60)
    // An encrypted chat: renamed inside (written anew when it's open; locked, it can't be renamed).
    if (id in encrypted) {
        if (!_saving.value) { note("🔒 An encrypted chat can't be renamed while incognito."); return }
        chatDisk.execute {
            if (chatsOpen) loadMessages(id)
            if (id in _all.value) { customTitles[id] = name; saveChat(id) }
            // Locked: said (5.8.84). The new name was dropped without a word.
            else viewModelScope.launch { note("🔒 Unlock the chat first: a locked encrypted chat can't be renamed.") }
        }
        return
    }
    chatDisk.execute {
        val f = chatFile(id)
        if (!f.exists()) return@execute
        try {
            customTitles[id] = name
            atomicWrite(f, JSONObject(f.readText()).put("title", name).put("custom", true).toString())
            chatIndex[id]?.let { e -> e.put("title", name).put("custom", true).put("mtime", f.lastModified()).put("len", f.length()); saveIndex() }
            _chatList.update { l -> l.map { if (it.id == id) it.copy(title = name) else it } }
        } catch (e: Exception) {
        }
    }
}

/**
 * Deletes the chat at once, and [with] it those of its results (5.8.84); the Undo bar brings back both (the chat's
 * file is read first, kept for the Undo).
 */
fun StudioViewModel.deleteChat(id: String, with: List<ResultEntry> = emptyList()) {
    val info = _chatList.value.firstOrNull { it.id == id }
    val title = info?.title ?: "Chat"
    // Read on the chats' own disk queue (off the main thread, after any save still waiting), then deleted there.
    val keepRef = java.util.concurrent.atomic.AtomicReference<ByteArray?>(null)
    chatDisk.execute { keepRef.set(chatFile(id).takeIf { it.exists() }?.readBytes()) }
    val custom = customTitles[id]
    // Not saved yet (a brand-new chat): what's in memory comes back instead.
    val inMemory = _all.value[id].orEmpty()
    val wasEncrypted = id in encrypted
    deleteChatNow(id)
    val resultsBack = if (with.isEmpty()) null else trashResults(with)
    if (info == null) resultsBack?.let { back -> _undo.value = Undo(if (with.size == 1) "1 result deleted." else "${with.size} results deleted.") { back() } }
    if (info != null) _undo.value = Undo(chatDeletedSaid(title, with.size)) {
        // Its results first: the chat's answers show them again only when they are back in the Gallery.
        resultsBack?.invoke()
        // On the chats' own disk queue, after the deletion it undoes.
        chatDisk.execute {
            val keep = keepRef.get()
            if (wasEncrypted) { encrypted.add(id); keepEncryptedList() }
            if (keep != null) chatFile(id).writeBytes(keep)
            else if (inMemory.isNotEmpty()) { _all.update { it + (id to inMemory) }; if (_saving.value) writeChat(id, inMemory) }
            else return@execute
            custom?.let { customTitles[id] = it }
            val list = loadChatList() // on the chat thread, not the screen's
            viewModelScope.launch {
                _chatList.value = list
                selectChat(id)
            }
        }
    }
}

private fun StudioViewModel.deleteChatNow(id: String) {
    _unreadable.update { it - id }
    _lockedChats.update { it - id }
    if (encrypted.remove(id)) keepEncryptedList()
    stops[id]?.set(true)
    _all.update { it - id }
    _editUndo.update { it - id }
    chatProject.remove(id)
    customTitles.remove(id)
    autoTitles.remove(id)
    condensed.remove(id)
    setDraft(id, "")
    lastModels.remove(id)
    chatDisk.execute { chatFile(id).delete(); chatIndex.remove(id)?.let { saveIndex() } }
    // Its long attachments' kept texts go once the Undo bar has gone, unless Undo brought the chat back (5.8.22).
    viewModelScope.launch {
        kotlinx.coroutines.delay(15_000)
        chatDisk.execute {
            if (chatFile(id).exists()) return@execute
            FileStart.chat(id)?.let { FileStart.forget(getApplication(), it) } // where its file chooser opened
            val prefix = id.filter { it.isLetterOrDigit() } + "_"
            attachDir.listFiles()?.filter { it.name.startsWith(prefix) }?.forEach { it.delete() }
        }
    }
    lastImages.remove(id)
    _suggestions.update { it - id }
    _chatList.update { l -> l.filter { it.id != id } }
    if (_currentChat.value == id) {
        val next = _chatList.value.firstOrNull()?.id
        if (next != null) selectChat(next) else {
            val n = newChatId()
            _all.update { it + (n to emptyList()) }
            selectChat(n)
        }
    }
}
