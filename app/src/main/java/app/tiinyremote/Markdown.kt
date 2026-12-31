package app.tiinyremote

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em

/**
 * Chat answers in light Markdown: headings, **bold**, *italics*, `code`, code blocks, lists, quotes, tables and links.
 * Only http(s) links can be tapped, so an answer can't open another app through a link like intent://.
 */
@Composable
fun MarkdownText(text: String) {
    val link = MaterialTheme.colorScheme.primary
    val code = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    val quote = MaterialTheme.colorScheme.onSurfaceVariant
    // 5.8.162: a code block's parts in Code's colours, for a dark or a light page.
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    // Paragraph by paragraph, each kept once made (5.8.21): while an answer streams in, only its last paragraph is
    // made again, not the whole answer with every new piece (that got slower the longer it got).
    val shown = remember(text, link, code, quote, dark) {
        val blocks = blocksOf(text)
        if (blocks.size == 1) markdown(text, link, code, quote, dark)
        else buildAnnotatedString {
            for ((i, b) in blocks.withIndex()) {
                val key = "${link.value}|${code.value}|${quote.value}|$dark|$b"
                // The last paragraph may still be growing: made fresh, not kept.
                append(if (i == blocks.lastIndex) markdown(b, link, code, quote, dark) else synchronized(madeBlocks) { madeBlocks[key] } ?: markdown(b, link, code, quote, dark).also { synchronized(madeBlocks) { madeBlocks[key] = it } })
                if (i < blocks.lastIndex) append("\n\n")
            }
        }
    }
    Text(shown)
}

/** Paragraphs made into styled text, kept for the streaming answer (the newest few hundred). */
private val madeBlocks = object : java.util.LinkedHashMap<String, AnnotatedString>(64, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AnnotatedString>?) = size > 400
}

/** The text's paragraphs: split at a single empty line between two lines of text, never inside a code block, so
 *  joined with an empty line between them they're the text again exactly. */
internal fun blocksOf(text: String): List<String> {
    val lines = text.split('\n')
    val out = ArrayList<String>()
    var start = 0
    var inCode = false
    for (i in lines.indices) {
        val l = lines[i]
        if (l.trimStart().startsWith("```")) inCode = !inCode
        if (!inCode && l.isEmpty() && i > start && i + 1 < lines.size && lines[i - 1].isNotEmpty() && lines[i + 1].isNotEmpty()) {
            out.add(lines.subList(start, i).joinToString("\n"))
            start = i + 1
        }
    }
    out.add(lines.subList(start, lines.size).joinToString("\n"))
    return out
}

private val heading = Regex("^(#{1,6})\\s+(.*)$")
private val bullet = Regex("^(\\s*)[-*+]\\s+(.*)$")
private val numbered = Regex("^(\\s*)(\\d+)[.)]\\s+(.*)$")
private val rule = Regex("^\\s*([-*_])\\s*(\\1\\s*){2,}$")
private val tableRow = Regex("^\\s*\\|.*\\|\\s*$")
private val tableRule = Regex("^\\s*\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?\\s*$")
private val inline = Regex(
    "\\*\\*(.+?)\\*\\*|__(.+?)__|`([^`]+)`|\\[([^\\]]+)]\\(([^)\\s]+)\\)|" +
        "(?<![\\w*])\\*(?!\\s)([^*\\n]+?)(?<!\\s)\\*(?![\\w*])|(https?://[^\\s<>()\\[\\]]+[^\\s<>()\\[\\].,;:!?'\"])",
)

/** A code block's own word after its opening marks ("```python" gives "python"; "" for none). */
internal fun fenceWord(open: String): String = open.trimStart().removePrefix("```").trim()

/** The line that closes the code block opened at [open], or the lines' count where it is still open (an answer being written). */
internal fun fenceEnd(lines: List<String>, open: Int): Int =
    (open + 1 until lines.size).firstOrNull { lines[it].trimStart().startsWith("```") } ?: lines.size

private fun markdown(text: String, link: Color, code: Color, quote: Color, dark: Boolean): AnnotatedString = buildAnnotatedString {
    val lines = text.lines()
    var tableEnd = -1
    for ((i, raw) in lines.withIndex()) {
        if (i <= tableEnd) continue
        // A Markdown table (header, |---| line, rows): shown as aligned columns in a fixed-width font.
        if (tableRow.matches(raw) && lines.getOrNull(i + 1)?.let { tableRule.matches(it) } == true) {
            var end = i + 2
            while (end < lines.size && tableRow.matches(lines[end])) end++
            table(lines.subList(i, end).filterIndexed { k, _ -> k != 1 }, link, code)
            tableEnd = end - 1
            if (end - 1 < lines.lastIndex) append('\n')
            continue
        }
        // A code block: its lines as they are, in a fixed-width font. 5.8.162: the whole block at once, so that its
        // parts get Code's colours ([CodeColours]: a comment or a text may run over several lines); the lines of the
        // marks themselves aren't shown, and each line ends as before.
        if (raw.trimStart().startsWith("```")) {
            val end = fenceEnd(lines, i)
            val body = lines.subList(i + 1, end).joinToString("\n")
            if (end > i + 1) {
                val at = length
                withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = code, fontSize = 0.9.em)) { append(body) }
                for (s in CodeColours.spans(body, CodeColours.langOf(fenceWord(raw)))) addStyle(SpanStyle(color = codeColour(s.kind, dark)), at + s.start, at + s.end)
                if (end - 1 < lines.lastIndex) append('\n')
            }
            tableEnd = end
            continue
        }
        run {
            val h = heading.find(raw)
            val b = bullet.find(raw)
            val n = numbered.find(raw)
            when {
                h != null -> withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = if (h.groupValues[1].length <= 2) 1.15.em else 1.05.em)) {
                    inlines(h.groupValues[2], link, code)
                }
                rule.matches(raw) -> append("────────")
                b != null -> {
                    append(b.groupValues[1].replace("\t", "  ") + "• ")
                    inlines(b.groupValues[2], link, code)
                }
                n != null -> {
                    append(n.groupValues[1] + n.groupValues[2] + ". ")
                    inlines(n.groupValues[3], link, code)
                }
                raw.startsWith(">") -> withStyle(SpanStyle(color = quote, fontStyle = FontStyle.Italic)) {
                    inlines(raw.removePrefix(">").trimStart(), link, code)
                }
                else -> inlines(raw, link, code)
            }
        }
        if (i < lines.lastIndex) append('\n')
    }
}

private fun AnnotatedString.Builder.table(rows: List<String>, link: Color, code: Color) {
    val cells = rows.map { r ->
        r.trim().removePrefix("|").removeSuffix("|").split(Regex("(?<!\\\\)\\|"))
            .map { it.trim().replace("\\|", "|").replace("**", "").replace("__", "").replace("`", "").replace("<br>", " ") }
    }
    val cols = cells.maxOf { it.size }
    val width = (0 until cols).map { c -> cells.maxOf { it.getOrElse(c) { "" }.length }.coerceIn(1, 28) }
    // Too wide for a phone (long texts in the cells): each row as a small block, "Column: value" per line.
    if (width.sum() + 3 * (cols - 1) > 44 || cells.any { r -> r.any { it.length > 28 } }) {
        val head = cells.first()
        for ((k, row) in cells.drop(1).withIndex()) {
            if (k > 0) append("\n\n")
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { inlines(row.getOrElse(0) { "" }, link, code) }
            for (c in 1 until cols) {
                val v = row.getOrElse(c) { "" }
                if (v.isBlank() || v == "-" || v == "–") continue
                append("\n")
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(head.getOrElse(c) { "" }.ifBlank { "·" } + ": ") }
                inlines(v, link, code)
            }
        }
        return
    }
    for ((k, row) in cells.withIndex()) {
        val line = (0 until cols).joinToString(" │ ") { c ->
            val t = row.getOrElse(c) { "" }
            t.padEnd(width[c]) // a longer cell stays whole (nothing is cut off), only its row is less even
        }.trimEnd()
        withStyle(SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 0.85.em, background = code,
            fontWeight = if (k == 0) FontWeight.Bold else null)) { append(line) }
        if (k < cells.lastIndex) append('\n')
    }
}

private val autolink = Regex("<(https?://[^\\s<>]+)>")

private fun AnnotatedString.Builder.inlines(text: String, link: Color, code: Color) {
    val s = text.replace(autolink, "$1") // <https://…> (a Markdown autolink): the link without its brackets
    var at = 0
    for (m in inline.findAll(s)) {
        append(s.substring(at, m.range.first))
        val g = m.groups
        when {
            g[1] != null -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(g[1]!!.value) }
            g[2] != null -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(g[2]!!.value) }
            g[3] != null -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = code)) { append(g[3]!!.value) }
            g[4] != null -> linkOrText(g[4]!!.value, g[5]!!.value, link)
            g[6] != null -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(g[6]!!.value) }
            else -> linkOrText(m.value, m.value, link)
        }
        at = m.range.last + 1
    }
    append(s.substring(at))
}

private fun AnnotatedString.Builder.linkOrText(label: String, url: String, color: Color) {
    if ((url.startsWith("https://", true) || url.startsWith("http://", true)) && !WebSearch.linkIntoHome(url)) {
        withLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.Underline)))) {
            append(label)
        }
        // A link whose words aren't its address (a model's [here](…)): where it really goes, beside it (5.8.21).
        // The host as ASCII (lookalike letters show as xn--…), and shown unless the words name exactly that host.
        val host = runCatching { java.net.IDN.toASCII(java.net.URL(url).host).lowercase().removePrefix("www.") }.getOrNull().orEmpty()
        val named = runCatching { java.net.URL(if ("://" in label) label.trim() else "https://" + label.trim().substringBefore(' ')).host.lowercase().removePrefix("www.") }.getOrNull()
        if (label.trim() != url.trim() && host.isNotBlank() && named != host) append(" ($host)")
    } else {
        append(label)
    }
}
