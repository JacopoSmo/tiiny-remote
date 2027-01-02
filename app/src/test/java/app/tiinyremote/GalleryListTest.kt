package app.tiinyremote

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.io.File

/** The Gallery's list (5.9.5): held in memory, written in the background, its long texts in files of their own. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class GalleryListTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val dir = File(app.filesDir, "results")
    private val index = File(dir, "index.json")
    private val before = File(dir, GalleryList.BEFORE)

    /** An emoji stands across the place where the start ends. */
    private val long = "a".repeat(GalleryList.START - 1) + "😀" + " the end of a long text".repeat(200)

    private fun entry(id: String, text: String, kind: String = "transcript", at: Long = 1, folder: String = "") =
        ResultEntry(id, kind, "Title $id", emptyList(), text, "a/Model", at, folder)

    /** As an app before 5.9.5 wrote it. */
    private fun oldList(vararg e: ResultEntry) { dir.mkdirs(); index.writeText(JSONArray(e.map { it.toJson() }).toString()) }

    /** The app started again: everything written, then read anew. */
    private fun again(): ResultStore { GalleryList.forget(); return ResultStore(app) }

    @Before fun empty() { GalleryList.forget(); dir.deleteRecursively() }

    @Test
    fun anOldListIsTakenOver() {
        val was = listOf(entry("1", long, folder = "Work"), entry("2", "short"), entry("3", "a prompt ".repeat(900), kind = "image"), entry("4", long + "4", kind = DOCUMENT))
        oldList(*was.toTypedArray())
        val old = index.readText()
        assertEquals(was, ResultStore(app).all()) // at once as it was
        val now = again()
        assertEquals(old, before.readText())
        val list = now.all()
        assertEquals(listOf(long.length, 0, 0, long.length + 1), list.map { it.cutFrom })
        // Nothing is lost: each entry with its whole text is what it was.
        assertEquals(was, list.map { it.copy(text = now.whole(it), cutFrom = 0) })
        assertEquals("a".repeat(GalleryList.START - 1), list[0].text) // not half an emoji
        // An image's text stays whole in the list: its last line holds the settings.
        assertEquals(was[2], list[2])
        assertTrue(index.length() < old.length)
        // Taken over once: the next start leaves everything as it is.
        before.writeText("kept")
        assertEquals(list, again().all())
        assertEquals("kept", before.readText())
    }

    @Test
    fun anOldListWithoutLongTextsStaysAsItIs() {
        val was = listOf(entry("1", "one"), entry("2", "two"))
        oldList(*was.toTypedArray())
        assertEquals(was, ResultStore(app).all())
        assertEquals(was, again().all())
        assertFalse(before.exists())
    }

    /** A text that can't be written into its file (the phone full, say): the list keeps it whole, and nothing is replaced. */
    @Test
    fun aTakeOverThatFailsLosesNothing() {
        val was = listOf(entry("1", long), entry("2", "two"))
        oldList(*was.toTypedArray())
        File(dir, "1-text.txt/x").mkdirs() // a folder stands where the file should go
        val old = index.readText()
        assertEquals(was, ResultStore(app).all())
        assertEquals(was, again().all())
        assertEquals(old, index.readText())
        assertFalse(before.exists())
        // A change meanwhile is kept too, the long text whole in the list.
        val s = again()
        s.add(entry("3", "three", at = 3))
        assertEquals(listOf("3", "1", "2"), again().all().map { it.id })
        assertEquals(long, again().all()[1].text)
        // At the next start it works.
        File(dir, "1-text.txt").deleteRecursively()
        again().all()
        val now = again()
        assertEquals(long, now.whole(now.all()[1]))
        assertTrue(now.all()[1].cut)
    }

    /** Later too: a text whose file can't be written stays whole in the list, and everything else is saved. */
    @Test
    fun aTextWithoutItsFileStaysInTheList() {
        val s = ResultStore(app)
        s.add(entry("1", "one"))
        File(dir, "2-text.txt/x").mkdirs()
        s.add(entry("2", long, at = 2))
        s.add(entry("3", "three", at = 3))
        val now = again()
        assertEquals(listOf("3", "2", "1"), now.all().map { it.id })
        assertEquals(long, now.whole(now.all()[1]))
    }

    @Test
    fun aDamagedListIsKeptAsBad() {
        dir.mkdirs()
        index.writeText("[{\"id\":\"1\"")
        val s = ResultStore(app)
        assertEquals(emptyList<ResultEntry>(), s.all())
        assertEquals("[{\"id\":\"1\"", File(dir, "index.json.bad").readText())
        s.add(entry("2", "two"))
        assertEquals(listOf("2"), again().all().map { it.id })
    }

    @Test
    fun everyChangeIsThereAfterTheNextStart() {
        val s = ResultStore(app)
        s.add(entry("1", "one", at = 1))
        s.add(entry("2", long, at = 2))
        s.add(entry("3", "three", at = 3))
        assertEquals(listOf("3", "2", "1"), s.all().map { it.id }) // at once, before anything is written
        s.moveTo(setOf("1", "2"), "Work")
        s.renameFolder("Work", "Home")
        var now = again()
        assertEquals(listOf("", "Home", "Home"), now.all().map { it.folder })
        assertEquals(listOf("Home"), now.folders())
        assertEquals(long, now.whole(now.all()[1]))
        // Deleted and brought back, its text's file with it.
        val two = now.all()[1]
        now.trash(listOf(two))
        assertEquals(listOf("3", "1"), again().all().map { it.id })
        assertFalse(File(dir, "2-text.txt").exists())
        now = again()
        assertEquals(1, now.untrash(listOf(two)))
        now = again()
        assertEquals(listOf("3", "2", "1"), now.all().map { it.id })
        assertEquals(long, now.whole(now.all()[1]))
        assertEquals(2, now.removeFolder("Home"))
        assertEquals(listOf("", "", ""), again().all().map { it.folder })
        // Deleted for good.
        now = again()
        val last = now.all()[1]
        now.trash(listOf(last))
        now.emptyTrash(listOf("2"))
        assertEquals(0, now.untrash(listOf(last)))
        assertEquals(listOf("3", "1"), again().all().map { it.id })
    }

    /** The app ended between writing a copy and putting it in place: what is left beside the list changes nothing. */
    @Test
    fun aHalfWrittenCopyChangesNothing() {
        val s = ResultStore(app)
        s.add(entry("1", long))
        GalleryList.forget()
        File(dir, "index.json.tmp").writeText("[{\"id\":")
        File(dir, "index.json.new").writeText("[{\"id\":")
        File(dir, "1-text.txt.tmp").writeText("half")
        val now = ResultStore(app)
        assertEquals(long, now.whole(now.all().single()))
    }

    @Test
    fun aTextWhoseFileIsGoneShowsItsStart() {
        ResultStore(app).add(entry("1", long))
        val s = again()
        File(dir, "1-text.txt").delete()
        assertEquals(s.all()[0].text, s.whole(s.all()[0]))
        assertEquals(long.length, s.all()[0].chars)
    }

    /** A restore puts other files in place: nothing of today's list may be written over them. */
    @Test
    fun nothingIsWrittenOverARestore() {
        val s = ResultStore(app)
        s.add(entry("1", "one"))
        val list = GalleryList.of(dir)
        list.close(true)
        index.writeText(JSONArray(listOf(entry("9", "restored").toJson())).toString())
        s.add(entry("2", "two"))
        list.settle()
        assertTrue("restored" in index.readText())
        // It failed: today's Gallery goes on, with what was added meanwhile.
        list.close(false)
        list.settle()
        assertEquals(listOf("2", "1"), again().all().map { it.id })
    }

    @Test
    fun theOldListGoesWithTheNextVersion() {
        dir.mkdirs()
        before.writeText("x")
        val list = GalleryList.of(dir)
        list.dropBefore("5.9.5")
        assertTrue(before.exists())
        list.dropBefore("5.9.6")
        assertFalse(before.exists())
    }
}
