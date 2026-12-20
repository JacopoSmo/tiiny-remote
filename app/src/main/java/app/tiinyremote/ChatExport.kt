package app.tiinyremote

import android.content.Context
import android.content.Intent
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File

/**
 * Share this chat (Chat options → Share): the whole chat as text or as a PDF, questions and answers in order, without the
 * thinking and the images (a PDF says where an image was). Written to the app's cache and handed to the share sheet.
 */
object ChatExport {
    fun text(title: String, msgs: List<ChatMsg>): String = buildString {
        append(title).append("\n\n")
        for (m in msgs) {
            if (m.text.isBlank() && m.image == null) continue
            append(if (m.role == "user") "You" else (m.by?.takeIf { it.isNotBlank() } ?: "Answer")).append(":\n")
            if (m.image != null) append("[image]\n")
            append(m.text.trim()).append("\n\n")
        }
    }.trimEnd() + "\n"

    /** A4 pages, 11 pt text, 2 cm margins. */
    fun pdf(ctx: Context, title: String, msgs: List<ChatMsg>): File {
        val doc = PdfDocument()
        val w = 595
        val h = 842
        val margin = 57
        val body = TextPaint().apply { isAntiAlias = true; textSize = 11f }
        val head = TextPaint(body).apply { isFakeBoldText = true; textSize = 11f }
        val big = TextPaint(body).apply { isFakeBoldText = true; textSize = 16f }
        var pageNo = 0
        var page: PdfDocument.Page? = null
        var y = 0f
        fun newPage() {
            page?.let { doc.finishPage(it) }
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, pageNo).create())
            y = margin.toFloat()
        }
        fun draw(text: String, paint: TextPaint, gapAfter: Float) {
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, w - 2 * margin)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(2f, 1f).build()
            var line = 0
            while (line < layout.lineCount) {
                if (page == null || y + (layout.getLineBottom(line) - layout.getLineTop(line)) > h - margin) newPage()
                val c = page!!.canvas
                // As many lines as fit on this page.
                var last = line
                while (last + 1 < layout.lineCount && y + (layout.getLineBottom(last + 1) - layout.getLineTop(line)) <= h - margin) last++
                c.save()
                c.translate(margin.toFloat(), y - layout.getLineTop(line))
                c.clipRect(0f, layout.getLineTop(line).toFloat(), (w - 2 * margin).toFloat(), layout.getLineBottom(last).toFloat())
                layout.draw(c)
                c.restore()
                y += layout.getLineBottom(last) - layout.getLineTop(line)
                line = last + 1
            }
            y += gapAfter
        }
        draw(title, big, 14f)
        for (m in msgs) {
            if (m.text.isBlank() && m.image == null) continue
            draw(if (m.role == "user") "You" else (m.by?.takeIf { it.isNotBlank() } ?: "Answer"), head, 2f)
            draw((if (m.image != null) "[image]\n" else "") + m.text.trim(), body, 12f)
        }
        page?.let { doc.finishPage(it) }
        val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
        dir.listFiles { f -> f.name.startsWith("chat-") }?.forEach { it.delete() }
        val f = File(dir, "chat-" + safeName(title) + ".pdf")
        f.outputStream().use { doc.writeTo(it) }
        doc.close()
        return f
    }

    private fun safeName(t: String) = t.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().replace(' ', '-').take(40).ifBlank { "chat" }

    /** The share sheet's intent, with the file made (off the main thread: a long chat's PDF takes a moment). */
    fun prepare(ctx: Context, title: String, msgs: List<ChatMsg>, asPdf: Boolean): Intent {
        val send = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_SUBJECT, title)
        if (asPdf) {
            val f = pdf(ctx, title, msgs)
            val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
            send.setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = android.content.ClipData.newRawUri(f.name, uri)
        } else {
            val t = text(title, msgs)
            if (t.length > 100_000) {
                // Too long for text handed to another app: as a .txt file.
                val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
                // The copy of the chat shared before goes first, as for a PDF (5.8.31: text copies piled up).
                dir.listFiles { x -> x.name.startsWith("chat-") }?.forEach { it.delete() }
                val f = File(dir, "chat-" + safeName(title) + ".txt").apply { writeText(t) }
                val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                send.setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                send.clipData = android.content.ClipData.newRawUri(f.name, uri)
            } else send.setType("text/plain").putExtra(Intent.EXTRA_TEXT, t)
        }
        return Intent.createChooser(send, "Share this chat")
    }
}
