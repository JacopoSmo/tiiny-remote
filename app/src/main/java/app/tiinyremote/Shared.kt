package app.tiinyremote

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Shared into the app from another one (Android's share menu): text or a link, up to 3 images, or a document. You
 * choose where it goes (Chat, or Translate for text); nothing is sent by itself: it's attached, ready to ask about.
 */
object Shared {
    class Incoming(val text: String?, val subject: String?, val uris: List<Uri>, val mime: String)

    val incoming = MutableStateFlow<Incoming?>(null)

    /**
     * What [i] shares, if it's a share (else nothing changes). Another app's files only (content:), never this app's
     * own (a share can't make the app attach its own results), nor a path on the phone (file:).
     */
    fun take(ctx: Context, i: Intent?) = runCatching {
        if (i == null || (i.action != Intent.ACTION_SEND && i.action != Intent.ACTION_SEND_MULTIPLE)) return@runCatching
        @Suppress("DEPRECATION")
        val uris = if (i.action == Intent.ACTION_SEND_MULTIPLE) (i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM) ?: arrayListOf()).filterNotNull()
        else listOfNotNull(i.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)
        // Styled text (notes, mail) comes as a CharSequence.
        val text = i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.takeIf { it.isNotBlank() }?.take(100_000)
        val own = ctx.packageName + ".files"
        val files = uris.filter { it.scheme == "content" && it.authority != own }.take(5)
        if (text == null && files.isEmpty()) return@runCatching
        incoming.value = Incoming(text, i.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString(), files, i.type ?: "")
    }

    /** An image? Asked of the app that shared it (off the main thread); the share's own type if it doesn't say. */
    fun isImage(ctx: Context, u: Uri, shareType: String) =
        (runCatching { ctx.contentResolver.getType(u) }.getOrNull() ?: shareType).startsWith("image/")
}

/** Where something shared into the app goes: Chat (attached, ready to ask) or Translate (text). */
@Composable
fun SharedDialog(inc: Shared.Incoming, st: StudioViewModel, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    // Which are images: asked off the main thread (a slow app can't freeze this one).
    // Null until known: Chat waits for it (else images would be read as documents).
    var known by remember(inc) { mutableStateOf<List<Uri>?>(if (inc.uris.isEmpty()) emptyList() else null) }
    androidx.compose.runtime.LaunchedEffect(inc) { known = withContext(Dispatchers.IO) { inc.uris.filter { Shared.isImage(ctx, it, inc.mime) } } }
    val images = known.orEmpty()
    val docs = if (known == null) emptyList() else inc.uris - images.toSet()
    val what = listOfNotNull(
        inc.text?.let { "text: “${it.replace(Regex("\\s+"), " ").take(80)}${if (it.length > 80) "…" else ""}”" },
        images.size.takeIf { it > 0 }?.let { if (it == 1) "1 image" else "$it images" + if (it > MultiImage.MAX) " (the first ${MultiImage.MAX} go)" else "" },
        docs.size.takeIf { it > 0 }?.let { if (it == 1) "1 document" else "$it documents (the first goes)" },
    ).joinToString(" · ")
    fun toChat() = scope.launch {
        try {
            val picked = withContext(Dispatchers.IO) {
                // Images are saved anew (no location or camera details), documents read as text, as when picked in the app.
                val imgs = images.take(MultiImage.MAX).map { Inputs.image(ctx, it) }
                val doc = docs.firstOrNull()?.let { Docs.read(ctx, it) }
                imgs to doc
            }
            val draft = listOfNotNull(inc.subject?.takeIf { s -> inc.text?.contains(s) != true }, inc.text).joinToString("\n").ifBlank { null }
            st.handToChat(picked.first, picked.second, draft)
            Nav.request.value = "chat"
            onDone()
        } catch (e: Exception) {
            error = "Couldn't read what was shared: ${e.message}"
        }
    }
    ScaledAlertDialog(
        onDismissRequest = onDone,
        title = { ClosableTitle(onDone) { Text("↗ Shared with Tiiny Remote") } },
        text = {
            Column {
                Text(what, style = MaterialTheme.typography.bodyMedium)
                Text("Attached in Chat, ready to ask about: nothing goes out until you send it.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = { toChat() }, enabled = known != null) { BtnLabel(if (known == null) "Checking…" else "Chat", symbol = SIGN_CHAT) }
            if (inc.text != null && inc.uris.isEmpty()) TextButton(onClick = {
                Nav.translateText.value = inc.text
                Nav.request.value = "translate"
                onDone()
            }) { BtnLabel("Translate", symbol = SIGN_TRANSLATE) }
        },
        dismissButton = { TextButton(onClick = onDone) { BtnLabel("Cancel", symbol = "✕") } },
    )
}
