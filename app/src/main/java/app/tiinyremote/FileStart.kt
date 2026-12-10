package app.tiinyremote

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.result.contract.ActivityResultContracts
import org.json.JSONObject
import java.io.File

/**
 * Where the phone's file chooser opens (5.8.24): each chat, Code project and Create tool keeps the place of the last
 * file picked there; anything new starts on the phone's main storage. Android takes the place as a suggestion (a
 * file's address opens its folder); a chooser that ignores it opens where it likes, as before.
 *
 * Kept outside the app's backup (Android's no-backup folder): the addresses name folders and files, and they belong to
 * this phone's storage anyway.
 */
object FileStart {
    /** The phone's main storage, where anything new starts. */
    val MAIN: Uri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:")

    private const val MOST = 200 // places kept; the oldest go first
    private val lock = Any()

    private fun file(ctx: Context) = File(ctx.noBackupFilesDir, "file_start.json")

    private fun load(ctx: Context): JSONObject =
        runCatching { JSONObject(file(ctx).readText()) }.getOrElse { JSONObject() }

    /** Where the chooser for [key] opens: the last file picked there, else the main storage. */
    fun at(ctx: Context, key: String?): Uri = synchronized(lock) {
        key?.let { load(ctx).optJSONObject(it)?.optString("uri") }?.takeIf { it.startsWith("content://") }?.let(Uri::parse) ?: MAIN
    }

    /** [uri] was picked for [key]: the chooser opens beside it next time. */
    fun picked(ctx: Context, key: String?, uri: Uri?) {
        if (key == null || uri == null || uri.scheme != "content") return
        synchronized(lock) {
            val all = load(ctx)
            all.put(key, JSONObject().put("uri", uri.toString()).put("at", System.currentTimeMillis()))
            // The oldest go once there are too many (chats come and go).
            if (all.length() > MOST) {
                val keys = all.keys().asSequence().toList().sortedBy { all.optJSONObject(it)?.optLong("at") ?: 0L }
                for (k in keys.take(all.length() - MOST)) all.remove(k)
            }
            runCatching { file(ctx).writeText(all.toString()) }
        }
    }

    /** A chat or project went: its place goes with it. */
    fun forget(ctx: Context, key: String) = synchronized(lock) {
        val all = load(ctx)
        if (all.remove(key) != null) runCatching { file(ctx).writeText(all.toString()) }
    }

    fun chat(id: String?) = id?.let { "chat:$it" }
    fun code(project: String?) = project?.let { "code:$it" }
    fun tool(id: String) = "tool:$id"
}

/** The phone's file chooser for one file, opening at [start] (see [FileStart]). */
class OpenDocumentAt : ActivityResultContracts.OpenDocument() {
    var start: Uri? = null
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).apply { start?.let { putExtra(DocumentsContract.EXTRA_INITIAL_URI, it) } }
}

/** The phone's file chooser for several files, opening at [start] (see [FileStart]). */
class OpenDocumentsAt : ActivityResultContracts.OpenMultipleDocuments() {
    var start: Uri? = null
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).apply { start?.let { putExtra(DocumentsContract.EXTRA_INITIAL_URI, it) } }
}
