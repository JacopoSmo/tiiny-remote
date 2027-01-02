package app.tiinyremote

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Screenshots and screen recordings blocked only while something secret is on screen (5.8.21): a key or token you
 * tapped 👁 Show on, an open encrypted chat, a Code file that looks secret (5.8.22). Everywhere else they work as usual.
 */
object SecureScreen {
    private val _count = MutableStateFlow(0)
    /** How many things on screen want it blocked right now. */
    val count: StateFlow<Int> = _count.asStateFlow()

    fun hold(): () -> Unit {
        _count.update { it + 1 }
        var released = false
        return { if (!released) { released = true; _count.update { (it - 1).coerceAtLeast(0) } } }
    }
}

/** Blocks screenshots while [active] is true and this is on screen. */
@Composable
fun SecureWhile(active: Boolean) {
    DisposableEffect(active) {
        val release = if (active) SecureScreen.hold() else null
        onDispose { release?.invoke() }
    }
}

/**
 * The clipboard: a secret is marked sensitive (the keyboard and Android's preview don't show it, Android 13 on) and
 * cleared after 60 seconds, if it's still there (5.8.21).
 */
object Clip {
    /**
     * Counts the app's copies: a secret is cleared only if nothing newer was copied by the app since. So every copy
     * goes through here (5.9.4: most buttons copied past this count, and an answer copied after a key was cleared with it;
     * .github/scripts/one_clipboard.py keeps it so).
     */
    @Volatile private var copies = 0

    fun copy(ctx: Context, text: String, label: String = "Tiiny Remote", secret: Boolean = false, clear: Boolean = secret) {
        val cm = ctx.getSystemService(ClipboardManager::class.java) ?: return
        val clip = ClipData.newPlainText(label, text)
        if (secret && Build.VERSION.SDK_INT >= 33) clip.description.extras = PersistableBundle().apply {
            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
        cm.setPrimaryClip(clip)
        if (clear) {
            val mine = ++copies
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                runCatching {
                    // In the background Android doesn't let the app read the clipboard (null): then it's cleared anyway,
                    // unless the app copied something newer since. On purpose: a secret left behind weighs more than
                    // something copied in another app meanwhile (which goes with it). In the foreground, only if it still holds the secret.
                    val now = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
                    if (goes(mine, now, text)) {
                        if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip() else cm.setPrimaryClip(ClipData.newPlainText("", ""))
                    }
                }
            }, 60_000)
        } else copies++
    }

    /** How many copies the app has made since it started. */
    internal val made: Int get() = copies

    /** Whether the secret [text], the app's copy number [mine], is cleared now; [now]: what the clipboard holds, null where it can't be read. */
    internal fun goes(mine: Int, now: String?, text: String): Boolean = mine == copies && (now == null || now == text)

    /** What the clipboard holds as text; blank: nothing, or the app may not look (in the background). */
    fun text(ctx: Context): String = runCatching {
        ctx.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
    }.getOrNull().orEmpty()

    /** Text that looks like it holds a key or token (a guide's command with the token, say). */
    fun looksSecret(text: String) = SECRET_WORDS.containsMatchIn(text)
    private val SECRET_WORDS = Regex("(?i)token|api[_ -]?key|password|secret|bearer ")
}

/** What a ⧉ Copy button does: puts a text on the clipboard, by [Clip]. */
@Composable
fun copier(): (String) -> Unit {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    return { Clip.copy(ctx, it) }
}
