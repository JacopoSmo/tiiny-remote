package app.tiinyremote

import org.json.JSONArray
import java.io.File
import java.util.concurrent.Executors

/**
 * The Gallery's list (index.json), held in memory after the first read (5.9.5). Every change works on it at once and is
 * written in the background, in order, by one writer; until then each change read the whole list and wrote it again on
 * the screen's thread, every long text in it.
 *
 * A long text (over [START] characters) lives in a file of its own beside the entry's other files ([textFile]); the list
 * keeps its start, for the card and the pickers. In memory an entry holds its text whole until that file is written, so
 * the list on the phone is complete at every moment: with the whole text, or with its start and the file.
 *
 * One for each folder, whoever asks ([of]): a second copy of the app's page must not write over what the first still has
 * to write.
 */
internal class GalleryList private constructor(private val dir: File) {
    private val index = File(dir, "index.json")
    private var held: List<ResultEntry>? = null
    /** Something in [held] isn't written yet. */
    private var changed = false
    /** Taking over the old list failed: whole texts stay in the list, as before 5.9.5, until the next start tries again. */
    private var plain = false
    /** A restore puts other files in place: nothing more is written (the app closes after it). */
    private var closed = false
    private var failed = false
    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "gallery-list").apply { isDaemon = true } }

    fun textFile(id: String) = File(dir, "$id-text.txt")

    @Synchronized
    fun all(): List<ResultEntry> = held ?: read().also { list ->
        held = list
        if (list.any(::wantsFile)) writer.execute { takeOver() }
    }

    /** One change: at once in memory, then written in the background. */
    @Synchronized
    fun change(what: (List<ResultEntry>) -> List<ResultEntry>) {
        held = what(all())
        changed = true
        writer.execute { save() }
    }

    /** The whole text of [e]; reads its file, so not on the screen's thread. Its start, where the file is gone. */
    fun whole(e: ResultEntry): String {
        if (!e.cut) return e.text
        return try {
            textFile(e.id).readText()
        } catch (x: Exception) {
            ApiLog.add("Gallery: a long text couldn't be read (${LogWords.why(x)}): its first ${e.text.length} of ${e.cutFrom} characters are shown", "Create", isProblem = true)
            e.text
        }
    }

    /** Waits until every change made so far is on the phone (a backup reads the files themselves). */
    fun settle() { runCatching { writer.submit { save() }.get() } }

    /** For a restore: everything written, then nothing more. [on] false: the restore failed, as before. */
    fun close(on: Boolean) {
        if (on) settle()
        synchronized(this) { closed = on }
        if (!on) writer.execute { save() }
    }

    private fun read(): List<ResultEntry> = try {
        parse(index)
    } catch (e: Exception) {
        keepBad(index, "The Gallery's list")
        emptyList()
    }

    private fun parse(f: File): List<ResultEntry> {
        val a = JSONArray(f.readText())
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(ResultEntry::fromJson) }
    }

    private fun json(list: List<ResultEntry>): String = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()

    private fun wantsFile(e: ResultEntry) = !e.cut && e.kind in TEXT_KINDS && e.text.length > START

    /** [e] with its long text written into a file of its own and only the start left in it; any other as it is. */
    private fun aside(e: ResultEntry): ResultEntry {
        if (!wantsFile(e)) return e
        atomicWrite(textFile(e.id), e.text)
        // Not through the middle of a character of two halves (an emoji).
        val at = if (e.text[START - 1].isHighSurrogate()) START - 1 else START
        return e.copy(text = e.text.take(at), cutFrom = e.text.length)
    }

    /** What was written takes the place of what was held, entry by entry: one changed meanwhile keeps its change. */
    @Synchronized
    private fun hold(was: List<ResultEntry>, now: List<ResultEntry>) {
        val by = java.util.IdentityHashMap<ResultEntry, ResultEntry>()
        was.forEachIndexed { i, e -> if (now[i] !== e) by[e] = now[i] }
        if (by.isNotEmpty()) held = held?.map { by[it] ?: it }
    }

    private fun save() {
        val (was, whole) = synchronized(this) {
            if (!changed || closed) return
            changed = false
            held.orEmpty() to plain
        }
        try {
            dir.mkdirs()
            // A text whose own file can't be written stays whole in the list: the list is saved all the same.
            val now = if (whole) was else was.map { e -> try { aside(e) } catch (x: Exception) { e } }
            atomicWrite(index, json(now))
            hold(was, now)
            failed = false
        } catch (e: Exception) {
            synchronized(this) { changed = true } // the next change writes this one too
            if (!failed) ApiLog.add("Gallery: its list couldn't be saved (${LogWords.why(e)}); tried again at the next change", "Create", isProblem = true)
            failed = true
        }
    }

    /**
     * The list of an app before 5.9.5, its long texts in it, put into the new form: written beside the old one, read back
     * and compared entry by entry; only then it takes the old one's place, and the old one stays as [BEFORE] until the
     * next version. Anything else: the old list stays as it is, and the next start tries again.
     */
    private fun takeOver() {
        val was = synchronized(this) { if (closed) return; held.orEmpty() }
        val fresh = File(dir, index.name + ".new")
        try {
            val now = was.map(::aside)
            atomicWrite(fresh, json(now))
            val back = parse(fresh)
            val same = back.size == was.size && was.indices.all { i -> back[i].copy(text = whole(back[i]), cutFrom = 0) == was[i].copy(text = whole(was[i]), cutFrom = 0) }
            if (!same) throw IllegalStateException("read back differently")
            val before = File(dir, BEFORE)
            if (!before.exists()) {
                val part = File(dir, "$BEFORE.part")
                index.copyTo(part, overwrite = true)
                if (!part.renameTo(before)) throw java.io.IOException("no copy of the old list")
            }
            if (!fresh.renameTo(index)) throw java.io.IOException("the new list couldn't take its place")
            hold(was, now)
            ApiLog.add("Gallery: ${count(now.count { it.cut }, "long text")} moved out of its list into files of their own; the list as it was is kept until the next version", "Create")
        } catch (e: Exception) {
            fresh.delete()
            synchronized(this) { plain = true }
            ApiLog.add("Gallery: its list stays in the old form (${LogWords.why(e)}); tried again at the next start", "Create", isProblem = true)
        }
    }

    /** At the start, with the app's [version]: the old list goes once a version after 5.9.5 runs. */
    fun dropBefore(version: String) {
        if (NasAgent.older("5.9.5", version)) File(dir, BEFORE).delete()
    }

    companion object {
        /** So much of a long text stays in the list: what a closed card shows of it. */
        const val START = CARD_TEXT
        /** The list as an app before 5.9.5 left it. */
        const val BEFORE = "index.json.before-5.9.5"

        private val lists = HashMap<String, GalleryList>()

        fun of(dir: File): GalleryList = synchronized(lists) { lists.getOrPut(dir.canonicalPath) { GalleryList(dir) } }

        /** Before the app is shut down for good: what is still to be written, for a few seconds at most. */
        fun settleAll() = synchronized(lists) { lists.values.toList() }.forEach { l ->
            runCatching { l.writer.submit { l.save() }.get(5, java.util.concurrent.TimeUnit.SECONDS) }
        }

        /** As after a new start of the app (tests): what was held is read again. */
        internal fun forget() = synchronized(lists) { lists.values.forEach { it.settle() }; lists.clear() }
    }
}
