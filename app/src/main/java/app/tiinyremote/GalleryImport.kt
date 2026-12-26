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

    fun text(w: Int, h: Int) = "Imported from the phone · $w × $h pixels"

    /** What to say when it's done. */
    fun said(done: Int, failed: Int): String = when {
        done == 0 -> "Couldn't read ${if (failed == 1) "that image" else "those images"}."
        else -> "${count(done, "image")} imported into the Gallery" + (if (failed > 0) "; $failed couldn't be read" else "") + "."
    }
}

fun StudioViewModel.importImages(uris: List<Uri>) {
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
        note(GalleryImport.said(done, failed))
    }
}
