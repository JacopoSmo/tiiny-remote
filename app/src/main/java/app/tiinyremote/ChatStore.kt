package app.tiinyremote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

// StudioViewModel: chat storage on the phone — one JSON file per chat, the index of titles, encrypted chats
// (ChatCrypt) and History search. The state itself (chats, titles, locks) stays in StudioViewModel.

internal fun StudioViewModel.chatFile(id: String) = java.io.File(chatsDir, "$id.json")

internal fun StudioViewModel.indexEntry(o: JSONObject, f: java.io.File) = JSONObject()
    .put("title", o.optString("title", "Chat")).put("custom", o.optBoolean("custom"))
    .put("auto_title", o.optString("auto_title")).put("model", o.optString("model")).put("project", o.optString("project"))
    .put("updated", o.optLong("updated", f.lastModified())).put("mtime", f.lastModified()).put("len", f.length())
    .put("encrypted", o.optBoolean("encrypted"))

/** One writer at a time (the chat thread and History's rename/delete). */
internal fun StudioViewModel.saveIndex() {
    synchronized(indexFile) {
        try {
            atomicWrite(indexFile, JSONObject(chatIndex.toMap() as Map<*, *>).toString())
        } catch (e: Exception) {
            indexFile.delete() // read again from the chats next time
        }
    }
}

internal fun StudioViewModel.loadChatList(): List<ChatInfo> {
    val idx = try { JSONObject(indexFile.readText()) } catch (e: Exception) { JSONObject() }
    var changed = false
    val list = (chatsDir.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray()).mapNotNull { f ->
        val id = f.nameWithoutExtension
        val o = idx.optJSONObject(id)?.takeIf { it.optLong("mtime") == f.lastModified() && it.optLong("len") == f.length() }
            ?: try {
                indexEntry(JSONObject(f.readText()), f).also { changed = true }
            } catch (e: Exception) {
                null
            } ?: return@mapNotNull null
        chatIndex[id] = o
        if (o.optBoolean("encrypted")) encrypted.add(id)
        val title = o.optString("title", "Chat")
        if (o.optBoolean("custom")) customTitles[id] = title
        o.optString("auto_title").takeIf { it.isNotBlank() }?.let { autoTitles[id] = it }
        val model = o.optString("model")
        if (model.isNotBlank()) lastModels[id] = model
        val project = o.optString("project").takeIf { it.isNotBlank() }
        project?.let { setChatProjectRaw(id, it) }
        ChatInfo(id, title, o.optLong("updated", f.lastModified()), model, project)
    }.sortedByDescending { it.updated }
    if (changed || idx.length() != chatIndex.size) saveIndex()
    return list
}

internal fun StudioViewModel.loadMessages(id: String) {
    if (_all.value.containsKey(id)) return
    val f = chatFile(id)
    var root: JSONObject? = null
    val msgs = if (!f.exists()) emptyList() else try {
        val byId = store.all().associateBy { it.id }
        root = JSONObject(f.readText())
        if (ChatCrypt.isEncrypted(root)) {
            encrypted.add(id)
            if (!chatsOpen) { _lockedChats.update { it + id }; return }
            root = try {
                ChatCrypt.open(root, id)
            } catch (e: Exception) {
                _unreadable.update { it + id }
                ApiLog.add("An encrypted chat can't be opened (${e.javaClass.simpleName}): the phone's key for it is gone", "Chat", isProblem = true)
                return
            }
            // Closed again meanwhile (the app locked while this was opening): stays closed.
            if (!chatsOpen) { _lockedChats.update { it + id }; return }
            _lockedChats.update { it - id }
            // Its title, model and project were inside: known again now.
            root.optString("title").takeIf { root.optBoolean("custom") && it.isNotBlank() }?.let { customTitles[id] = it }
            root.optString("auto_title").takeIf { it.isNotBlank() }?.let { autoTitles[id] = it }
            root.optString("model").takeIf { it.isNotBlank() }?.let { lastModels[id] = it }
        }
        val a = root!!.optJSONArray("messages") ?: JSONArray()
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            // Only data: images (MultiImage.safe); the first valid one leads.
            val pics = listOfNotNull(MultiImage.safe(o.optString("image"))) +
                (o.optJSONArray("images_more")?.let { m -> (0 until m.length()).mapNotNull { MultiImage.safe(m.optString(it)) } } ?: emptyList())
            val res = o.optJSONArray("results")
            val src = o.optJSONArray("sources")
            ChatMsg(
                role = o.optString("role"),
                text = o.optString("text"),
                reasoning = o.optString("reasoning"),
                at = o.optLong("at"), tokens = o.optInt("tokens"), secs = o.optDouble("secs", 0.0), context = o.optInt("context"),
                image = pics.firstOrNull(),
                moreImages = pics.drop(1),
                fullImages = o.optJSONArray("images_full")?.let { f -> (0 until f.length()).map { f.optInt(it) }.filter { it in pics.indices }.toSet() } ?: emptySet(),
                imagesSmall = o.optBoolean("images_small"),
                by = o.optString("by").takeIf { it.isNotBlank() },
                fileName = o.optString("file_name").takeIf { it.isNotBlank() },
                fileText = o.optString("file_text").takeIf { it.isNotBlank() },
                fileFull = o.optString("file_full").takeIf { it.isNotBlank() },
                fileSummary = o.optString("file_summary").takeIf { it.isNotBlank() },
                results = (0 until (res?.length() ?: 0)).mapNotNull { j -> byId[res!!.optString(j)] },
                sources = (0 until (src?.length() ?: 0)).mapNotNull { j ->
                    src!!.optJSONObject(j)?.let { Source(it.optString("title"), it.optString("url")) }
                },
            )
        }
    } catch (e: Exception) {
        // An encrypted chat that opened but can't be read: never as an empty chat (a save would delete its file).
        if (id in encrypted) { _unreadable.update { it + id }; return }
        // A plain chat that can't be read: a copy is kept before the next save writes over it (5.8.28).
        keepBad(chatFile(id), "A chat")
        emptyList()
    }
    _all.update { it + (id to msgs) }
    // The app locked while this encrypted chat was opening: closed again.
    if (id in encrypted && !chatsOpen && id !in _busyChats.value) { _all.update { it - id }; _lockedChats.update { it + id } }
}

/** On the chat thread. A chat deleted since the save was asked for is left deleted. */
internal fun StudioViewModel.writeChat(id: String, msgs: List<ChatMsg>) {
    if (!_all.value.containsKey(id)) return
    val f = chatFile(id)
    if (msgs.isEmpty()) {
        f.delete()
        chatIndex.remove(id)?.let { saveIndex() }
        _chatList.update { l -> l.filter { it.id != id } }
        return
    }
    val custom = customTitles[id]
    val auto = autoTitles[id]
    val title = custom ?: auto ?: msgs.firstOrNull { it.role == "user" && it.text.isNotBlank() }?.text?.lines()?.first()?.take(48)
        ?: msgs.firstOrNull { it.fileName != null }?.fileName ?: if (msgs.any { it.image != null }) "Image" else "Chat"
    val a = JSONArray()
    for (m in msgs) {
        val o = JSONObject().put("role", m.role).put("text", m.text)
        if (m.reasoning.isNotBlank()) o.put("reasoning", m.reasoning)
        if (m.at > 0) o.put("at", m.at)
        if (m.tokens > 0) o.put("tokens", m.tokens).put("secs", m.secs)
        if (m.context > 0) o.put("context", m.context)
        m.image?.let { o.put("image", it) }
        if (m.moreImages.isNotEmpty()) o.put("images_more", JSONArray(m.moreImages))
        if (m.fullImages.isNotEmpty()) o.put("images_full", JSONArray(m.fullImages.sorted()))
        if (m.imagesSmall) o.put("images_small", true)
        m.by?.let { o.put("by", it) }
        m.fileName?.let { o.put("file_name", it) }
        m.fileText?.let { o.put("file_text", it) }
        m.fileFull?.let { o.put("file_full", it) }
        m.fileSummary?.let { o.put("file_summary", it) }
        if (m.results.isNotEmpty()) o.put("results", JSONArray(m.results.map { it.id }))
        if (m.sources.isNotEmpty()) o.put("sources", JSONArray().apply { m.sources.forEach { put(JSONObject().put("title", it.title).put("url", it.url)) } })
        a.put(o)
    }
    val now = System.currentTimeMillis()
    val doc = JSONObject().put("title", title).put("custom", custom != null).put("updated", now).put("messages", a)
    if (auto != null) doc.put("auto_title", auto)
    lastModels[id]?.let { doc.put("model", it) }
    chatProject[id]?.let { doc.put("project", it) }
    val sealed = if (id in encrypted) ChatCrypt.seal(doc, id) else null
    atomicWrite(f, (sealed ?: doc).toString())
    chatIndex[id] = indexEntry(sealed ?: doc, f)
    saveIndex()
    val shown = if (sealed != null) ChatCrypt.LOCKED_TITLE else title
    _chatList.update { l -> (listOf(ChatInfo(id, shown, now, if (sealed != null) "" else lastModels[id] ?: "", chatProject[id])) + l.filter { it.id != id }).sortedByDescending { it.updated } }
}

/**
 * History's 🔍 Search: the chats whose title or messages hold every word of [q], and how many encrypted chats
 * weren't searched (closed ones aren't opened for it).
 */
suspend fun StudioViewModel.searchChats(q: String): Pair<Set<String>, Int> = withContext(Dispatchers.IO) {
    val hits = HashSet<String>()
    var skipped = 0
    for (c in _chatList.value) {
        val open = _all.value[c.id]
        val title = customTitles[c.id] ?: autoTitles[c.id] ?: c.title
        if (open != null) {
            if (Find.matches(title + "\n" + open.joinToString("\n") { listOfNotNull(it.text, it.fileName, it.by).joinToString("\n") }, q)) hits += c.id
            continue
        }
        if (c.id in encrypted) { skipped++; continue }
        if (coroutineContext[kotlinx.coroutines.Job]?.isActive == false) return@withContext hits to skipped // a newer search took over
        // A chat's text is read once per change (the next search uses it again).
        val text = searchText[c.id]?.takeIf { it.first == c.updated }?.second ?: try {
            val o = JSONObject(chatFile(c.id).readText())
            val a = o.optJSONArray("messages") ?: JSONArray()
            (0 until a.length()).joinToString("\n") { i ->
                a.optJSONObject(i)?.let { m -> m.optString("text") + "\n" + m.optString("file_name") } ?: ""
            }.also { searchText[c.id] = c.updated to it }
        } catch (e: Throwable) { // also a chat too big for the memory: left out
            continue
        }
        if (Find.matches(title + "\n" + text, q)) hits += c.id
    }
    hits to skipped
}
