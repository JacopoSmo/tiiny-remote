package app.tiinyremote

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * What's being typed in a form, kept while the screen is rebuilt (turning a tablet or a foldable, where Android 16
 * no longer keeps an app upright). Only in memory, never written anywhere (some fields are passwords and keys), and
 * gone when the form is left for good. [key] is what remember(key) was: when it changes (saved), the field starts
 * again from it.
 */
internal object Drafts {
    val states = HashMap<String, Pair<Any?, MutableState<*>>>()
}

@Suppress("UNCHECKED_CAST")
@Composable
internal fun <T> rememberDraft(key: Any?, name: String, init: () -> T): MutableState<T> {
    val activity = LocalContext.current.activity()
    val state = remember(key) {
        val kept = Drafts.states[name]
        if (kept != null && kept.first == key) kept.second as MutableState<T>
        else mutableStateOf(init()).also { Drafts.states[name] = key to it }
    }
    DisposableEffect(name) {
        onDispose { if (activity?.isChangingConfigurations != true) Drafts.states.remove(name) }
    }
    return state
}

/** The activity a page stands in, also behind a wrapper; null outside one. */
internal tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}
