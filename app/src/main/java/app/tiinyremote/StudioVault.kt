package app.tiinyremote
import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import app.tiinyremote.StudioViewModel.Undo
import app.tiinyremote.StudioViewModel.ToChat
import app.tiinyremote.StudioViewModel.ChatSpeed

// StudioViewModel: the copies of chats the Tiiny keeps (its vault).

/** The days the Tiiny keeps chats for (yyyy-MM-dd, oldest first), or the reason it couldn't tell. */
fun StudioViewModel.tiinyChatDays(onDone: (List<String>?, String?) -> Unit) {
    viewModelScope.launch {
        val out = withContext(Dispatchers.IO) {
            try {
                val r = client().request("GET", "/kb/conversation_days?limit=500", null, 30)
                if (!r.ok) null to r.error()
                else {
                    val t = r.text.trim()
                    val arr = when {
                        t.startsWith("[") -> JSONArray(t)
                        else -> JSONObject(t).let { o ->
                            o.optJSONArray("items") ?: o.optJSONArray("days") ?: o.optJSONArray("data") ?: o.optJSONArray("conversation_days") ?: JSONArray()
                        }
                    }
                    val day = Regex("\\d{4}-\\d{2}-\\d{2}")
                    val days = (0 until arr.length()).mapNotNull { i ->
                        when (val it = arr.opt(i)) {
                            is String -> day.find(it)?.value
                            is JSONObject -> listOf("day", "date", "conversation_day", "id").firstNotNullOfOrNull { k -> day.find(it.optString(k))?.value }
                            else -> null
                        }
                    }.distinct().sorted()
                    days to null
                }
            } catch (e: Exception) {
                null to (e.message ?: e.javaClass.simpleName)
            }
        }
        onDone(out.first, out.second)
    }
}

/** Deletes those days' chats from the Tiiny's vault (whole days; can't be undone). */
fun StudioViewModel.deleteTiinyChatDays(days: List<String>) {
    viewModelScope.launch {
        val failed = withContext(Dispatchers.IO) {
            days.filterNot { d ->
                try {
                    client().request("DELETE", "/kb/conversation_days/$d", null, 60).ok
                } catch (e: Exception) {
                    false
                }
            }
        }
        note(
            when {
                failed.isEmpty() -> "Deleted from the Tiiny: ${if (days.size == 1) "the chats of ${days[0]}" else "${days.size} days of chats"}."
                failed.size == days.size -> "The Tiiny didn't delete them (see Activity for its answer)."
                else -> "Deleted ${days.size - failed.size} of ${days.size} days; not: ${failed.joinToString(", ")}."
            },
        )
    }
}

/** Deletes at once, no question asked; the Undo bar brings them back within ten seconds. */
fun StudioViewModel.deleteMany(list: List<ResultEntry>) {
    val back = trashResults(list)
    _undo.value = Undo(if (list.size == 1) "\"${list[0].title.take(40)}\" deleted." else "${list.size} results deleted.") { back() }
}

/** Takes [list] out of the Gallery and keeps it aside for 30 s; what it returns brings it back (for an Undo). */
internal fun StudioViewModel.trashResults(list: List<ResultEntry>): () -> Unit {
    for (e in list) {
        Player.playing?.let { if (it in e.files) Player.stop() }
        if (_job.value?.result?.id == e.id) _job.value = null
    }
    store.trash(list)
    _results.value = store.all()
    val ids = list.map { it.id }
    var undone = false
    // Longer than the Undo bar can show (it may wait behind another note): emptied after 30 s.
    viewModelScope.launch(Dispatchers.IO) {
        kotlinx.coroutines.delay(30_000)
        if (!undone) {
            store.emptyTrash(ids)
            // What a song preview kept for "Continue to full song" goes with it (5.8.84: it stayed in the settings for good).
            prefs.edit().apply { ids.forEach { remove("resume_$it") } }.apply()
        }
    }
    return {
        undone = true
        if (store.untrash(list) < list.size) note("Too late for some: they were deleted for good.")
        _results.value = store.all()
    }
}

fun StudioViewModel.open(name: String) {
    if (!store.open(name)) {
        note(if (name.endsWith(".glb")) "No app on this phone opens 3D models (.glb). Install a 3D viewer, or Share the file." else "No app on this phone opens this file.")
    }
}
