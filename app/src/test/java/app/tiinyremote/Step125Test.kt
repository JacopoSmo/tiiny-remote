package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.125: a first frame's extending kept across pages. */
class Step125Test {
    @Test fun `the extending of a first frame starts as nothing, and says why it ended without an image`() {
        val none = FrameFit()
        assertFalse(none.waiting)
        assertNull(none.file)
        assertEquals("", none.failed)
        assertEquals("Extending was stopped; the first frame is as it was.", FrameFit.failed(stopped = true, error = "x"))
        assertTrue("no image came back" in FrameFit.failed(stopped = false, error = null))
        assertTrue("HTTP 500" in FrameFit.failed(stopped = false, error = "HTTP 500"))
    }
}
