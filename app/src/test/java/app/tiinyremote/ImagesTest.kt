package app.tiinyremote

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImagesTest {
    private fun seg(marker: Int, body: ByteArray) =
        byteArrayOf(0xFF.toByte(), marker.toByte(), ((body.size + 2) shr 8).toByte(), ((body.size + 2) and 0xFF).toByte()) + body

    @Test
    fun jpegLosesExifButKeepsTheRest() {
        val soi = byteArrayOf(0xFF.toByte(), 0xD8.toByte())
        val app0 = seg(0xE0, "JFIF\u0000".toByteArray())
        val exif = seg(0xE1, "Exif\u0000\u0000GPS here".toByteArray())
        val icc = seg(0xE2, "ICC_PROFILE".toByteArray())
        val com = seg(0xFE, "a comment".toByteArray())
        val scan = byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0, 2, 1, 2, 3, 0xFF.toByte(), 0xD9.toByte())
        val out = Metadata.strip(soi + app0 + exif + icc + com + scan)
        assertArrayEquals(soi + app0 + icc + scan, out)
    }

    @Test
    fun brokenOrOtherBytesStayAsTheyWere() {
        // Unreadable: null, so the caller saves the image anew rather than passing it on as it was.
        assertNull(Metadata.strip(byteArrayOf(1, 2, 3, 4, 5, 6)))
        assertNull(Metadata.strip(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte(), 0x7F, 0x00)))
    }

    private fun chunk(type: String, body: ByteArray): ByteArray {
        val n = body.size
        return byteArrayOf((n shr 24).toByte(), (n shr 16).toByte(), (n shr 8).toByte(), n.toByte()) + type.toByteArray() + body + byteArrayOf(0, 0, 0, 0)
    }

    @Test
    fun pngLosesTextChunks() {
        val sig = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10)
        val ihdr = chunk("IHDR", ByteArray(13))
        val text = chunk("tEXt", "Author\u0000me".toByteArray())
        val exif = chunk("eXIf", ByteArray(8))
        val idat = chunk("IDAT", ByteArray(5))
        val end = chunk("IEND", ByteArray(0))
        assertArrayEquals(sig + ihdr + idat + end, Metadata.strip(sig + ihdr + text + exif + idat + end))
    }

    @Test
    fun onlyCountRefusalsTeachOneImage() {
        assertTrue(MultiImage.refused(MediaException("At most 1 image(s) may be provided in one request.")))
        assertTrue(MultiImage.refused(MediaException("You set --limit-mm-per-prompt image=1 but passed 3")))
        assertTrue(MultiImage.refused(MediaException("Only one image is supported")))
        assertFalse(MultiImage.refused(MediaException("image too large: maximum size 20MB")))
        assertFalse(MultiImage.refused(MediaException("The image exceeds the maximum resolution")))
        assertFalse(MultiImage.refused(MediaException("model not loaded")))
    }
}
