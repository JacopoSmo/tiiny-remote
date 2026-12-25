package app.tiinyremote

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch

/**
 * Deleting a chat that made things (5.8.84). What its answers made with their tools (images, songs, videos, texts)
 * is in the Gallery too, and stayed there when the chat went. Now the chat's delete asks, with what is still in the
 * Gallery shown as tiles, all marked: delete all, delete the marked ones, or keep all. Undo brings back the chat and
 * what went with it. A chat that made nothing is deleted at once, as before.
 */
class ChatDeleteAsk(val id: String, val title: String, val made: List<ResultEntry>)

/** Of what a chat's answers made ([made], by message), what is still in the Gallery ([live] ids), each once, in the chat's order. */
internal fun stillInGallery(made: List<ResultEntry>, live: Set<String>): List<ResultEntry> = made.filter { it.id in live }.distinctBy { it.id }

/** The Undo line after a chat went, with [n] of its results. */
internal fun chatDeletedSaid(title: String, n: Int) =
    "\"${title.take(40)}\" deleted" + (if (n == 0) "." else if (n == 1) ", with 1 result." else ", with $n results.")

/** The chat's ✕ in History: deleted at once when it made nothing that is in the Gallery; else the window asks. */
fun StudioViewModel.askDeleteChat(id: String) {
    val title = chatList.value.firstOrNull { it.id == id }?.title ?: "Chat"
    // Its messages are read on the chats' own disk queue (a chat not opened since the app started isn't in memory).
    // A locked or unreadable encrypted chat can't say what it made: it is deleted as before.
    chatDisk.execute {
        runCatching { loadMessages(id) }
        val made = stillInGallery(_all.value[id].orEmpty().flatMap { it.results }, store.all().map { it.id }.toSet())
        viewModelScope.launch { if (made.isEmpty()) deleteChat(id) else _chatDelete.value = ChatDeleteAsk(id, title, made) }
    }
}

fun StudioViewModel.chatDeleteAnswered() { _chatDelete.value = null }

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun ChatDeleteDialog(st: StudioViewModel, ask: ChatDeleteAsk) {
    var marked by remember(ask.id) { mutableStateOf(ask.made.map { it.id }.toSet()) }
    val close = { st.chatDeleteAnswered() }
    fun go(with: List<ResultEntry>) { close(); st.deleteChat(ask.id, with) }
    ScaledAlertDialog(
        scrollText = false,
        onDismissRequest = close,
        title = { ClosableTitle(close) { Text("Delete \"${ask.title.take(40)}\"?") } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.gap)) {
                Text(
                    (if (ask.made.size == 1) "This chat made 1 result that is in the Gallery." else "This chat made ${ask.made.size} results that are in the Gallery.") +
                        " Tap one to keep it: the marked ones go with the chat.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.tight)) {
                    for (row in ask.made.chunked(3)) Row(horizontalArrangement = Arrangement.spacedBy(Space.tight)) {
                        for (e in row) MadeTile(e, st, e.id in marked, Modifier.weight(1f)) { marked = if (e.id in marked) marked - e.id else marked + e.id }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                Explain("↶ Undo, right after, brings back the chat and what went with it.")
                // A to Z, side by side (5.8.85: they stood one under the other); with words shown they wrap.
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.gap), verticalArrangement = Arrangement.spacedBy(Space.tight)) {
                DangerButton("Delete all", onClick = { go(ask.made) }, note = "Delete the chat and everything it made")
                DangerButton(
                    "Delete marked", onClick = { go(ask.made.filter { it.id in marked }) }, enabled = marked.isNotEmpty(),
                    modifier = Modifier.whyOff(off(marked.isEmpty() to "Nothing is marked: Keep all deletes only the chat.")),
                    note = "Delete the chat and the marked results; the others stay in the Gallery",
                )
                TextButton(onClick = { go(emptyList()) }) { BtnLabel("Keep all", symbol = "🧷", note = "Delete only the chat; everything it made stays in the Gallery") }
                }
            }
        },
        confirmButton = {},
    )
}

/** One thing the chat made: its image (a video's frame, a 3D model's image), else its sign and title. Marked ones have a frame and ✓. */
@Composable
private fun MadeTile(e: ResultEntry, st: StudioViewModel, marked: Boolean, modifier: Modifier, onTap: () -> Unit) {
    val shown: java.io.File? = when (e.kind) {
        "image" -> e.mainFile?.let { st.store.file(it) }
        "video" -> st.store.frameOf(e).takeIf { it.exists() }
        "mesh" -> st.store.pictureOf(e)
        else -> null
    }
    val bmp = shown?.let { rememberThumbnail(it, 256) }
    Box(
        modifier.aspectRatio(1f).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
            .hint(if (marked) "Marked: it goes with the chat. Tap to keep it" else "Kept: it stays in the Gallery. Tap to mark it")
            .clickable(onClickLabel = if (marked) "Keep it" else "Mark it", onClick = onTap)
            .then(if (marked) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)) else Modifier),
    ) {
        if (bmp != null) Image(bmp.asImageBitmap(), e.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(
            (CHOICES[e.kind]?.first?.let { "$it " } ?: "") + e.title, style = MaterialTheme.typography.labelSmall, maxLines = 4,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(6.dp),
        )
        if (marked) Text(
            "✓", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(50)).padding(horizontal = 6.dp),
        )
    }
}
