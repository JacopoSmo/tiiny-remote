package app.tiinyremote

import android.net.Uri
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 📥 Import in the Gallery (5.8.121): images from the phone become Gallery entries, so a reference (a character to
 * put into several scenes, say) is at hand for every edit without picking it from the phone each time. Read as the
 * edit tools read an image from the phone (upright, at most 1,536 pixels on its long side); nothing is sent anywhere.
 */
object GalleryImport {
    const val TITLE = "Imported image"
    /** So many at once (the phone's picker takes the number). */
    const val MOST = 10

    /** The most of a file's text that is kept, in characters: the Gallery's list is read whole when the app starts. */
    const val TEXT_MOST = 200_000

    /** A file's text as the Gallery keeps it, and whether it was cut. */
    fun fileText(text: String): Pair<String, Boolean> = text.trim().let { t -> if (t.length > TEXT_MOST) t.take(TEXT_MOST).trimEnd() to true else t to false }

    /** What to say when files are in. */
    fun saidFiles(done: Int, failed: Int, cut: Int): String = when {
        done == 0 -> "Couldn't read ${if (failed == 1) "that file" else "those files"}."
        else -> "${count(done, "file")} imported into the Gallery (Text → File)" + (if (cut > 0) "; of $cut only the first ${"%,d".format(java.util.Locale.UK, TEXT_MOST)} characters" else "") +
            (if (failed > 0) "; $failed couldn't be read" else "") + "."
    }

    fun text(w: Int, h: Int) = "Imported from the phone · $w × $h pixels"

    /** What to say when it's done. */
    fun said(done: Int, failed: Int): String = when {
        done == 0 -> "Couldn't read ${if (failed == 1) "that image" else "those images"}."
        else -> "${count(done, "image")} imported into the Gallery" + (if (failed > 0) "; $failed couldn't be read" else "") + "."
    }
}

fun StudioViewModel.importImages(uris: List<Uri>, tell: (String) -> Unit = { note(it) }) {
    if (uris.isEmpty()) return
    viewModelScope.launch {
        var done = 0
        var failed = 0
        withContext(Dispatchers.IO) {
            for (u in uris.take(GalleryImport.MOST)) try {
                val img = Inputs.image(getApplication<android.app.Application>(), u)
                val id = store.newId()
                val ext = when (img.mime) { "image/png" -> "png"; "image/webp" -> "webp"; else -> "jpg" }
                val file = store.saveFile(id, "imported.$ext", img.bytes)
                store.add(ResultEntry(id, "image", GalleryImport.TITLE, listOf(file), GalleryImport.text(img.preview.width, img.preview.height), "", System.currentTimeMillis()))
                done++
            } catch (e: Exception) {
                failed++
                ApiLog.add("Gallery: an image couldn't be imported (${e.message ?: e.javaClass.simpleName})", "Create")
            }
        }
        _results.value = store.all()
        if (done > 0) ApiLog.add("Gallery: ${count(done, "image")} imported from the phone", "Create")
        tell(GalleryImport.said(done, failed))
    }
}

/**
 * Files into the Gallery (5.9.2), as their text: read on the phone like a file attached in Chat (PDF, Word, Excel,
 * PowerPoint, plain text), kept under Text → File. From there a text goes to Chat (Send to chat) and into the Text tools.
 * The file itself isn't kept.
 */
fun StudioViewModel.importFiles(uris: List<Uri>, tell: (String) -> Unit = { note(it) }) {
    if (uris.isEmpty()) return
    viewModelScope.launch {
        var done = 0
        var failed = 0
        var cut = 0
        var why: String? = null // the last file's reason, for the screen only
        withContext(Dispatchers.IO) {
            for (u in uris.take(GalleryImport.MOST)) try {
                val f = Docs.read(getApplication<android.app.Application>(), u)
                val (text, wasCut) = GalleryImport.fileText(f.full ?: f.text)
                if (text.isEmpty()) throw MediaException("${f.name} holds no text.")
                if (wasCut) cut++
                store.add(ResultEntry(store.newId(), DOCUMENT, f.name, emptyList(), text, "", System.currentTimeMillis()))
                done++
            } catch (e: Exception) {
                failed++
                // Without the reader's message: it names the file, and the log can go into a report.
                ApiLog.add("Gallery: a file couldn't be imported (${e.javaClass.simpleName})", "Create")
                why = e.message
            }
        }
        _results.value = store.all()
        if (done > 0) ApiLog.add("Gallery: ${count(done, "file")} imported as text", "Create")
        tell(listOfNotNull(GalleryImport.saidFiles(done, failed, cut), why.takeIf { failed == 1 }).joinToString(" "))
    }
}

/** What was shared with the app, into the Gallery: the images, then the files, and one note for both (the second would wipe the first). */
fun StudioViewModel.importShared(images: List<Uri>, files: List<Uri>) = when {
    files.isEmpty() -> importImages(images)
    images.isEmpty() -> importFiles(files)
    else -> importImages(images) { a -> importFiles(files) { b -> note("$a $b") } }
}
