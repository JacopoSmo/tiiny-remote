package app.tiinyremote

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/** One finished piece of work: an image, a sound, a video, a 3D model or a text. */
data class ResultEntry(
    val id: String,
    /** image, ocr, speech, transcript, loop, song, video, mesh */
    val kind: String,
    val title: String,
    val files: List<String>,
    val text: String,
    val model: String,
    val created: Long,
    /** The folder it was put into in the Gallery (5.8.122); blank: none. A name of yours, not a place on the phone. */
    val folder: String = "",
    /**
     * Above 0: [text] is only the start of a long text of so many characters (5.9.5); the whole one is in a file of its
     * own, read by [ResultStore.whole]. 0: [text] is all of it.
     */
    val cutFrom: Int = 0,
) {
    val mainFile get() = files.firstOrNull()
    val cut get() = cutFrom > 0
    /** How long the whole text is. */
    val chars get() = if (cut) cutFrom else text.length

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("kind", kind).put("title", title)
        .put("files", JSONArray(files)).put("text", text).put("model", model).put("created", created)
        .apply { if (folder.isNotBlank()) put("folder", folder) }
        .apply { if (cut) put("cutFrom", cutFrom) }

    companion object {
        fun fromJson(o: JSONObject) = ResultEntry(
            id = o.optString("id"),
            kind = o.optString("kind"),
            title = o.optString("title"),
            files = o.optJSONArray("files")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList(),
            text = o.optString("text"),
            model = o.optString("model"),
            created = o.optLong("created"),
            folder = o.optString("folder"),
            cutFrom = o.optInt("cutFrom"),
        )
    }
}

/** Results live in the app's private storage; "Save to phone" copies them to the phone's shared folders. */
class ResultStore(private val ctx: Context) {
    val dir = File(ctx.filesDir, "results").apply { mkdirs() }
    /** The list, held in memory and written in the background (5.9.5). */
    private val list = GalleryList.of(dir)
    private val stamp = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss", Locale.ROOT)

    fun all(): List<ResultEntry> = list.all()

    /** The whole text of [e], where the list keeps only its start ([ResultEntry.cut]). Reads a file: not on the screen's thread. */
    fun whole(e: ResultEntry): String = list.whole(e)

    /** The old list kept at the change to 5.9.5 goes with the version after it. */
    fun dropOldList() = list.dropBefore(AppUpdate.installed(ctx))

    /** Date and time (so file managers sort them) plus a random tail, so two results in the same second can't collide. */
    fun newId(): String =
        stamp.format(java.time.LocalDateTime.now()) + "-" + java.util.UUID.randomUUID().toString().take(4)

    /** Saves bytes as a result file; the name starts with the date so file managers sort them. */
    fun saveFile(id: String, suffix: String, bytes: ByteArray): String {
        // Only plain characters: a name from the network can't lead out of the results folder.
        val name = "$id-$suffix".replace(Regex("[^A-Za-z0-9._-]"), "_").replace("..", "_")
        file(name).writeBytes(bytes)
        return name
    }

    /** A result that was downloaded into [from] (5.8.115): moved in as a result file, not read into memory first. */
    fun saveFile(id: String, suffix: String, from: File): String {
        val name = "$id-$suffix".replace(Regex("[^A-Za-z0-9._-]"), "_").replace("..", "_")
        val to = file(name)
        if (!from.renameTo(to)) { from.copyTo(to, overwrite = true); from.delete() }
        return name
    }

    /** Where a large download waits until it is a result: in the app's cache, a name of its own each time. */
    fun temp(): File = File(File(ctx.cacheDir, "downloads").apply { mkdirs() }, java.util.UUID.randomUUID().toString())

    /** Downloads that never became a result (a job that failed or was stopped): removed. */
    fun clearTemps() { File(ctx.cacheDir, "downloads").listFiles()?.forEach { it.delete() } }

    /** A result file by name; a name that would lead out of the results folder is refused. */
    fun file(name: String): File {
        val f = File(dir, name)
        require(f.canonicalPath.startsWith(dir.canonicalPath + File.separator)) { "Not a result file: $name" }
        return f
    }

    // ---- Folders (5.8.122): names of yours to sort the Gallery by. An entry is in one folder or in none; its files
    // stay where they are. The list of names is kept beside the Gallery's list (so it is in the backup with it), since
    // a folder may be empty.
    private val foldersFile = File(dir, "folders.json")

    @Synchronized
    fun folders(): List<String> {
        val kept = try { JSONArray(foldersFile.readText()).let { a -> (0 until a.length()).map { a.optString(it) } } } catch (e: Exception) { emptyList() }
        // A folder an entry names is a folder, also when the list was lost (a backup from before, a damaged file).
        return GalleryFolders.sorted(kept + all().map { it.folder })
    }

    @Synchronized
    private fun writeFolders(names: List<String>) = atomicWrite(foldersFile, JSONArray(GalleryFolders.sorted(names)).toString())

    @Synchronized
    fun addFolder(name: String) = writeFolders(folders() + name)

    /** Puts the entries [ids] into [folder] (blank: out of any folder). */
    @Synchronized
    fun moveTo(ids: Set<String>, folder: String) {
        if (folder.isNotBlank()) writeFolders(folders() + folder)
        list.change { l -> l.map { if (it.id in ids) it.copy(folder = folder) else it } }
    }

    @Synchronized
    fun renameFolder(old: String, new: String) {
        writeFolders(folders().map { if (it == old) new else it })
        list.change { l -> l.map { if (it.folder == old) it.copy(folder = new) else it } }
    }

    /** Removes the folder, never what is in it: its entries are in no folder afterwards. Returns how many they were. */
    @Synchronized
    fun removeFolder(name: String): Int {
        val inside = all().count { it.folder == name }
        list.change { l -> l.map { if (it.folder == name) it.copy(folder = "") else it } }
        writeFolders(folders().filter { it != name })
        return inside
    }

    fun add(e: ResultEntry) = list.change { l -> listOf(e) + l.filter { it.id != e.id } }

    /** A 3D model's picture of itself, taken the first time it's viewed (for the Gallery). */
    fun renderOf(e: ResultEntry) = File(dir, "${e.id}-render.png")
    /** The image a 3D model was made from, until it has been viewed once. */
    fun posterOf(e: ResultEntry) = File(dir, "${e.id}-poster.png")
    /** A video's first frame, for its Gallery tile (5.8.84): read from the file, or taken the first time it plays here. */
    fun frameOf(e: ResultEntry) = File(dir, "${e.id}-frame.jpg")
    /** A vectorised image's drawing (5.8.95): the SVG beside its picture, shared and saved from the result's card. */
    fun svgOf(e: ResultEntry) = File(dir, "${e.id}-vector.svg")
    /** What to show for a 3D model: its own picture, else the image it came from, else nothing. */
    fun pictureOf(e: ResultEntry): File? = listOf(renderOf(e), posterOf(e)).firstOrNull { it.exists() }

    // ---- Undo: a deleted result waits in the app's cache for a few seconds before it's gone for good.
    private val trashDir get() = File(ctx.cacheDir, "trash").apply { mkdirs() }

    /** Takes [gone] out of the Gallery, keeping its files aside so [untrash] can bring it back. */
    @Synchronized
    fun trash(gone: List<ResultEntry>) {
        val ids = gone.map { it.id }.toSet()
        for (e in gone) {
            val box = File(trashDir, e.id).apply { mkdirs() }
            (e.files.map { file(it) } + listOf(renderOf(e), posterOf(e), frameOf(e), svgOf(e), list.textFile(e.id))).filter { it.exists() }.forEach { f ->
                if (!f.renameTo(File(box, f.name))) { f.copyTo(File(box, f.name), true); f.delete() }
            }
        }
        list.change { l -> l.filter { it.id !in ids } }
    }

    /** Puts trashed results back, files and all, in their place by date. */
    @Synchronized
    fun untrash(gone: List<ResultEntry>): Int {
        // Only what is still waiting comes back: an Undo after the trash was emptied gives no cards without files.
        val back = gone.filter { File(trashDir, it.id).isDirectory }
        for (e in back) {
            val box = File(trashDir, e.id)
            box.listFiles()?.forEach { f -> if (!f.renameTo(File(dir, f.name))) { f.copyTo(File(dir, f.name), true); f.delete() } }
            box.delete()
        }
        list.change { l -> (l + back).distinctBy { it.id }.sortedByDescending { it.created } }
        return back.size
    }

    /** Deletes what's waiting for good (after the undo time, or when the app starts). */
    fun emptyTrash(ids: Collection<String>? = null) {
        trashDir.listFiles()?.filter { ids == null || it.name in ids }?.forEach { it.deleteRecursively() }
        // A long text whose file was still being written as its entry was deleted: it goes too.
        val kept = all().map { it.id }.toSet()
        ids?.filter { it !in kept }?.forEach { list.textFile(it).delete() }
    }

    fun uri(name: String): Uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", File(dir, name))

    /** An image goes out without its metadata (a generator's prompt or workflow, camera details): a cleaned copy. */
    private fun shareUri(name: String): Uri {
        if (mime(name) !in setOf("image/png", "image/jpeg")) return uri(name)
        return try {
            val clean = Metadata.strip(File(dir, name).readBytes()) ?: return uri(name)
            val box = File(ctx.cacheDir, "share").apply { mkdirs() }
            // Cleaned copies from earlier shares (a day old): gone.
            box.listFiles { f -> f.name.endsWith(".png") || f.name.endsWith(".jpg") || f.name.endsWith(".jpeg") }
                ?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000L }?.forEach { it.delete() }
            val out = File(box, name)
            out.writeBytes(clean)
            FileProvider.getUriForFile(ctx, ctx.packageName + ".files", out)
        } catch (e: Exception) {
            uri(name)
        }
    }

    fun mime(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "wav" -> "audio/wav"
        "mp3" -> "audio/mpeg"
        "mp4" -> "video/mp4"
        "glb" -> "model/gltf-binary"
        "svg" -> "image/svg+xml"
        "txt" -> "text/plain"
        else -> "application/octet-stream"
    }

    fun share(e: ResultEntry) = Thread { shareNow(e) }.start()

    private fun shareNow(e: ResultEntry) {
        val send = if (e.files.isEmpty()) {
            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, whole(e))
        } else {
            val uris = ArrayList(e.files.map { shareUri(it) })
            val i = if (uris.size == 1) {
                Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            }
            i.setType(if (e.files.size == 1) mime(e.files[0]) else "*/*")
            // The file alone (5.8.41): the text beside an image is its prompt and details, and the file was cleaned of
            // exactly that. ⧉ Copy under the result copies it when it's wanted.
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Several results shared at once: all their files (texts joined, for results without files). */
    fun shareMany(list: List<ResultEntry>) {
        if (list.size == 1) return share(list[0])
        Thread { shareManyNow(list) }.start()
    }

    private fun shareManyNow(list: List<ResultEntry>) {
        val files = list.flatMap { it.files }
        val texts = list.filter { it.files.isEmpty() && it.text.isNotBlank() }.joinToString("\n\n———\n\n") { "${it.title}\n\n${whole(it)}" }
        val send = if (files.isEmpty()) {
            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, texts)
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE)
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(files.map { shareUri(it) }))
                .setType(files.map { mime(it).substringBefore('/') }.distinct().singleOrNull()?.let { "$it/*" } ?: "*/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .also { if (texts.isNotBlank()) it.putExtra(Intent.EXTRA_TEXT, texts) }
        }
        ctx.startActivity(Intent.createChooser(send, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Opens a file in another app (e.g. a 3D viewer for .glb). False when no app on the phone can open it. */
    fun open(name: String): Boolean {
        val i = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri(name), mime(name))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            ctx.startActivity(i)
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Copies a result into the phone's shared folders (Pictures, Music, Movies or Download, in "Tiiny Remote"),
     * where the gallery and file manager see it. Android 10 and newer; returns where it went, or null.
     */
    fun saveToPhone(name: String): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val mime = mime(name)
        val (collection, folder) = when {
            // A drawing (SVG) goes to Download: the phone's picture store is for images it can show itself.
            mime.startsWith("image/") && mime != "image/svg+xml" -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_PICTURES
            mime.startsWith("audio/") -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MUSIC
            mime.startsWith("video/") -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MOVIES
            else -> MediaStore.Downloads.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_DOWNLOADS
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/Tiiny Remote")
        }
        val resolver = ctx.contentResolver
        val target = resolver.insert(collection, values) ?: return null
        return try {
            // No stream: nothing was written, so it isn't reported as saved (and the empty entry goes).
            // An image goes without its metadata, as Share sends it (5.8.85: this way out copied the file as it was).
            // What can't be cleaned (another format) is copied as it is, as Share does.
            val clean = if (mime.startsWith("image/") && mime != "image/svg+xml") runCatching { Metadata.strip(File(dir, name).readBytes()) }.getOrNull() else null
            resolver.openOutputStream(target)?.use { out -> if (clean != null) out.write(clean) else File(dir, name).inputStream().use { it.copyTo(out) } }
                ?: throw java.io.IOException("no stream")
            "$folder/Tiiny Remote"
        } catch (e: Exception) {
            resolver.delete(target, null, null)
            null
        }
    }
}

private val badSaid = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

/**
 * A file of the app's own that is there but can't be read (cut short, damaged): a copy is kept beside it as ".bad" and
 * it is said once, before anything is saved over it. Without this, the next save made the loss final without a word
 * (5.8.28: the Gallery's list, a project's list and files, a chat). A file that just isn't there yet says nothing.
 */
internal fun keepBad(f: java.io.File, what: String) {
    if (!f.isFile || f.length() == 0L) return
    val bad = java.io.File(f.parentFile, f.name + ".bad")
    if (!bad.exists()) runCatching { f.copyTo(bad) }
    if (badSaid.add(f.path)) ApiLog.add("$what couldn't be read (the file is damaged): a copy is kept as ${bad.name}", "Device", isProblem = true)
}
