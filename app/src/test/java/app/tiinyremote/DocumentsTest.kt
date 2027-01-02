package app.tiinyremote

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** The one reader of documents (Docs.read): what Chat, Projects, the Gallery, Translate and Share get of a file. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class DocumentsTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun file(name: String, bytes: ByteArray): Uri = Uri.parse("content://files.example/$name").also { u ->
        shadowOf(ctx.contentResolver).registerInputStreamSupplier(u) { bytes.inputStream() }
    }

    private fun zip(vararg parts: Pair<String, String>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z -> for ((n, t) in parts) { z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
    }.toByteArray()

    /** 5.9.4: these went into Chat, Projects, the Gallery and Translate with their raw codes. */
    @Test
    fun rtfAndWebPagesComeAsText() {
        val rtf = Docs.read(ctx, file("letter.rtf", "{\\rtf1\\ansi{\\fonttbl{\\f0 Arial;}}Dear Anna,\\par caf\\'e9 at 5}".toByteArray())).text
        assertEquals("Dear Anna,\ncafé at 5", rtf)
        val page = Docs.read(ctx, file("page.html", "<html><head><title>x</title><style>p{color:red}</style></head><body><p>Dose: 5&nbsp;mg &amp; water</p><script>run()</script></body></html>".toByteArray())).text
        assertTrue(page, "Dose" in page && "& water" in page)
        assertFalse(page, "<p>" in page || "color:red" in page || "run()" in page)
        // Code's ＋ keeps the page's code: there it is what is worked on.
        assertTrue("<p>x</p>" in Docs.read(ctx, file("index.html", "<html><body><p>x</p></body></html>".toByteArray()), source = true).text)
    }

    @Test
    fun openDocumentAndEpub() {
        assertEquals("One\nTwo & three", Docs.read(ctx, file("note.odt", zip("mimetype" to "x", "content.xml" to "<office:text><text:p>One</text:p><text:p>Two &amp; three</text:p></office:text>"))).text)
        fun row(a: String, b: String) = "<table:table-row><table:table-cell><text:span>$a</text:span></table:table-cell><table:table-cell>$b</table:table-cell></table:table-row>"
        assertEquals("a\tb\nc\td", Docs.read(ctx, file("table.ods", zip("content.xml" to row("a", "b") + row("c", "d")))).text)
        val book = Docs.read(ctx, file("book.epub", zip("OEBPS/a.xhtml" to "<html><body><p>Chapter one</p></body></html>"))).text
        assertEquals("Chapter one", book)
    }

    /** An image in an RTF file is bytes in hex, once for new readers and once for old ones: none of it is text. */
    @Test
    fun anImageInRtfIsNoText() = assertEquals("before after",
        DocText.rtf("{\\rtf1 before {\\*\\shppict{\\pict{\\*\\blipuid 00ff}\\pngblip 89504e47}}{\\nonshppict{\\pict{\\*\\blipuid 00ff}\\wmetafile8 0100090000}}after}").trim())

    /** As the format says: a line end in the file is none in the text, a group ends the word before it, \\{ is a brace. */
    @Test
    fun rtfAsTheFormatSays() {
        assertEquals("one two\nthree", DocText.rtf("{\\rtf1 one\r\n two\\par\r\nthree}"))
        assertEquals("Dear Anna", DocText.rtf("{\\rtf1\\b{\\*\\bkmkstart x}Dear Anna}"))
        assertEquals("a {b} c\\d", DocText.rtf("{\\rtf1 a \\{b\\} c\\\\d}"))
        assertEquals("1\t2\t\n", DocText.rtf("{\\rtf1 1\\cell 2\\cell\\row}"))
        // A backslash at the line's end is a new paragraph; the word after it stays.
        assertEquals("one\nSecond line", DocText.rtf("{\\rtf1 one\\\nSecond line}"))
    }

    @Test
    fun plainTextStaysAsItIs() {
        assertEquals("a < b && c\n{x}", Docs.read(ctx, file("code.txt", "a < b && c\n{x}".toByteArray())).text)
        assertEquals("{\"a\": \"<b>\"}", Docs.read(ctx, file("data.json", "{\"a\": \"<b>\"}".toByteArray())).text)
        assertNull(DocText.marked("txt", "text/plain"))
        assertNull(DocText.marked("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
        assertEquals("odt", DocText.marked("", "application/vnd.oasis.opendocument.spreadsheet"))
        assertEquals("rtf", DocText.marked("", "text/rtf"))
    }

    /** Create → Read text takes the same reader, and the whole of a long text. */
    @Test
    fun readTextTakesTheWholeText() {
        val long = "word ".repeat(20_000).trim()
        val got = DocText.open(ctx, file("long.txt", long.toByteArray())) as TextSource.Document
        assertEquals(long, got.text)
        assertEquals("Dear Anna", (DocText.open(ctx, file("l.rtf", "{\\rtf1 Dear Anna}".toByteArray())) as TextSource.Document).text)
    }
}
