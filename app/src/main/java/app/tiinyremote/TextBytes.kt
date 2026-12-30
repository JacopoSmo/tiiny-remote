package app.tiinyremote

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * A text file's bytes as text (5.8.156). Until then every text file was read as UTF-8: a CSV or note saved by Excel or
 * Notepad in Windows-1252 showed "�" for ä ö ü é, and a UTF-16 file came out as noise.
 *
 * In order: a byte-order mark says it (UTF-8, UTF-16 either way); else UTF-8 when the bytes are valid UTF-8; else
 * Windows-1252, which reads any byte. [cut]: the bytes were read up to a size limit, so the last character may be
 * half there: then valid UTF-8 but for its last one to three bytes still counts (without [cut] it must not: "café" in
 * Windows-1252 ends in a byte that looks like the start of a UTF-8 character).
 */
object TextBytes {
    private val CP1252: Charset = Charset.forName("windows-1252")

    fun decode(bytes: ByteArray, cut: Boolean = false): String {
        fun at(i: Int) = bytes.getOrNull(i)?.toInt()?.and(0xFF)
        if (at(0) == 0xEF && at(1) == 0xBB && at(2) == 0xBF) return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        if (at(0) == 0xFF && at(1) == 0xFE) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        if (at(0) == 0xFE && at(1) == 0xFF) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        for (less in 0..(if (cut) minOf(3, bytes.size) else 0)) strict(bytes, bytes.size - less)?.let { return it }
        return String(bytes, CP1252)
    }

    private fun strict(bytes: ByteArray, length: Int): String? = try {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes, 0, length)).toString()
    } catch (e: CharacterCodingException) {
        null
    }
}
