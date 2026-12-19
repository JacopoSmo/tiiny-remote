package app.tiinyremote

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The app's own note bubble (5.8.31): what a long press on a button says, and why a greyed control is off. It wraps,
 * so a note of any length is shown whole, and it stays long enough to read (3 s and more for a longer text; a tap
 * closes it). On the page it sits at the bottom; while one of the app's windows is open, inside that window (the
 * page's own would lie behind the window's shade), as "deleted · Undo" does.
 */
object NoteLayer {
    class Note(val at: Long, val text: String)

    val current = MutableStateFlow<Note?>(null)

    /** Windows open that can't show the bubble: there Android's own note is used. */
    val toastOnly = MutableStateFlow(0)

    /** Full-screen windows open (5.8.69): each shows the bubble itself, so the page's copy behind it stays away. */
    val fullScreen = MutableStateFlow(0)
}

/** Inside a window that has no bubble of its own: notes are said the old way while it is open. */
@Composable
fun NotesAsToasts() {
    DisposableEffect(Unit) {
        NoteLayer.toastOnly.value++
        onDispose { NoteLayer.toastOnly.value-- }
    }
}

@Composable
private fun Bubble(note: NoteLayer.Note, modifier: Modifier = Modifier) {
    // Long enough to read: 3 s and 50 ms a character more, 12 s at most.
    LaunchedEffect(note) {
        kotlinx.coroutines.delay((3000L + 50L * note.text.length).coerceAtMost(12_000L))
        if (NoteLayer.current.value === note) NoteLayer.current.value = null
    }
    Surface(
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        shape = RoundedCornerShape(10.dp),
        shadowElevation = 6.dp,
        modifier = modifier.clickable { if (NoteLayer.current.value === note) NoteLayer.current.value = null },
    ) {
        Text(note.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
    }
}

/** The bubble inside one of the app's windows (at the top of its text, so a long list can't push it out of sight). */
@Composable
fun NoteInline() {
    val n by NoteLayer.current.collectAsState()
    val note = n ?: return
    Bubble(note, Modifier.fillMaxWidth().padding(bottom = 8.dp))
}

/**
 * The bubble in a window over the whole screen (5.8.69: the full view of a result, the 3D view, Edit a part of an
 * image, Code's preview): at the bottom, as on the page. Before, the note was drawn on the page behind the window
 * and was seen only once the window closed. Called inside a Box that fills the window.
 */
@Composable
fun NoteInFullScreen() {
    NoteWindowOpen()
    val n by NoteLayer.current.collectAsState()
    val note = n ?: return
    Box(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 72.dp), contentAlignment = Alignment.BottomCenter) {
        Bubble(note, Modifier.widthIn(max = 520.dp))
    }
}

/** While this is shown, a window shows the bubble itself and the page's copy stays away. */
@Composable
private fun NoteWindowOpen() {
    DisposableEffect(Unit) {
        NoteLayer.fullScreen.value++
        onDispose { NoteLayer.fullScreen.value-- }
    }
}

/**
 * The bubble at the top of the status panel (5.8.70): the panel drops from the status bar over up to 85% of the
 * screen's height, and the page's bubble at the bottom could lie under it.
 */
@Composable
fun NoteInPanel() {
    NoteWindowOpen()
    val n by NoteLayer.current.collectAsState()
    val note = n ?: return
    Bubble(note, Modifier.fillMaxWidth().padding(8.dp))
}

/** The bubble on the page: at the bottom, above the system's bar. Not while one of the app's windows shows it. */
@Composable
fun NoteOnPage() {
    val n by NoteLayer.current.collectAsState()
    val windows by UndoLayer.open.collectAsState()
    val full by NoteLayer.fullScreen.collectAsState()
    val note = n ?: return
    if (windows > 0 || full > 0) return
    Box(
        Modifier.fillMaxSize().windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.safeDrawing).padding(horizontal = 16.dp, vertical = 72.dp),
        contentAlignment = Alignment.BottomCenter,
    ) { Bubble(note, Modifier.widthIn(max = 520.dp)) }
}
