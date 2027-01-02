package app.tiinyremote

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.OpenableColumns
import android.text.Html
import android.util.Base64
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

/** What the Text tab was given: a picture to read with the OCR model, PDF pages to read, or a document's own text. */
sealed class TextSource(val name: String) {
    class Picture(name: String, val image: PickedImage) : TextSource(name)
    /** A PDF: its first pages as JPEG data URIs, how many it has, and the text it holds itself ([own]; blank for scans). */
    class Pages(name: String, val pages: List<String>, val total: Int, val own: String = "") : TextSource(name)
    class Document(name: String, val text: String) : TextSource(name)
}

/**
 * Opens what the user picked in the Text tab, like Tiiny Studio: photos and scans go to the OCR model, PDFs page by
 * page, and documents (Word, PowerPoint, Excel, OpenDocument, EPUB, RTF, HTML, plain text) are read right away.
 */
object DocText {
    const val MAX_PAGES = 30

    /** A PDF's own text is taken when it averages this many characters a page (spaces not counted); under it, it looks like scans. */
    const val OWN_PER_PAGE = 100

    /** The characters that count in a PDF's own text: all but spaces and line ends. */
    fun ownChars(text: String): Int = text.count { !it.isWhitespace() }

    /**
     * Which way a PDF is read unless the user says otherwise (5.8.158): "text", its own text as it stands, when it
     * holds enough of it for its [pages]; else "images", page by page with the OCR model, as every PDF was until now.
     * A scan holds none; a scan with a page number or a stamp typed over it holds a little, and stays with the images.
     */
    fun pdfRoute(own: String, pages: Int): String = if (pages > 0 && ownChars(own) >= OWN_PER_PAGE * pages) "text" else "images"

    val MIMES = arrayOf("image/*", "application/pdf", "text/*", "application/*")

    private val TEXT_EXT = setOf("txt", "md", "csv", "tsv", "json", "xml", "srt", "vtt", "log")
    private val HTML_EXT = setOf("html", "htm", "xhtml")
    private val OFFICE_EXT = setOf("docx", "docm", "pptx", "ppsx", "xlsx", "xlsm")
    private val ZIP_EXT = setOf("odt", "odp", "ods", "epub")

    /**
     * Which kind of file with codes of its own this is, by its name or its type: "odt" (any OpenDocument), "epub", "html",
     * "rtf"; null: none of them. [plain] reads its text.
     */
    internal fun marked(ext: String, mime: String): String? = when {
        ext == "epub" || mime == "application/epub+zip" -> "epub"
        ext in ZIP_EXT || mime.startsWith("application/vnd.oasis.opendocument.") -> "odt"
        ext in HTML_EXT || mime == "text/html" || mime == "application/xhtml+xml" -> "html"
        ext == "rtf" || "rtf" in mime -> "rtf"
        else -> null
    }

    /** The text of a file of that [kind] ([marked]). */
    internal fun plain(bytes: ByteArray, kind: String): String = when (kind) {
        "html" -> html(TextBytes.decode(bytes))
        "rtf" -> rtf(TextBytes.decode(bytes))
        else -> zipText(bytes, kind)
    }

    fun open(ctx: Context, uri: Uri): TextSource {
        // Without a name from the other app: the address's last part where it ends like a file's (Docs.read goes by it too).
        var name = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { '.' in it } ?: "document"
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.let { name = it }
        }
        val mime = ctx.contentResolver.getType(uri) ?: ""
        val ext = name.substringAfterLast('.', "").lowercase()
        return when {
            ext == "pdf" || mime == "application/pdf" -> pdf(ctx, uri, name)
            ext in setOf("tif", "tiff") || mime == "image/tiff" ->
                throw MediaException("TIFF can't be opened on Android: save the page as PNG, JPG or PDF instead.")
            mime.startsWith("image/") || ext in setOf("png", "jpg", "jpeg", "webp", "heic", "heif", "gif", "bmp") ->
                TextSource.Picture(name, Inputs.image(ctx, uri))
            // Word, PowerPoint and Excel by the reader Chat uses (5.8.28: this one read only an .xlsx's texts, not its
            // numbers, and left out footnotes).
            // 5.8.77: their macro and show variants too (.docm, .ppsx, .xlsm went to the older reader below: an .xlsm
            // without its numbers, a .docm without its footnotes).
            ext in OFFICE_EXT -> Docs.read(ctx, uri).let { f -> TextSource.Document(name, f.full ?: f.text) }
            ext in setOf("doc", "xls", "ppt") -> throw MediaException("Old Office files (.$ext) can't be read here: save it as .${ext}x or PDF.")
            // Every other document by the same reader (5.9.4), text files up to 50 MB here.
            marked(ext, mime) != null || ext in TEXT_EXT || mime.startsWith("text/") || mime.contains("json") || mime.contains("xml") ->
                Docs.read(ctx, uri, textMax = 50L * 1024 * 1024).let { f -> TextSource.Document(name, f.full ?: f.text) }
            else -> throw MediaException("That kind of file can't be read: use an image, PDF or document.")
        }
    }

    /** Renders PDF pages white-backed at about 1536 px on the long side. */
    private fun pdf(ctx: Context, uri: Uri, name: String): TextSource.Pages {
        val pfd = ctx.contentResolver.openFileDescriptor(uri, "r") ?: throw MediaException("Couldn't open that PDF.")
        pfd.use {
            PdfRenderer(it).use { r ->
                val n = minOf(r.pageCount, MAX_PAGES)
                val pages = (0 until n).map { i ->
                    r.openPage(i).use { page ->
                        val k = 1536.0 / maxOf(page.width, page.height)
                        val bmp = Bitmap.createBitmap((page.width * k).toInt().coerceAtLeast(1), (page.height * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        val out = ByteArrayOutputStream()
                        bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
                        bmp.recycle()
                        "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                    }
                }
                if (pages.isEmpty()) throw MediaException("That PDF has no pages.")
                // The text the PDF holds itself (5.8.158), as Chat's attachments take it: whole, exact and without the
                // model. A PDF it can't be taken from (protected, damaged, too large for the phone) is read as images.
                val own = try {
                    ctx.contentResolver.openInputStream(uri)?.use { Docs.pdf(ctx, it, name) }.orEmpty().lines().joinToString("\n") { l -> l.trimEnd() }.trim()
                } catch (e: Throwable) {
                    ApiLog.add("Read text: the PDF's own text couldn't be taken (${e.javaClass.simpleName}); it is read as images", "Create")
                    ""
                }
                return TextSource.Pages(name, pages, r.pageCount, own)
            }
        }
    }

    private fun zipText(bytes: ByteArray, ext: String): String {
        val parts = sortedMapOf<String, String>(compareBy({ it.length }, { it }))
        // An EPUB's index (5.8.157): META-INF/container.xml names the package file, whose spine is the reading order.
        val index = HashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val n = e.name
                if (ext == "epub" && (n == "META-INF/container.xml" || n.endsWith(".opf", true))) {
                    index[n] = String(Inputs.readCapped(z, 8L * 1024 * 1024, "A part of that document"))
                    continue
                }
                val wanted = when (ext) {
                    "epub" -> Regex(".*\\.x?html?", RegexOption.IGNORE_CASE).matches(n)
                    else -> n == "content.xml"
                }
                if (wanted) {
                    parts[n] = String(Inputs.readCapped(z, 30L * 1024 * 1024, "A part of that document"))
                    if (parts.values.sumOf { it.length } > 40_000_000) throw MediaException("That document is too big to read here.")
                }
            }
        }
        if (parts.isEmpty()) throw MediaException("Couldn't find the text in that document.")
        // The book's own order (5.8.157). Until now the parts came by the length of their names and then A to Z, which
        // is right for "ch1 … ch10" and wrong for a book whose files are called by their titles, or "intro", "part-a",
        // "appendix". Without a readable index, the old order.
        val inOrder = if (ext == "epub") epubOrder(index, parts.keys)?.map { parts.getValue(it) } else null
        return (inOrder ?: parts.values).joinToString("\n\n") { if (ext == "epub") html(it) else xml(it) }
    }

    /** The value of [name] in a tag's attributes; null when it isn't there. */
    internal fun attr(tag: String, name: String): String? =
        Regex("(?:^|\\s)" + Regex.escape(name) + "\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')").find(tag)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }

    /**
     * The names of an EPUB's text parts in reading order, from its index ([index]: META-INF/container.xml and the
     * package file it names, by their names in the archive); null when the index is missing, can't be read, or names
     * none of [names]. Parts the spine doesn't list (a cover page, the table of contents as its own page) are left
     * out: the spine is the book. Unless the spine names a part that isn't found: then the rest follows at the end.
     */
    internal fun epubOrder(index: Map<String, String>, names: Collection<String>): List<String>? {
        val opfName = index["META-INF/container.xml"]?.let { c -> Regex("<(?:\\w+:)?rootfile\\b([^>]*)>").find(c)?.let { attr(it.groupValues[1], "full-path") } }
            ?: index.keys.firstOrNull { it.endsWith(".opf", true) } ?: return null
        val opf = index[opfName] ?: index.entries.firstOrNull { it.key.endsWith(".opf", true) }?.value ?: return null
        val base = opfName.substringBeforeLast('/', "")
        val hrefs = Regex("<(?:\\w+:)?item\\b([^>]*)>").findAll(opf).mapNotNull { m ->
            (attr(m.groupValues[1], "id") ?: return@mapNotNull null) to (attr(m.groupValues[1], "href") ?: return@mapNotNull null)
        }.toMap()
        val have = names.toSet()
        var lost = false
        val order = Regex("<(?:\\w+:)?itemref\\b([^>]*)>").findAll(opf).mapNotNull { m ->
            val href = hrefs[attr(m.groupValues[1], "idref") ?: return@mapNotNull null] ?: return@mapNotNull null.also { lost = true }
            val plain = runCatching { java.net.URLDecoder.decode(unescape(href).substringBefore('#').replace("+", "%2B"), "UTF-8") }.getOrNull() ?: return@mapNotNull null.also { lost = true }
            // Relative to the package file's folder; "." and ".." taken out.
            val path = ArrayList<String>()
            for (seg in (if (plain.startsWith("/")) plain.drop(1) else if (base.isEmpty()) plain else "$base/$plain").split('/')) when (seg) {
                "", "." -> Unit
                ".." -> if (path.isNotEmpty()) path.removeAt(path.size - 1)
                else -> path += seg
            }
            path.joinToString("/").takeIf { it in have }.also { if (it == null) lost = true }
        }.distinct().toList()
        // A chapter the index names but the archive holds under another name: nothing is left out then. The parts not
        // placed follow at the end, in the old order.
        return order.ifEmpty { null }?.let { if (lost) it + names.filter { n -> n !in it } else it }
    }

    /** OpenDocument XML to text: paragraphs and rows become lines. */
    private fun xml(s: String): String = unescape(
        s.replace(Regex("<text:tab/>"), "\t")
            .replace(Regex("<text:line-break/>"), "\n")
            .replace(Regex("</text:p>|</text:h>|</table:table-row>"), "\n")
            .replace(Regex("</table:table-cell>"), "\t")
            .replace(Regex("<[^>]+>"), ""),
    ).replace(Regex("\n{3,}"), "\n\n")

    private fun html(s: String): String =
        Html.fromHtml(s.replace(Regex("(?is)<(script|style|head)[^>]*>.*?</\\1>"), ""), Html.FROM_HTML_MODE_LEGACY).toString()
            .replace('￼', ' ').replace(Regex("\n{3,}"), "\n\n")

    /** RTF's words for single characters, which went with the other control words (5.8.157): a dash, a quote, a bullet. */
    private val RTF_CHARS = mapOf(
        "emdash" to "—", "endash" to "–", "lquote" to "‘", "rquote" to "’", "ldblquote" to "“", "rdblquote" to "”",
        "bullet" to "•", "emspace" to " ", "enspace" to " ", "line" to "\n", "cell" to "\t", "row" to "\n",
    )

    // \\uN with none, one or two stand-ins after it (each a byte written \\'hh, or one plain character).
    private val RTF_U0 = Regex("\\\\u(-?\\d{1,6}) ?()")
    private val RTF_U1 = Regex("\\\\u(-?\\d{1,6}) ?((?:\\\\'[0-9a-fA-F]{2}|[^\\\\{}\n])?)")
    private val RTF_U2 = Regex("\\\\u(-?\\d{1,6}) ?((?:\\\\'[0-9a-fA-F]{2}|[^\\\\{}\n]){0,2})")

    private val RTF_NOT_TEXT = setOf("fonttbl", "colortbl", "stylesheet", "info", "pict")

    /**
     * [s] without the groups that hold no text: fonts, colours, styles, the file's details, images, and every {\* …}.
     * An empty {} stays in place of each, so a control word before it still ends there ("\b{…}Dear" read "\bDear").
     */
    private fun withoutGroups(s: String): String {
        fun noText(from: Int): Boolean {
            var i = from
            while (i < s.length && s[i].isWhitespace()) i++
            if (i + 1 >= s.length || s[i] != '\\') return false
            if (s[i + 1] == '*') return true
            val end = (i + 1 until s.length).firstOrNull { !s[it].isLetter() } ?: s.length
            return s.substring(i + 1, end) in RTF_NOT_TEXT
        }
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            if (s[i] == '\\' && i + 1 < s.length) { out.append(s, i, i + 2); i += 2; continue }
            if (s[i] != '{' || !noText(i + 1)) { out.append(s[i++]); continue }
            var depth = 1
            i++
            while (i < s.length && depth > 0) {
                when (s[i]) { '\\' -> i++; '{' -> depth++; '}' -> depth-- }
                i++
            }
            out.append("{}")
        }
        return out.toString()
    }

    /**
     * A rough RTF reader: drops groups like fonts, colours and images (5.9.4: an image written for old readers came as pages
     * of its bytes in hex), control words, keeps the text.
     *
     * 5.8.157, its characters: a byte written as \'hh is read in the file's own code page (\ansicpg1250 for Central
     * European, 1251 for Cyrillic; 1252 when none is named), and several in a row together, as East Asian code pages
     * need. Until now each was taken as Latin-1: "ž" came as "\u009e", Cyrillic as accented Latin letters. And \uN,
     * RTF's way of writing any other character, is that character: it was dropped as a control word, with the "?"
     * written after it for old readers left standing in its place.
     */
    internal fun rtf(s: String): String {
        // A line end in the file is none in the text, but it ends a control word; \{ \} and \\ are those characters
        // themselves, set aside until the codes are gone (5.9.4).
        // A backslash before the line end is a new paragraph (a Mac's TextEdit writes every one so).
        var t = withoutGroups(s).replace("\\\\", "\uE000").replace("\\{", "\uE001").replace("\\}", "\uE002")
            .replace(Regex("\\\\(?:\\r\\n|\\r|\\n)"), "\\\\par ")
            .replace(Regex("(\\\\[a-zA-Z]+-?\\d*)[\\r\\n]+"), "$1 ").replace(Regex("[\\r\\n]+"), "")
        t = t.replace(Regex("\\\\par[d]?\\b ?"), "\n").replace(Regex("\\\\tab\\b ?"), "\t")
        // \uN, then as many stand-ins for old readers as \ucN says (one when it says nothing): those are skipped.
        val standIns = Regex("\\\\uc(\\d)\\b").find(s)?.groupValues?.get(1)?.toInt() ?: 1
        t = t.replace(when (standIns) { 0 -> RTF_U0; 1 -> RTF_U1; else -> RTF_U2 }) { m ->
            val n = m.groupValues[1].toInt().let { if (it < 0) it + 65536 else it }
            if (n in 0..0xFFFF) n.toChar().toString() else m.groupValues[2]
        }
        val page = Regex("\\\\ansicpg(\\d{3,5})\\b").find(s)?.groupValues?.get(1)
        val charset = page?.let { p -> listOf("windows-$p", "x-windows-$p", "cp$p", "ms$p").firstNotNullOfOrNull { runCatching { java.nio.charset.Charset.forName(it) }.getOrNull() } }
            ?: java.nio.charset.Charset.forName("windows-1252")
        t = t.replace(Regex("(?:\\\\'[0-9a-fA-F]{2})+")) { m ->
            String(m.value.split("\\'").filter { it.isNotEmpty() }.map { it.toInt(16).toByte() }.toByteArray(), charset)
        }
        t = t.replace(Regex("\\\\(" + RTF_CHARS.keys.joinToString("|") + ")\\b ?")) { RTF_CHARS.getValue(it.groupValues[1]) }
        t = t.replace(Regex("\\\\[a-zA-Z]+-?\\d* ?"), "").replace(Regex("[{}]"), "")
            .replace('\uE000', '\\').replace('\uE001', '{').replace('\uE002', '}')
        return t.replace(Regex("\n{3,}"), "\n\n")
    }

    // 5.8.156: numbered ones too (&#8364; &#x20AC;).
    internal fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace(Regex("&#(x[0-9a-fA-F]{1,6}|[0-9]{1,7});")) { m ->
            val v = m.groupValues[1]
            (if (v.startsWith("x")) v.drop(1).toIntOrNull(16) else v.toIntOrNull())?.takeIf { Character.isValidCodePoint(it) }
                ?.let { String(Character.toChars(it)) } ?: m.value
        }
        .replace("&amp;", "&")
}
