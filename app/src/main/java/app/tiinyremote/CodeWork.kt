package app.tiinyremote

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** A coding model: a chat model made for code (by its name), or a big enough general one (20B parameters or more). */
private val CODE_NAME = Regex("(?i)coder|codestral|devstral|starcoder|codegemma|codellama")
private val PARAMS = Regex("(?i)(?<![a-z0-9])(\\d+(?:\\.\\d+)?)b(?![a-z])")

internal fun codesByName(id: String): Boolean =
    CODE_NAME.containsMatchIn(id) || (PARAMS.find(id.substringAfterLast('/'))?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0) >= 20.0

val ModelInfo.codes get() = isChat && codesByName(id)

/** The Models → Types entry for coding models (not a type the Tiiny has). */
internal const val CODING = "Coding"
/** Files from the phone (a .zip or single files): at most this many, this big each, this much together. */
internal const val ZIP_FILES = 2_000
internal const val FILE_MAX = 20_000_000L
internal const val ZIP_TOTAL = 200_000_000L

/** A round's own notes, kept apart from the project's files in its copy (5.8.22). */
internal const val ROUND_META = ".tiiny-round"

/** The request a ⇓ Pull's copy is kept under (↶ Undo puts GitHub's record back only for these). */
internal const val PULL_ROUND = "⇓ Pull from GitHub"

/** The same before 5.8.68, when Download's sign was the character ⤓: rounds kept under it are Pull rounds too. */
internal const val PULL_ROUND_OLD = "⤓ Pull from GitHub"

/** The round an undo leaves behind: the project as it was just before it, so the undo can be taken back. */
internal const val BEFORE_UNDO = "The project as it was before ↶ Undo"

/** The Tiiny's answer when a tool call's arguments came broken (HTTP 500). */
internal val TOOL_PARSE = Regex("(?i)failed to parse tool call|tool call arguments")

/**
 * A message in a project's conversation; steps are what the model did with the files ("✎ wrote index.html").
 * [reasoning]: the model's thinking, shown folded (not kept with the project's chat).
 */

/**
 * The step limit of an answer that uses tools, in Code and in Chat (5.8.146, issue #12, found by Tiiny support on
 * 29 Dec 2026). The last request used to go out without the tools, to make the model answer. A model that still wanted
 * one then wrote the call as plain text, which the app showed raw (its reading of calls passed on as text only knows
 * the tools a request offers), and the Tiiny read the whole conversation again, since the prompt began differently.
 * Now every request offers the same tools; the model is told when its last step has come, and a call that still comes
 * isn't carried out.
 */
internal object StepLimit {
    const val LAST_CODE = "(App note: this is the last step of this answer. Tool calls are no longer carried out now. " +
        "Say in a few lines what is done and what is still open.)"
    const val LAST_CHAT = "(App note: this is the last step of this answer. Tool calls are no longer carried out now. " +
        "Answer from what you have.)"

    /** ⏩ Answer now while tools ran (5.8.158): the step after them is the last, and answers without tools. */
    const val NOW_CHAT = "(App note: the user asked for the answer now. Tool calls are no longer carried out. " +
        "Answer from what you have gathered so far, directly. Mention briefly anything you couldn't finish checking.)"

    /** In Code, when a call (a file being written, say) was cut by ⏩ Answer now (5.9.4): the step after it is the last. */
    const val NOW_CODE = "(App note: the user asked for the answer now. The tool call you were writing was cut off: it was dropped, and nothing of it was carried out. " +
        "Tool calls are no longer carried out. Say in a few lines what is done and what is still open.)"

    /** Under that answer. */
    const val NOW_DROPPED = "⏩ Answer now: the step being written was dropped, and nothing of it was carried out. Send \"go on\" to let it continue."

    /** What ⏩ Answer now meets when a step of Code ends. */
    enum class Now {
        /** Not pressed, or the step was through already. */ NO,
        /** It was thinking: it goes on from that, without thinking more. */ THINKING,
        /** It was writing a call: the call is cut, so it is dropped. */ CALL,
        /** It was writing its answer: the answer ends here. */ TEXT,
        /** The call was whole already: it is carried out, and the steps after it go without thinking. */ LATER,
    }

    /** [finish]: the Tiiny's reason for ending the step; blank when the press cut it. */
    fun now(pressed: Boolean, calls: Int, finish: String, text: String): Now = when {
        !pressed -> Now.NO
        calls > 0 -> if (finish.isBlank()) Now.CALL else Now.LATER
        text.isBlank() -> Now.THINKING
        finish.isBlank() -> Now.TEXT
        else -> Now.NO
    }

    /** Under the answer, when the model still asked for a tool after ⏩ Answer now. */
    const val NOW_STILL_ASKED = "⏩ Answer now: the model still asked for a tool, which wasn't carried out. Send \"go on\" to let it continue."

    /** Under the answer, when the model still asked for a tool at the limit. */
    fun said(steps: Int) = "Stopped after $steps steps with tools: the work isn't finished. Send \"go on\" to continue."

    fun logged(steps: Int, calls: List<String>) = "the step limit ($steps) was reached and the model still asked for " +
        calls.distinct().sorted().joinToString(", ") + ": not carried out, said under the answer"

    /** What an earlier turn did with the files, for the model: an app note, marked as not the user's words. */
    fun note(steps: List<String>) = if (steps.isEmpty()) "" else "(App note, not written by the user: in the turn before, these file steps were carried out: ${steps.joinToString("; ")})\n\n"

    /**
     * The earlier messages as they are sent (role, content), and the note for the message that comes next. Until
     * 5.8.145 an answer got "(Done with the files: …)" appended; the model then took that sentence for its own and
     * wrote it again without touching a file (Tiiny support: 18 of 22 runs).
     */
    fun history(before: List<CodeMsg>): Pair<List<Pair<String, String>>, String> {
        val out = ArrayList<Pair<String, String>>()
        var pending = emptyList<String>()
        for (m in before) {
            if (m.role == "assistant") {
                if (m.text.isNotBlank()) out += m.role to m.text
                pending = pending + m.steps
            } else if (m.text.isNotBlank() || pending.isNotEmpty()) {
                out += m.role to (note(pending) + m.text).trim()
                pending = emptyList()
            }
        }
        return out to note(pending)
    }
}

data class CodeMsg(
    val role: String, val text: String, val steps: List<String> = emptyList(), val reasoning: String = "",
    /** Beside [steps], one each (5.8.160): the name a step's change to a file is kept under, "" for a step without one. */
    val edits: List<String> = emptyList(),
    /** As a chat message's (5.9.2): when, an answer's tokens and seconds over its rounds, the context it filled; 0: not known. */
    val at: Long = 0L, val tokens: Int = 0, val secs: Double = 0.0, val context: Int = 0,
)

data class CodeFile(val path: String, val size: Long)

/** Where a project goes on GitHub, and which files were last in sync there (only those are ever deleted there). */
data class GitTarget(
    val owner: String, val repo: String, val branch: String, val known: Set<String> = emptySet(), val default: String? = null,
    /** The files as they were at the last import, push or pull (path → git's id of its content): what ⇓ Pull compares with (5.8.22). */
    val base: Map<String, String> = emptyMap(),
    /** The branch's commit at that moment: Push checks GitHub hasn't moved on since. */
    val head: String? = null,
    /** Files on GitHub the app can't take (over 300 KB, binary): Push never sends or deletes them (5.8.22). */
    val skip: Set<String> = emptySet(),
)

/** ⇓ Pull: a file changed both here and on GitHub since the last sync; you choose which stays. */
data class PullConflict(val path: String, val remoteSha: String?, val mineGone: Boolean, val theirsGone: Boolean)

/**
 * Code: projects on the phone (a folder each, under the app's private files), a conversation per project with a coding
 * model on the Tiiny, and GitHub (import a repository, push a project in one commit). Ask and Learn may read the
 * files; Build may change them. Nothing runs code: the Tiiny has no place for that, but a web page can be previewed.
 */
class CodeViewModel(app: Application) : AndroidViewModel(app) {
    internal val root = File(app.filesDir, "code").apply { mkdirs() }
    internal val prefs = app.getSharedPreferences("code", Context.MODE_PRIVATE)
    internal val settings = Store(app)

    internal val _projects = MutableStateFlow(listProjects())
    val projects: StateFlow<List<String>> = _projects.asStateFlow()

    internal val _current = MutableStateFlow(prefs.getString("current", null)?.takeIf { File(root, it).isDirectory } ?: _projects.value.firstOrNull())
    val current: StateFlow<String?> = _current.asStateFlow()

    internal val _files = MutableStateFlow<List<CodeFile>>(emptyList())
    val files: StateFlow<List<CodeFile>> = _files.asStateFlow()

    internal val _msgs = MutableStateFlow<List<CodeMsg>>(emptyList())
    val msgs: StateFlow<List<CodeMsg>> = _msgs.asStateFlow()

    /** What's going on ("Writing…", "Pushing to GitHub…"), or null when idle. */
    internal val _busy = MutableStateFlow<String?>(null)
    val busy: StateFlow<String?> = _busy.asStateFlow()

    /**
     * An answer is being made (5.8.159). [busy] also says so for an undo, a push to GitHub or files being taken in,
     * and the newest answer isn't being written then: its ⏩ Answer now (shown in every step since 5.8.158) and its
     * moving stripe belong to the answer under way only.
     */
    internal val _answering = MutableStateFlow(false)
    val answering: StateFlow<Boolean> = _answering.asStateFlow()

    internal val _note = MutableStateFlow<String?>(null)
    val note: StateFlow<String?> = _note.asStateFlow()
    fun noteShown() {
        _note.value = null
    }

    internal var stop = AtomicBoolean(false)

    init {
        open(_current.value)
    }
    internal val editCount = java.util.concurrent.atomic.AtomicInteger()

    /** The steps of the answer under way that changed a file: the step's place in the list → the name its change is kept under. */
    internal val editIds = java.util.concurrent.ConcurrentHashMap<Int, String>()

    /** A project as the Gallery shows it (5.8.122): its files, their size together, when one was last changed, and whether it has a web page to preview. */
    data class ProjectCard(val name: String, val files: Int, val bytes: Long, val changed: Long, val page: Boolean)

    /** The Gallery asked for this project's preview (5.8.122): the Code page shows it once it is there. */
    internal val _previewAsked = MutableStateFlow(false)
    val previewAsked: StateFlow<Boolean> = _previewAsked.asStateFlow()

    /** ⏩ Answer now (5.8.21): the thinking stops; the model goes on from what it has thought, without more. */
    internal var answerNowFlag = AtomicBoolean(false)

    /** The last request was answered early (⏩): ↻ Again with more room shows for it too (5.8.22). */
    internal val _answeredEarly = MutableStateFlow(false)
    val answeredEarly: StateFlow<Boolean> = _answeredEarly.asStateFlow()

    /** ✎ Edit and ask again (5.8.22): what the edit took out, for ↶ Undo until the next request goes. */
    internal val _editUndo = MutableStateFlow<List<CodeMsg>?>(null)
    val editUndo: StateFlow<List<CodeMsg>?> = _editUndo.asStateFlow()

    /** ↻ Again with more room (5.8.21): the next request gets twice the room. */
    @Volatile internal var roomBoost = 1

    /** The request being answered: write_file checks a rewrite that shrinks a big file against it. */
    @Volatile internal var request = ""
    /** This round's copy of the files (set by snapshot): a file written in parts that ended much shorter comes back from it. */
    @Volatile internal var roundDir: File? = null
    /** Files written in parts in this request, with their length before (checked at its end: much shorter is said). */
    internal val partsFrom = java.util.concurrent.ConcurrentHashMap<String, Int>()
    /** This Build round's files are copied aside before its first change (one copy per round). */
    @Volatile internal var snapshotted = false

    /** The addresses this request's searches found: only those can be read (a page can't send the model elsewhere). */
    internal val webFound: MutableSet<String> = java.util.Collections.synchronizedSet(mutableSetOf())

    /** The file that looks secret (.env, a key, a token in its text) and was read in this answer; null: none. See [webTool]. */
    @Volatile internal var secretRead: String? = null

    internal class Gh(val code: Int, val text: String) {
        val ok get() = code in 200..299
        fun json() = JSONObject(text)
    }

    /**
     * Pushes the project to its repository in one commit. Files GitHub has unchanged are skipped; a file is deleted
     * there only if it was in sync with this project before and is gone here now (others in the repository stay).
     */
    /** The repository and branch the "replaces files there" question was asked for (a second Push goes through). */
    @Volatile internal var pushOverAsked: String? = null

    internal val _conflicts = MutableStateFlow<List<PullConflict>>(emptyList())
    /** ⇓ Pull's files changed on both sides: shown, and you choose for each (mine or GitHub's). */
    val conflicts: StateFlow<List<PullConflict>> = _conflicts.asStateFlow()
    @Volatile internal var pullHead: String? = null

    /** 👁 Compare (5.8.25): a conflict's two versions line by line, before choosing. */
    data class Compared(val path: String, val lines: List<Pair<Char, String>>, val note: String)
    internal val _compared = MutableStateFlow<Compared?>(null)
    val compared: StateFlow<Compared?> = _compared.asStateFlow()

    internal val _openUrl = MutableStateFlow<String?>(null)
    /** An address to open in the browser (a pull request), once. */
    val openUrl: StateFlow<String?> = _openUrl.asStateFlow()
}
