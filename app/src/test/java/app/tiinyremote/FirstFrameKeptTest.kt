package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.125: a first frame's extending kept across pages. */
class FirstFrameKeptTest {
    @Test fun `the extending of a first frame starts as nothing, and says why it ended without an image`() {
        val none = FrameFit()
        assertFalse(none.waiting)
        assertNull(none.file)
        assertEquals("", none.failed)
        assertEquals("Extending was stopped; the first frame is as it was.", FrameFit.failed(stopped = true, error = "x"))
        assertTrue("no image came back" in FrameFit.failed(stopped = false, error = null))
        assertTrue("HTTP 500" in FrameFit.failed(stopped = false, error = "HTTP 500"))
    }

    @Test fun `a queued review always says that its changes are put to you`() {
        val open = NightShift.queuedText("A, B review the recommended models", "", "Their changes are put to you when all are done.", open = true)
        assertTrue(open.endsWith("(not while you use it). Their changes are put to you when all are done."))
        val later = NightShift.queuedText("A reviews the recommended models", "", "Their changes are put to you when all are done.", open = false)
        assertEquals("🌙 Added to tonight's queue on the NAS: A reviews the recommended models. Their changes are put to you when all are done.", later)
        // The others as before: when it comes is said only while the night is still ahead.
        assertEquals("🌙 Added to tonight's queue on the NAS: \"Song\". It's in the Gallery in the morning.", NightShift.queuedText("\"Song\"", "It's in the Gallery in the morning.", "", open = false))
        assertFalse("morning" in NightShift.queuedText("\"Song\"", "It's in the Gallery in the morning.", "", open = true))
    }
}
