package app.tiinyremote

import android.app.Application
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import app.tiinyremote.CodeViewModel.ProjectCard

// Code's projects and their files: opening, reading, writing, .zip, the rounds kept for Undo.

// ---------- projects ----------

internal fun CodeViewModel.listProjects() = root.listFiles()?.filter { it.isDirectory }?.map { it.name }?.sortedBy { it.lowercase() } ?: emptyList()

internal fun CodeViewModel.dir(p: String) = File(root, p)
internal fun CodeViewModel.meta(p: String) = File(dir(p), ".tiiny").apply { mkdirs() }

fun CodeViewModel.open(p: String?) {
    // Not while the model works: its answer belongs to the project it was asked in.
    if (_busy.value != null && p != _current.value) {
        _note.value = "Wait until the answer is finished (or ■ Stop it) before switching projects."
        return
    }
    switchTo(p)
}

internal fun CodeViewModel.switchTo(p: String?) {
    if (p != _current.value) { _editUndo.value = null; _answeredEarly.value = false; _conflicts.value = emptyList(); pullHead = null }
    _current.value = p
    prefs.edit().putString("current", p).apply()
    _msgs.value = if (p == null) emptyList() else loadMsgs(p)
    refreshFiles()
}

/** A folder-safe name: letters, digits, - and _ (the name of a GitHub repository fits too). */
// Umlauts and accents become plain letters ("über" → "ueber", "café" → "cafe") instead of disappearing.
internal fun CodeViewModel.clean(name: String): String {
    val de = name.trim().replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("Ä", "Ae").replace("Ö", "Oe")
        .replace("Ü", "Ue").replace("ß", "ss")
    val plain = java.text.Normalizer.normalize(de, java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
    return plain.replace(Regex("[^A-Za-z0-9._-]+"), "-").trim('-', '.').take(60)
}

fun CodeViewModel.newProject(name: String): Boolean {
    if (_busy.value != null) {
        _note.value = "Wait until the answer is finished first."
        return false
    }
    val n = clean(name)
    if (n.isBlank() || dir(n).exists()) {
        _note.value = if (n.isBlank()) "Give the project a name." else "There's already a project called $n."
        return false
    }
    dir(n).mkdirs()
    _projects.value = listProjects()
    open(n)
    return true
}

fun CodeViewModel.deleteProject(p: String) {
    if (_busy.value != null) { _note.value = "Wait until the answer is finished first."; return }
    dir(p).deleteRecursively()
    FileStart.code(p)?.let { FileStart.forget(getApplication(), it) } // where its file chooser opened
    _projects.value = listProjects()
    switchTo(_projects.value.firstOrNull())
}

// ---------- 👁 Changes (5.8.160): what a step did to a file, kept beside the conversation ----------

internal fun CodeViewModel.editsDir(p: String) = File(meta(p), "edits")

/**
 * Keeps what a step changed in a file ([old] → [new]; "" for a file that wasn't there, or is gone) and notes it
 * for the step at [at]. Nothing is kept when nothing changed or the text isn't known. The newest 300 of a project
 * are kept; they go with the conversation (Clear) and the project (Delete), and are sealed like its files.
 */
internal fun CodeViewModel.keepEdit(p: String, at: Int, path: String, old: String?, new: String?) {
    if (old == null || new == null) return
    try {
        val lines = EditDiff.make(old, new)
        if (lines.isEmpty()) return
        val id = System.currentTimeMillis().toString(36) + "-" + editCount.incrementAndGet().toString(36)
        val d = editsDir(p).apply { mkdirs() }
        // The file's name first (a line of kind '@'): its ending says which language's colours the lines get.
        CodeSeal.writeText(File(d, "$id.txt"), EditDiff.pack(listOf(EditDiff.Line('@', 0, path)) + lines))
        editIds[at] = id
        d.listFiles()?.sortedByDescending { it.lastModified() }?.drop(300)?.forEach { it.delete() }
    } catch (e: Throwable) {
        // Showing a change is a help, never a reason for the change itself to fail.
        ApiLog.add("Code: couldn't keep what a step changed (${e.javaClass.simpleName})", "Code")
    }
}

/** [CodeMsg.edits] for the answer under way with [n] steps; empty when none of them changed a file. */
internal fun CodeViewModel.editsOf(n: Int): List<String> = if (editIds.isEmpty()) emptyList() else (0 until n).map { editIds[it] ?: "" }

/** What the step kept under [id] changed: the file's name and its lines; null when it isn't there any more. */
fun CodeViewModel.editShown(id: String): Pair<String, List<EditDiff.Line>>? = _current.value?.let { p ->
    if (!Regex("[a-z0-9-]{1,40}").matches(id)) return null
    val all = runCatching { EditDiff.unpack(CodeSeal.readText(File(editsDir(p), "$id.txt"))) }.getOrNull() ?: return null
    val lines = all.filter { it.kind != '@' }
    if (lines.isEmpty()) null else (all.firstOrNull { it.kind == '@' }?.text.orEmpty() to lines)
}

// ---------- files ----------

fun CodeViewModel.refreshFiles() {
    val p = _current.value
    _files.value = if (p == null) emptyList() else filesOf(p)
}

/** The files of the project [p] itself, whichever project is open. */
internal fun CodeViewModel.filesOf(p: String): List<CodeFile> = dir(p).walkTopDown()
    .onEnter { it.name != ".tiiny" && it.name != ".git" }
    .filter { it.isFile && !CodeSeal.TEMP.matches(it.name) }
    .map { CodeFile(it.relativeTo(dir(p)).path.replace('\\', '/'), it.length()) }
    .sortedBy { it.path.lowercase() }
    .toList()

/**
 * A path inside the project, or null for anything that would leave it (.., absolute paths) or touch the app's own
 * .tiiny folder.
 */
internal fun CodeViewModel.safe(p: String, path: String): File? {
    val rel = path.trim().replace('\\', '/').removePrefix("./").trimStart('/')
    // .tiiny and .git at any depth (the file list hides such folders at any depth, so a file written there was
    // never listed, pushed or zipped); a name that only starts so (.tiinyrc, .gitignore) is an ordinary file.
    if (rel.isBlank() || rel.split('/').any { it.isBlank() || it == ".." || it == "." || it == ".tiiny" || it == ".git" }) return null
    val f = File(dir(p), rel)
    return f.takeIf { it.canonicalPath.startsWith(dir(p).canonicalPath + File.separator) }
}

/** Code's 🔍 Search: the project's files holding every word of [q], each with its first matching line. */
fun CodeViewModel.searchFiles(q: String): List<Pair<String, String>> = _files.value.mapNotNull { f ->
    if (f.size > 2_000_000) return@mapNotNull null
    val text = read(f.path) ?: return@mapNotNull null
    if (!Find.matches(f.path + "\n" + text, q)) return@mapNotNull null
    val words = q.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    f.path to (text.lineSequence().firstOrNull { l -> words.any { it in l.lowercase() } }?.trim()?.take(120) ?: "")
}

fun CodeViewModel.read(path: String): String? = _current.value?.let { p -> safe(p, path)?.takeIf { it.isFile }?.let { textOf(it) } }

internal fun CodeViewModel.textOf(f: File): String? {
    // A file that can't be opened (sealed with another phone's key, or plain but starting like a sealed one): no text.
    val b = runCatching { CodeSeal.read(f) }.getOrNull() ?: return null
    return if (b.take(4000).any { it == 0.toByte() }) null else String(b, Charsets.UTF_8)
}

fun CodeViewModel.write(path: String, text: String, isNew: Boolean = false): Boolean {
    val p = _current.value ?: return false
    val f = safe(p, path) ?: run { _note.value = "That path isn't allowed."; return false }
    if (isNew && f.exists()) { _note.value = "There's already a file called ${path.trim()}: open it from Files instead."; return false }
    try {
        CodeSeal.writeText(f, text)
    } catch (e: Exception) {
        // Said, not thrown on the screen's thread (5.8.31: a full phone ended the app here).
        _note.value = "Couldn't save ${path.trim()}: ${e.message ?: e.javaClass.simpleName}. Is the phone's storage full?"
        ApiLog.add("Code: saving ${LogWords.file(path)} failed: ${LogWords.why(e)}", "Code", isProblem = true)
        return false
    }
    refreshFiles()
    return true
}

fun CodeViewModel.delete(path: String) {
    val p = _current.value ?: return
    safe(p, path)?.delete()
    refreshFiles()
}

// ---------- files from the phone (5.8.27) ----------

/** Work on files off the screen's thread, with the note it ends in; not while the model works. */
private fun CodeViewModel.filing(label: String, block: suspend () -> String) {
    if (_busy.value != null) { _note.value = "Wait until the answer is finished first."; return }
    _busy.value = label
    viewModelScope.launch {
        try {
            _note.value = withContext(Dispatchers.IO) { block() }.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            _note.value = "Couldn't read that: ${e.message ?: e.javaClass.simpleName}"
            ApiLog.add("Code: files from the phone failed: ${LogWords.why(e)}", "Code", isProblem = true)
        } catch (e: OutOfMemoryError) {
            _note.value = "That's too big for the phone's memory."
        } finally {
            _projects.value = listProjects()
            refreshFiles()
            _busy.value = null
        }
    }
}

private fun CodeViewModel.nameOf(uri: android.net.Uri): String = runCatching {
    getApplication<Application>().contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
}.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"

/**
 * A new project from a .zip (the opposite of Share as .zip): named after the .zip, its files as they are. One folder
 * around everything (as Share packs it, and GitHub's downloads) goes. Limits against a .zip that unpacks without
 * end: [ZIP_FILES] files, [FILE_MAX] a file, [ZIP_TOTAL] together; the app's own .tiiny and .git folders and paths
 * that would leave the project are left out.
 */
fun CodeViewModel.importZip(uri: android.net.Uri) = filing("Unpacking the .zip…") {
    val app = getApplication<Application>()
    val base = clean(nameOf(uri).removeSuffix(".zip").removeSuffix(".ZIP")).ifBlank { "project" }
    // First pass: the entries' names, to see whether one folder holds everything.
    val names = ArrayList<String>()
    app.contentResolver.openInputStream(uri)?.use { s ->
        java.util.zip.ZipInputStream(s).use { z ->
            var e = z.nextEntry
            while (e != null && names.size <= ZIP_FILES * 2) { if (!e.isDirectory) names.add(e.name.replace('\\', '/')); e = z.nextEntry }
        }
    } ?: throw java.io.IOException("the file can't be opened")
    if (names.isEmpty()) throw java.io.IOException("no files in it (or it isn't a .zip)")
    val top = names.first().substringBefore('/', "").takeIf { t -> t.isNotBlank() && names.all { it.startsWith("$t/") } }
    var p = base
    var n = 2
    while (dir(p).exists()) p = base + "-" + n++
    dir(p).mkdirs()
    var got = 0
    var left = 0
    var total = 0L
    try {
        app.contentResolver.openInputStream(uri)?.use { s ->
            java.util.zip.ZipInputStream(s).use { z ->
                var e = z.nextEntry
                while (e != null) {
                    val path = e.name.replace('\\', '/').let { if (top != null) it.removePrefix("$top/") else it }
                    if (!e.isDirectory && path.isNotBlank()) {
                        val f = safe(p, path)?.takeIf { path.split('/').none { part -> part == ".tiiny" || part == ".git" } }
                        val bytes = if (f == null || got >= ZIP_FILES || total >= ZIP_TOTAL) null else Docs.readAtMost(z, FILE_MAX)
                        if (f == null || bytes == null) left++ else {
                            f.parentFile?.mkdirs()
                            CodeSeal.write(f, bytes)
                            got++
                            total += bytes.size
                        }
                    }
                    e = z.nextEntry
                }
            }
        }
    } catch (e: Exception) {
        dir(p).deleteRecursively() // nothing half-unpacked stays
        throw e
    }
    if (got == 0) { dir(p).deleteRecursively(); throw java.io.IOException("nothing in it could be taken") }
    withContext(Dispatchers.Main) { _projects.value = listProjects(); switchTo(p) }
    "Project $p made from the .zip: ${count(got, "file")}" + if (left > 0) " (${count(left, "file")} left out: too big, too many, or a path that isn't allowed)." else "."
}

/** Files from the phone into the open project's folder; a name already there gets -2, -3… (nothing is overwritten). */
fun CodeViewModel.importFiles(uris: List<android.net.Uri>) = filing("Adding files…") {
    val p = _current.value ?: return@filing "Make a project first (⋮ → New project)."
    val app = getApplication<Application>()
    val added = ArrayList<String>()
    val left = ArrayList<String>()
    for (uri in uris.take(ZIP_FILES)) {
        val name = nameOf(uri).replace('/', '-').replace('\\', '-').trim().ifBlank { "file" }
        val bytes = runCatching { app.contentResolver.openInputStream(uri)?.use { Docs.readAtMost(it, FILE_MAX) } }.getOrNull()
        var path = name
        var n = 2
        while (safe(p, path)?.exists() == true) path = name.substringBeforeLast('.', name) + "-" + n++ + (if ('.' in name) "." + name.substringAfterLast('.') else "")
        val f = safe(p, path)
        if (bytes == null || f == null) { left.add(name); continue }
        CodeSeal.write(f, bytes)
        added.add(path)
    }
    listOfNotNull(
        added.takeIf { it.isNotEmpty() }?.let { "Added: ${it.take(8).joinToString(", ")}" + (if (it.size > 8) " and ${it.size - 8} more" else "") + "." },
        left.takeIf { it.isNotEmpty() }?.let { "Left out (over ${FILE_MAX / 1_000_000} MB, or couldn't be read): ${it.take(8).joinToString(", ")}." },
    ).joinToString(" ")
}

/** The project packed as a .zip in the cache (for Share), without the app's .tiiny folder. */
fun CodeViewModel.zip(): File? {
    val p = _current.value ?: return null
    if (_busy.value != null) { _note.value = "Wait until the answer is finished first."; return null }
    val out = File(getApplication<Application>().cacheDir, "share").apply { mkdirs() }.let { File(it, "$p.zip") }
    // A file that can't be read (deleted meanwhile, or sealed with another phone's key) is left out, not a crash.
    var left = 0
    return runCatching {
        ZipOutputStream(out.outputStream()).use { z ->
            for (f in _files.value) {
                val b = runCatching { CodeSeal.read(File(dir(p), f.path)) }.getOrNull() ?: run { left++; null } ?: continue
                z.putNextEntry(ZipEntry("$p/${f.path}"))
                z.write(b)
                z.closeEntry()
            }
        }
        if (left > 0) _note.value = "${count(left, "file")} couldn't be read and ${if (left == 1) "was" else "were"} left out of the .zip."
        out
    }.getOrElse { e -> out.delete(); _note.value = "Couldn't pack the project: ${e.message}"; null }
}

/** Every project, for the Gallery's Code section (read off the main thread: it walks the projects' folders). */
fun CodeViewModel.projectCards(): List<ProjectCard> = listProjects().map { p ->
    val files = filesOf(p)
    ProjectCard(p, files.size, files.sumOf { it.size }, files.maxOfOrNull { File(dir(p), it.path).lastModified() } ?: dir(p).lastModified(),
        files.any { it.path.endsWith(".html", true) })
}
fun CodeViewModel.previewShown() { _previewAsked.value = false }

/** Opens [p] for the Code page, from the Gallery; [preview]: with its web page shown. False: not now (an answer is being written in another project). */
fun CodeViewModel.openFromGallery(p: String, preview: Boolean): Boolean {
    open(p)
    if (_current.value != p) return false
    _previewAsked.value = preview
    return true
}

/** The project's index.html (or the first .html file), for the preview. */
fun CodeViewModel.previewFile(): File? {
    val p = _current.value ?: return null
    val html = _files.value.firstOrNull { it.path.equals("index.html", true) } ?: _files.value.firstOrNull { it.path.endsWith(".html", true) }
    return html?.let { File(dir(p), it.path) }
}

// ---------- ↶ Undo a round (5.8.21; Pull rounds 5.8.22): the project as it was before, the last 10 per project ----------

private fun CodeViewModel.undoDir(p: String) = File(meta(p), "undo")

/** A round's own notes (what was asked, GitHub's record then), apart from the project's files (5.8.22). */
private fun CodeViewModel.roundMeta(d: File) = File(d, ROUND_META)

/** What a round was for: its request (5.8.21 kept it as ".request" beside the files). */
private fun CodeViewModel.roundRequest(d: File): String? =
    listOf(File(roundMeta(d), "request"), File(d, ".request")).firstOrNull { it.isFile }?.let { runCatching { CodeSeal.readText(it) }.getOrNull() }

/** The kept rounds, newest first: (folder name, when, request). Only complete ones (a copy cut short isn't listed). */
fun CodeViewModel.undoRounds(): List<Triple<String, Long, String>> = _current.value?.let { p ->
    (undoDir(p).listFiles()?.filter { it.isDirectory } ?: emptyList()).mapNotNull { d ->
        val t = d.name.toLongOrNull() ?: return@mapNotNull null
        Triple(d.name, t, roundRequest(d) ?: return@mapNotNull null)
    }.sortedByDescending { it.second }
} ?: emptyList()

/** How much room the kept rounds take on the phone, in bytes. */
fun CodeViewModel.undoBytes(): Long = _current.value?.let { p -> undoDir(p).walkTopDown().filter { it.isFile }.sumOf { it.length() } } ?: 0L

/** Forgets every kept round of the open project (the project's files stay as they are). */
fun CodeViewModel.forgetRounds() {
    val p = _current.value ?: return
    if (_busy.value != null) { _note.value = "Wait until the answer is finished first."; return }
    val n = undoRounds().size
    undoDir(p).listFiles()?.forEach { it.deleteRecursively() }
    roundDir = null
    ApiLog.add("Code: ${count(n, "kept round")} of a project forgotten by you (↶ Undo has nothing to go back to until the next Build)", "Code")
    _note.value = "The kept rounds are forgotten; the project's files are as they were."
}

/** Before a Build round's first change: every file of the project copied aside (as stored, sealed or not). */
internal fun CodeViewModel.snapshot(p: String, request: String) {
    val all = dir(p).walkTopDown().onEnter { it.name != ".tiiny" && it.name != ".git" }.filter { it.isFile }.toList()
    if (all.sumOf { it.length() } > 50L shl 20) {
        ApiLog.add("Code: the project is over 50 MB, so this round can't be undone", "Code")
        _note.value = "This round can't be undone: the project is over 50 MB, so no copy is kept." // said on the page too (it was only in the log)
        return
    }
    val name = System.currentTimeMillis().toString()
    // Copied into a half-written folder first, renamed when complete (5.8.22): a full phone or an app ended midway
    // leaves no round that would put back only part of the project.
    val tmp = File(undoDir(p), name + CodeSeal.tempSuffix())
    try {
        for (f in all) f.copyTo(File(tmp, f.relativeTo(dir(p)).path), overwrite = true)
        CodeSeal.writeText(File(roundMeta(tmp), "request"), request.take(200))
        // Where the project stood with GitHub: back with the files when a Pull is undone.
        File(meta(p), "github.json").takeIf { it.isFile }?.copyTo(File(roundMeta(tmp), "github.json"), overwrite = true)
        val to = File(undoDir(p), name)
        if (!tmp.renameTo(to)) throw java.io.IOException("couldn't finish the copy")
        roundDir = to
    } catch (e: Exception) {
        tmp.deleteRecursively()
        ApiLog.add("Code: couldn't keep a copy of the project for Undo (${LogWords.why(e)})", "Code", isProblem = true)
        _note.value = "This round can't be undone: no copy of the project could be kept (${e.message})."
        return
    }
    undoDir(p).listFiles()?.filter { it.isDirectory }?.forEach { d -> if (CodeSeal.TEMP.matches(d.name)) d.deleteRecursively() }
    undoDir(p).listFiles()?.filter { it.isDirectory && it.name.toLongOrNull() != null }?.sortedByDescending { it.name }?.drop(10)?.forEach { it.deleteRecursively() }
}

/** The project back as it was before that round (later rounds' changes go too); the round's copy is used up. */
fun CodeViewModel.undo(name: String) {
    val p = _current.value ?: return
    if (_busy.value != null) { _note.value = "Wait until the answer is finished first."; return }
    // Off the screen's thread: up to 50 MB is copied back; nothing else starts meanwhile.
    _busy.value = "Undoing…"
    viewModelScope.launch(Dispatchers.IO) {
        try {
            if (!undoNow(p, name)) _note.value = "That round's copy isn't there any more: nothing was changed."
        } catch (e: Exception) {
            // Said and logged (5.8.28: uncaught, it ended the app with the project half put back).
            _note.value = "Couldn't undo the round: ${e.message ?: e.javaClass.simpleName}. The project is as it was."
            ApiLog.add("Code: undoing a round failed: ${LogWords.why(e)}", "Code", isProblem = true)
        } finally {
            withContext(Dispatchers.Main) { _busy.value = null; refreshFiles() }
        }
    }
}

private fun CodeViewModel.undoNow(p: String, name: String): Boolean {
    val from = File(undoDir(p), name).takeIf { it.isDirectory && roundRequest(it) != null } ?: return false
    // Copied beside the project first, and only then swapped in: a copy that fails half-way (no room left) leaves
    // the project untouched (5.8.28; it used to delete first).
    val fresh = File(meta(p), "undo_tmp").apply { deleteRecursively(); mkdirs() }
    // Read now: the copy of "before this undo" taken below keeps the newest ten rounds, which can push this one out.
    val undone = undoDir(p).listFiles()?.filter { it.isDirectory && (it.name.toLongOrNull() ?: 0) >= name.toLong() }.orEmpty()
    val pullUndone = undone.any { roundRequest(it) == PULL_ROUND || roundRequest(it) == PULL_ROUND_OLD }
    val githubThen = listOf(File(roundMeta(from), "github.json"), File(from, ".github.json")).firstOrNull { it.isFile }?.readBytes()
    var before: String? = null
    try {
        // The project's files only: not the round's own notes (5.8.21 kept them as .request/.github.json at the
        // top; a round in today's form has its notes in a folder, so such names are the project's own files there).
        val oldForm = !roundMeta(from).isDirectory
        from.walkTopDown().onEnter { it == from || it.name != ROUND_META || it.parentFile != from }
            .filter { it.isFile && !(oldForm && it.parentFile == from && (it.name == ".request" || it.name == ".github.json")) }
            .forEach { f -> f.copyTo(File(fresh, f.relativeTo(from).path), overwrite = true) }
        // The project as it is right now is kept as a round of its own (5.8.31): an undo can itself be undone. Before,
        // one tap put the files back and deleted the later rounds' copies, with no way back.
        val was = roundDir
        snapshot(p, BEFORE_UNDO)
        before = roundDir?.takeIf { it != was }?.name
        roundDir = was
        dir(p).listFiles()?.filter { it.name != ".tiiny" && it.name != ".git" }?.forEach { it.deleteRecursively() }
        fresh.listFiles()?.forEach { f -> val to = File(dir(p), f.name); if (!f.renameTo(to)) f.copyRecursively(to, overwrite = true) }
    } finally {
        fresh.deleteRecursively()
    }
    // Where the project stood with GitHub comes back when a Pull is among the rounds undone (they all go, from
    // this one on): as it was at this round. Undoing only Build rounds keeps it, so they can still be pushed.
    if (pullUndone && githubThen != null) File(meta(p), "github.json").writeBytes(githubThen)
    _conflicts.value = emptyList(); pullHead = null
    // This round and the later ones are undone: their copies go.
    undoDir(p).listFiles()?.filter { it.isDirectory && it.name >= name && it.name != before }?.forEach { it.deleteRecursively() }
    refreshFiles()
    ApiLog.add("Code: ↶ undid the round of ${dayTime(name.toLong(), java.util.Locale.ENGLISH)}", "Code")
    return true
}
