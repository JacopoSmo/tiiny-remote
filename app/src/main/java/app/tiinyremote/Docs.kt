package app.tiinyremote

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.util.zip.ZipInputStream
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.text.Html
import android.util.Base64
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** A file attached to a chat message: its name and the text read from it on the phone. */
data class PickedFile(
    val name: String, val text: String, val cut: Boolean,
    /** The whole text when [text] is only its start (5.8.21): kept with the chat, so the model can read on. */
    val full: String? = null,
)

/**
 * Reads the text of a file, on the phone, so any chat model can work with it: PDF, Word (.docx), Excel (.xlsx),
 * PowerPoint (.pptx), OpenDocument (.odt, .ods, .odp), EPUB, RTF, web pages (.html) and plain text (.txt, .md, .csv,
 * .json…). Old binary Office files (.doc, .xls, .ppt) aren't readable this way. At most 60,000 characters go to the
 * model (about 15,000 tokens). One reader for Chat, Projects, the Gallery, Translate, Share and Read text (5.9.4: the
 * OpenDocument, EPUB, RTF and HTML part was Read text's alone, and elsewhere such a file went in with its raw codes).
 */
object Docs {
    /** The kinds this reads, as the buttons say them. */
    const val KINDS = "PDF, Word, Excel, PowerPoint, OpenDocument, EPUB, RTF, web pages, text"

    const val MAX_CHARS = 60_000
    const val MAX_FILES = 5

    /** Several files sent as one are named "3 files: a.txt, b.pdf…" (see [combine]): known by that. */
    fun isBundle(name: String?) = name != null && Regex("^\\d+ files: ").containsMatchIn(name)

    /**
     * How [total] characters are shared among texts of [sizes] (5.8.112): evenly, and what a short one doesn't need
     * goes to the others. Two long files get half each, five a fifth each; a short one goes along whole.
     */
    internal fun shares(sizes: List<Int>, total: Int): List<Int> {
        val out = IntArray(sizes.size)
        var left = total.coerceAtLeast(0)
        var open = sizes.indices.filter { sizes[it] > 0 }
        while (open.isNotEmpty() && left > 0) {
            val each = left / open.size
            if (each == 0) break
            val fits = open.filter { sizes[it] <= each }
            if (fits.isEmpty()) {
                open.forEach { out[it] = each }
                break
            }
            fits.forEach { out[it] = sizes[it]; left -= sizes[it] }
            open = open - fits.toSet()
        }
        return out.toList()
    }

    /**
     * Several files for one message, as one: each under its own heading, [MAX_CHARS] together. The start of each goes
     * along, by [shares] (until 5.8.112 the first [MAX_CHARS] of them all in a row: two long files, and nothing of the
     * second went along). A file that is cut says so under its part; the whole is kept, so the model can read on.
     * One file goes as it is; none gives null.
     */
    fun combine(files: List<PickedFile>): PickedFile? = when (files.size) {
        0 -> null
        1 -> files[0]
        else -> {
            val names = files.joinToString(", ") { it.name }
            val whole = files.joinToString("\n\n") { "=== ${it.name} ===\n${it.full ?: it.text}" }
            val heads = files.sumOf { "=== ${it.name} ===\n".length + 2 }
            val share = shares(files.map { it.text.length }, MAX_CHARS - heads)
            val sent = files.indices.joinToString("\n\n") { k ->
                val f = files[k]
                val all = (f.full ?: f.text).length
                "=== ${f.name} ===\n" + f.text.take(share[k]) +
                    if (share[k] < all) "\n[… the first ${"%,d".format(java.util.Locale.ENGLISH, share[k])} of ${"%,d".format(java.util.Locale.ENGLISH, all)} characters of ${f.name}]" else ""
            }
            PickedFile("${files.size} files: " + names.take(160) + if (names.length > 160) "…" else "", sent,
                whole.length > sent.length || files.indices.any { share[it] < (files[it].full ?: files[it].text).length },
                whole.takeIf { files.indices.any { k -> share[k] < (files[k].full ?: files[k].text).length } })
        }
    }
    val MIMES = arrayOf(
        "application/pdf",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "application/vnd.oasis.opendocument.text", "application/vnd.oasis.opendocument.spreadsheet",
        "application/vnd.oasis.opendocument.presentation",
        // RTF and web pages come as text/… from most apps, and under these from some.
        "application/epub+zip", "application/rtf", "application/xhtml+xml",
        "text/*", "application/json", "application/xml",
    )

    /** Reads at most [max] bytes; null if there's more (a zip bomb or a far too big file isn't read whole). */
    fun readAtMost(input: java.io.InputStream, max: Long): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > max) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    /**
     * One part of an Office file, at most 40 MB unpacked, and all parts together at most 120 MB ([left], what's still
     * allowed): a small file that unpacks to gigabytes (a "zip bomb") stops here instead of filling the memory.
     */
    private fun part(z: ZipInputStream, name: String, left: LongArray): String {
        val bytes = readAtMost(z, minOf(40L * 1024 * 1024, left[0])) ?: throw MediaException("$name is too big to read on the phone.")
        left[0] -= bytes.size
        return bytes.toString(Charsets.UTF_8)
    }

    /**
     * [textMax]: the most of a text file that is read, in bytes; Read text takes more than the chat can use.
     * [source]: a web page stays as its code (Code's ＋: there the code is what is worked on).
     */
    fun read(ctx: Context, uri: Uri, textMax: Long = 4L * 1024 * 1024, source: Boolean = false): PickedFile {
        val cr = ctx.contentResolver
        val name = cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment ?: "file"
        val size = cr.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c -> if (c.moveToFirst()) c.getLong(0) else -1L } ?: -1L
        if (size > 50L * 1024 * 1024) throw MediaException("$name is over 50 MB: too big to read on the phone.")
        val ext = name.substringAfterLast('.', "").lowercase()
        val type = cr.getType(uri).orEmpty()
        val marked = DocText.marked(ext, type).takeUnless { source && it == "html" }
        val text = try { cr.openInputStream(uri)?.use { input ->
            when {
                ext == "pdf" || type == "application/pdf" -> pdf(ctx, input, name)
                // The macro and show variants are the same files inside (5.8.77: Read text sent them to an older reader).
                ext == "docx" || ext == "docm" -> office(input, Regex("word/(document|footnotes|endnotes)\\.xml"), name) { xml -> paragraphs(xml) }
                ext == "pptx" || ext == "ppsx" -> office(input, Regex("ppt/slides/slide(\\d+)\\.xml"), name, numbered = "Slide") { xml -> paragraphs(xml) }
                ext == "xlsx" || ext == "xlsm" -> xlsx(input, name)
                ext in setOf("doc", "xls", "ppt") -> throw MediaException("$name is an old Office format: save it as .${ext}x (or PDF) first.")
                // Files whose text stands among codes of their own (5.9.4, see above): read for the text.
                marked != null -> DocText.plain(Inputs.readCapped(input, 50L * 1024 * 1024, name), marked)
                // Text: only the start matters (at most 60,000 characters go along); 4 MB is plenty for that.
                else -> (readAtMost(input, textMax) ?: throw MediaException("$name is a very large text file: only up to ${textMax / (1024 * 1024)} MB can be read."))
                    .let { TextBytes.decode(it) }
            }
        } } catch (e: OutOfMemoryError) {
            throw MediaException("$name is too big to read on the phone.")
        } ?: throw MediaException("Couldn't open $name.")
        val clean = text.replace(Regex("[ \\t]+\\n"), "\n").replace(Regex("\\n{3,}"), "\n\n").trim()
        if (clean.isBlank()) throw MediaException("No text found in $name (a scanned PDF? Then attach it as an image, or use Create → Read text (OCR)).")
        return PickedFile(name, clean.take(MAX_CHARS), clean.length > MAX_CHARS, clean.takeIf { it.length > MAX_CHARS })
    }

    internal fun pdf(ctx: Context, input: java.io.InputStream, name: String): String {
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(ctx.applicationContext)
        return try {
            com.tom_roush.pdfbox.pdmodel.PDDocument.load(input).use { doc ->
                com.tom_roush.pdfbox.text.PDFTextStripper().getText(doc)
            }
        } catch (e: com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException) {
            throw MediaException("$name is password-protected.")
        }
    }

    /** The XML parts of an Office file that match [part], in order (slides by number), each turned into text. */
    private fun office(input: java.io.InputStream, part: Regex, name: String, numbered: String? = null, text: (String) -> String): String {
        val parts = ArrayList<Pair<Int, String>>()
        val left = longArrayOf(120L * 1024 * 1024)
        var chars = 0
        ZipInputStream(input).use { z ->
            var e = z.nextEntry
            // Only the start goes to the model (MAX_CHARS): beyond 4 million characters the rest isn't read.
            while (e != null && chars < 4_000_000) {
                val m = part.matchEntire(e.name)
                if (m != null) parts += ((m.groupValues.getOrNull(1)?.toIntOrNull() ?: parts.size) to text(part(z, name, left))).also { chars += it.second.length }
                e = z.nextEntry
            }
        }
        if (parts.isEmpty()) throw MediaException("$name doesn't look like a valid Office file.")
        return parts.sortedBy { it.first }.joinToString("\n\n") { (n, t) -> if (numbered != null) "$numbered $n:\n$t" else t }
    }

    /** Word and PowerPoint XML: paragraphs become lines, tabs stay tabs, the rest of the markup goes. */
    private fun paragraphs(xml: String) = DocText.unescape(
        xml.replace(Regex("</(w|a):p>"), "\n").replace(Regex("<w:tab/>|<w:tab [^>]*/>"), "\t").replace(Regex("<w:br[^>]*/>|<a:br[^>]*/>"), "\n")
            .replace(Regex("<[^>]+>"), ""),
    )

    /** One sheet as the workbook lists it: the number of its file (sheet3.xml: 3), its name on the tab, whether it is hidden. */
    internal data class SheetName(val file: Int, val name: String, val hidden: Boolean)

    /**
     * The workbook's sheets in the order of its tabs (5.8.157), from xl/workbook.xml ([workbook]: name and r:id of each)
     * and xl/_rels/workbook.xml.rels ([rels]: which file an r:id is). Empty when either is missing or can't be matched.
     */
    internal fun sheetList(workbook: String, rels: String): List<SheetName> {
        val files = Regex("<(?:\\w+:)?Relationship\\b([^>]*)>").findAll(rels).mapNotNull { r ->
            val id = DocText.attr(r.groupValues[1], "Id") ?: return@mapNotNull null
            val file = Regex("worksheets/sheet(\\d+)\\.xml$").find(DocText.attr(r.groupValues[1], "Target") ?: "")?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
            id to file
        }.toMap()
        return Regex("<(?:\\w+:)?sheet\\b([^>]*)>").findAll(workbook).mapNotNull { s ->
            val file = files[DocText.attr(s.groupValues[1], "r:id") ?: return@mapNotNull null] ?: return@mapNotNull null
            SheetName(file, DocText.unescape(DocText.attr(s.groupValues[1], "name") ?: return@mapNotNull null), DocText.attr(s.groupValues[1], "state").let { it == "hidden" || it == "veryHidden" })
        }.toList()
    }

    /** Excel: each sheet as tab-separated rows, shared strings filled in. */
    internal fun xlsx(input: java.io.InputStream, name: String): String {
        var shared = emptyList<String>()
        // What kind of number each cell style holds (5.8.78): a date, a time, a percentage, or a plain number.
        var kinds = emptyList<Char>()
        var date1904 = false
        val sheets = ArrayList<Pair<Int, String>>()
        // The workbook's own list of its sheets, and which file each is (5.8.157): their names and their order.
        var workbook = ""
        var rels = ""
        val left = longArrayOf(120L * 1024 * 1024)
        ZipInputStream(input).use { z ->
            var e = z.nextEntry
            while (e != null && left[0] > 0) {
                val xml = if (e.name == "xl/sharedStrings.xml" || e.name == "xl/styles.xml" || e.name == "xl/workbook.xml" || e.name == "xl/_rels/workbook.xml.rels" || e.name.matches(Regex("xl/worksheets/sheet\\d+\\.xml"))) part(z, name, left) else null
                if (e.name == "xl/styles.xml" && xml != null) kinds = XlsxFormats.styleKinds(xml)
                else if (e.name == "xl/_rels/workbook.xml.rels" && xml != null) rels = xml
                else if (e.name == "xl/workbook.xml" && xml != null) { workbook = xml; date1904 = Regex("<workbookPr[^>]*date1904=\"(1|true)\"").containsMatchIn(xml) }
                else if (e.name == "xl/sharedStrings.xml" && xml != null) {
                    shared = Regex("(?s)<si>(.*?)</si>").findAll(xml).map { si ->
                        DocText.unescape(Regex("(?s)<t[^>]*>(.*?)</t>").findAll(si.groupValues[1]).joinToString("") { it.groupValues[1] })
                    }.toList()
                } else if (xml != null) {
                    sheets += (Regex("sheet(\\d+)").find(e.name)!!.groupValues[1].toInt()) to xml
                }
                e = z.nextEntry
            }
        }
        if (sheets.isEmpty()) throw MediaException("$name doesn't look like a valid Excel file.")
        val cell = Regex("(?s)<c ([^>]*?)(?:/>|>(.*?)</c>)")
        // As the workbook shows them (5.8.157): by its own order and under their names. Until now they came by their
        // files' numbers as "Sheet 1", "Sheet 2", which is the order they were made in, not the one on the tabs, and a
        // question about "the Budget sheet" had nothing to go by. A sheet the workbook doesn't list keeps its number.
        val listed = sheetList(workbook, rels)
        val place = listed.withIndex().associate { (i, s) -> s.file to i }
        return sheets.sortedWith(compareBy({ place[it.first] ?: Int.MAX_VALUE }, { it.first })).joinToString("\n\n") { (n, xml) ->
            val named = listed.firstOrNull { it.file == n }
            (if (named == null) "Sheet $n" else "Sheet \"${named.name}\"" + if (named.hidden) " (hidden)" else "") + ":\n" + Regex("(?s)<row[^>]*>(.*?)</row>").findAll(xml).map { row ->
                // Each value under its own column (5.8.41): an empty cell isn't in the file at all, so values joined in
                // the order they come slid left under the wrong heading. The cell's own reference (r="C5") places it.
                val cells = ArrayList<String>()
                for (c in cell.findAll(row.groupValues[1])) {
                    val attrs = c.groupValues[1]
                    val body = c.groupValues[2]
                    val v = Regex("(?s)<v>(.*?)</v>").find(body)?.groupValues?.get(1)
                    val text = when {
                        "t=\"s\"" in attrs -> v?.toIntOrNull()?.let { shared.getOrNull(it) } ?: ""
                        "t=\"inlineStr\"" in attrs -> DocText.unescape(Regex("(?s)<t[^>]*>(.*?)</t>").find(body)?.groupValues?.get(1) ?: "")
                        // A number: shown as its cell's format says it (5.8.78): a date, a time, a percentage. Before, a date
                        // came as Excel's day count (46266) and 3:30 as 0.1458333333333333.
                        "t=\"" !in attrs -> XlsxFormats.shown(v ?: "", Regex("(?:^|\\s)s=\"(\\d+)\"").find(attrs)?.groupValues?.get(1)?.toIntOrNull()?.let { kinds.getOrNull(it) } ?: 'n', date1904)
                        else -> DocText.unescape(v ?: "")
                    }
                    val col = Regex("(?:^|\\s)r=\"([A-Z]{1,3})\\d+\"").find(attrs)?.groupValues?.get(1)
                        ?.fold(0) { n, ch -> n * 26 + (ch - 'A' + 1) }?.minus(1)
                    // A stray value far to the right (column 500 and beyond) just follows on, instead of hundreds of tabs.
                    if (col != null && col >= cells.size && col < 500) while (cells.size < col) cells.add("")
                    cells.add(text)
                }
                cells.joinToString("\t").trimEnd()
            }.filter { it.isNotBlank() }.joinToString("\n")
        }
    }
}

/**
 * How Excel means a number (5.8.78). A cell holds a bare number and points to a style; the style's number format says
 * whether it is a date (a count of days since 30 Dec 1899), a time or duration (a fraction of a day), a percentage, or
 * a plain number. Read from xl/styles.xml: the built-in formats by their ids, the workbook's own by their codes.
 */
object XlsxFormats {
    /** 'd' a date, 'b' a date with a time, 't' a time or duration, 's' the same with seconds, 'p' a percentage, 'n' a plain number. */
    fun kindOf(id: Int, code: String?): Char = when {
        id == 9 || id == 10 -> 'p'
        id in 14..17 -> 'd'
        id == 22 -> 'b'
        id == 18 || id == 20 -> 't'
        id == 19 || id == 21 || id in 45..47 -> 's'
        code != null -> kindOfCode(code)
        else -> 'n'
    }

    /** A format code of the workbook's own ("dd.mm.yyyy", "[h]:mm", "0.0%"): quoted text, colours and locales set aside. */
    fun kindOfCode(code: String): Char {
        val c = code.replace(Regex("\"[^\"]*\""), "").replace(Regex("\\\\."), "").replace(Regex("\\[(?![hms]+\\])[^\\]]*\\]"), "").lowercase().substringBefore(';')
        if (c == "general" || c.isBlank()) return 'n'
        if ('%' in c) return 'p'
        val time = 'h' in c || 's' in c
        val date = 'y' in c || 'd' in c || (!time && 'm' in c)
        return when {
            date && time -> 'b'
            date -> 'd'
            time -> if ('s' in c) 's' else 't'
            else -> 'n'
        }
    }

    /** The kind of each cell style, in the order the cells name them (their s="…"). */
    fun styleKinds(stylesXml: String): List<Char> {
        val own = Regex("<numFmt\\b[^>]*>").findAll(stylesXml).mapNotNull { m ->
            val id = Regex("numFmtId=\"(\\d+)\"").find(m.value)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
            val code = Regex("formatCode=\"([^\"]*)\"").find(m.value)?.groupValues?.get(1) ?: return@mapNotNull null
            id to code.replace("&quot;", "\"").replace("&amp;", "&")
        }.toMap()
        val xfs = Regex("(?s)<cellXfs\\b[^>]*>(.*?)</cellXfs>").find(stylesXml)?.groupValues?.get(1) ?: return emptyList()
        return Regex("<xf\\b[^>]*>").findAll(xfs).map { m ->
            val id = Regex("numFmtId=\"(\\d+)\"").find(m.value)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            kindOf(id, own[id])
        }.toList()
    }

    /** [raw] (the cell's stored value) as its [kind] means it; anything that isn't a number, or a plain one, as it is. */
    fun shown(raw: String, kind: Char, date1904: Boolean = false): String {
        if (kind == 'n') return raw
        val v = raw.trim().toDoubleOrNull() ?: return raw
        return when (kind) {
            'p' -> java.math.BigDecimal(v * 100).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "%"
            'd', 'b' -> {
                // Whole seconds, so 3:30 isn't 3:29:59; a negative or absurd count stays the number it is.
                if (v < 0 || v > 2_958_465) return raw
                val secs = Math.round(v * 86_400)
                val day = java.time.LocalDate.of(1899, 12, 30).plusDays(secs / 86_400 + if (date1904) 1462 else 0)
                val rest = (secs % 86_400).toInt()
                if (kind == 'd') day.toString()
                else day.toString() + " " + "%02d:%02d".format(java.util.Locale.ROOT, rest / 3600, rest / 60 % 60)
            }
            else -> {
                val neg = v < 0
                val secs = Math.round(Math.abs(v) * 86_400)
                val hm = "%d:%02d".format(java.util.Locale.ROOT, secs / 3600, secs / 60 % 60)
                (if (neg) "-" else "") + if (kind == 's') hm + ":%02d".format(java.util.Locale.ROOT, secs % 60) else hm
            }
        }
    }
}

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
