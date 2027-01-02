package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Test

/** 5.8.156 (content faults): text files in other encodings, numbered entities, a dialogue line without a name. */
class TextEncodingsTest {
    @Test fun `a text file is read by its mark, as UTF-8 when it is, else as Windows-1252`() {
        assertEquals("Grüße, 5 €", TextBytes.decode("Grüße, 5 €".toByteArray(Charsets.UTF_8)))
        assertEquals("Grüße", TextBytes.decode(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "Grüße".toByteArray(Charsets.UTF_8)))
        assertEquals("Grüße, 5 €", TextBytes.decode("Grüße, 5 €".toByteArray(charset("windows-1252"))))
        assertEquals("Grüße", TextBytes.decode(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "Grüße".toByteArray(Charsets.UTF_16LE)))
        assertEquals("Grüße", TextBytes.decode(byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + "Grüße".toByteArray(Charsets.UTF_16BE)))
        assertEquals("plain", TextBytes.decode("plain".toByteArray()))
        assertEquals("", TextBytes.decode(ByteArray(0)))
        // Cut in the middle of the last character (a file read up to a limit): still UTF-8, the half character dropped.
        val cut = "Grüße ä".toByteArray(Charsets.UTF_8).let { it.copyOf(it.size - 1) }
        assertEquals("Grüße ", TextBytes.decode(cut, cut = true))
        // Not cut: a Windows-1252 text that ends in é (a byte that could start a UTF-8 character) keeps it.
        assertEquals("café", TextBytes.decode("café".toByteArray(charset("windows-1252"))))
        assertEquals("Preis 5 €", TextBytes.decode("Preis 5 €".toByteArray(charset("windows-1252"))))
    }

    @Test fun `numbered entities are read in OpenDocument text`() {
        assertEquals("5 € < 6 & „so“", DocText.unescape("5 &#8364; &lt; 6 &amp; &#x201E;so&#8220;"))
        assertEquals("&#99999999;", DocText.unescape("&#99999999;"))
    }

    @Test fun `a line without a name goes on in the voice that spoke last`() {
        assertEquals(
            listOf("Speaker 1: Hello.", "Speaker 2: Hi.", "Speaker 1: How are you?", "Speaker 1: I mean it.", "Speaker 2: Fine."),
            dialogueParts("Anna: Hello.\nBen: Hi.\nAnna: How are you?\nI mean it.\nBen: Fine.").first,
        )
        assertEquals(listOf("Speaker 1: No name at all."), dialogueParts("No name at all.").first)
    }
}
