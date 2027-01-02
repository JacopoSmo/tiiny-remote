package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.121: Extend to an exact size, Import into the Gallery, and the waits of live speech. */
class ExtendAndImportTest {
    @Test fun `a typed side is made at the next step of 16, up to 1,024`() {
        assertEquals(1024, ExtendSize.side(1024))
        assertEquals(1024, ExtendSize.side(4000))
        assertEquals(576, ExtendSize.side(576))
        assertEquals(592, ExtendSize.side(577))
        assertEquals(16, ExtendSize.side(1))
        assertEquals(16, ExtendSize.side(0))
    }

    @Test fun `the image stands as it is when it fits, else as large as fits`() {
        // A square on a wide canvas: as large as the height lets it.
        assertEquals(576 to 576, ExtendSize.fitted(1024, 1024, 1024, 576))
        // Smaller than the canvas: as it is.
        assertEquals(512 to 384, ExtendSize.fitted(512, 384, 1024, 1024))
        assertTrue(ExtendSize.paints(1024, 1024, 1024, 576))
        assertTrue(ExtendSize.paints(512, 384, 1024, 1024))
        // The same shape: nothing to paint, whatever the size.
        assertFalse(ExtendSize.paints(1536, 1024, 768, 512))
        assertFalse(ExtendSize.paints(1024, 1024, 1024, 1024))
    }

    @Test fun `import says what came of it`() {
        assertEquals("3 images imported into the Gallery.", GalleryImport.said(3, 0))
        assertEquals("1 image imported into the Gallery; 2 couldn't be read.", GalleryImport.said(1, 2))
        assertEquals("Couldn't read that image.", GalleryImport.said(0, 1))
        assertEquals("Imported from the phone · 800 × 600 pixels", GalleryImport.text(800, 600))
        // An imported image is an image of the Gallery like any other (under Create images).
        assertEquals("image", toolOf(ResultEntry("i", "image", GalleryImport.TITLE, listOf("f.jpg"), "", "", 0L)))
    }

    @Test fun `a voice model that reports progress is waited for longer`() {
        // Nothing came at all: 20 s. Progress in the last 20 s: 90 s. Progress that stopped: back to 20 s.
        assertEquals(20_000L, StreamSpeech.firstPieceWait(null))
        assertEquals(90_000L, StreamSpeech.firstPieceWait(3_000L))
        assertEquals(20_000L, StreamSpeech.firstPieceWait(25_000L))
        // What MOSS-TTS-Nano sent first on 26 Dec 2026, and what an audio piece looks like.
        assertEquals("The Tiiny is preparing the speech (6 parts)…", StreamSpeech.preparing(JSONObject().put("type", "progress").put("stage", "synth").put("segment_index", 0).put("segment_count", 6).put("progress", 0.1)))
        assertEquals("The Tiiny is preparing the speech…", StreamSpeech.preparing(JSONObject().put("stage", "load")))
        assertNull(StreamSpeech.preparing(JSONObject().put("type", "audio").put("audio_data", "AAAA").put("chunk_index", 0).put("is_final", false)))
        // The Tiiny's refusal while it still speaks the text before.
        assertTrue(busySpeaking("The TTS generation concurrency limit has been reached"))
        assertFalse(busySpeaking("upstream TTS model failed"))
    }
}
