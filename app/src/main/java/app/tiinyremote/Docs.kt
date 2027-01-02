package app.tiinyremote

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.util.zip.ZipInputStream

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
