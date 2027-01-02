package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.123: a video's first frame fitted to the clip, sizes kept in Extend, a stop that is a stop. */
class VideoFrameTest {
    @Test fun `a clip's shape is kept, at a size the edit model takes`() {
        // 480p frames fit as they are.
        assertEquals(480 to 832, ExtendSize.forShape(480, 832))
        assertEquals(832 to 480, ExtendSize.forShape(832, 480))
        // 768p frames are too large: the largest size of exactly their shape (7 to 4).
        assertEquals(1008 to 576, ExtendSize.forShape(1344, 768))
        assertEquals(576 to 1008, ExtendSize.forShape(768, 1344))
        assertEquals(1024 to 1024, ExtendSize.forShape(2048, 2048))
        // A shape no size in steps of 16 has within the limit: the nearest.
        val (w, h) = ExtendSize.forShape(1999, 1001)
        assertTrue(w == 1024 && h % 16 == 0 && h in 496..528)
        assertEquals(16 to 16, ExtendSize.forShape(0, 5))
    }

    @Test fun `the same shape needs no extending`() {
        assertTrue(ExtendSize.sameShape(960, 1664, 480, 832))
        assertTrue(ExtendSize.sameShape(481, 832, 480, 832)) // a pixel off
        assertFalse(ExtendSize.sameShape(1024, 1024, 480, 832))
        assertFalse(ExtendSize.sameShape(832, 480, 480, 832))
        assertFalse(ExtendSize.sameShape(0, 0, 480, 832))
    }

    @Test fun `kept sizes come the last one first, once, eight at most`() {
        assertEquals(listOf(480 to 832, 1024 to 576), ExtendSize.parse("480x832, 1024x576,480x832,junk,5x5,4000x100"))
        assertEquals("480x832,1024x576", ExtendSize.said(listOf(480 to 832, 1024 to 576)))
        assertEquals(listOf(1024 to 576, 480 to 832), ExtendSize.keep(listOf(480 to 832, 1024 to 576), 1024, 576))
        assertEquals(ExtendSize.KEPT_MOST, ExtendSize.keep((1..8).map { 16 * it to 16 }, 512, 512).size)
        assertEquals(listOf(480 to 832), ExtendSize.forget(listOf(480 to 832, 1024 to 576), 1024, 576))
        assertEquals(emptyList<Pair<Int, Int>>(), ExtendSize.parse(""))
        assertEquals("480 × 832", ExtendSize.label(480 to 832))
    }

    @Test fun `a stop ends a helper job as stopped, not as failed`() {
        assertTrue(HelperEnd.stopped(MediaException("Stopped")))
        assertFalse(HelperEnd.stopped(MediaException("The voice model sent no audio back.")))
        assertFalse(HelperEnd.stopped(java.io.IOException("Stopped")))
        assertEquals("2.10.4", NasAgent.NEWEST)
    }
}
