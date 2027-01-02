package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.139: the page "Test" is called "Tests"; what is kept under the old word stays. */
class TestsPageNameTest {
    @Test fun `the page is called Tests in the menu and in its guide`() {
        assertEquals("Tests", navEntry(10).first)
        assertEquals("Tests", pageGuide(10).first)
    }

    @Test fun `the tests' entries are shown as Tests and kept as Test`() {
        assertEquals("Tests", ApiLog.shown("Test"))
        assertEquals("VPN", ApiLog.shown("VPN"))
        // The kind entries are kept under, filters are saved by, and the app reads its own log by.
        assertTrue("Test" in ApiLog.TYPES)
        assertFalse("Tests" in ApiLog.TYPES)
    }

    @Test fun `no text points to a page called Test any more`() {
        val texts = WELCOME_TOUR.map { it.where + " " + it.text } + (0..11).flatMap { pageGuide(it).second }.map { it.where + " " + it.text }
        val old = Regex("""(?<![A-Za-z])Test → |→ Test(?![A-Za-z ])|the Test page""")
        assertEquals(emptyList<String>(), texts.filter { old.containsMatchIn(it) })
    }

    @Test fun `a tile on Start is still one Test`() {
        assertTrue("Test" in StartLook.TYPES)
        assertEquals("Test", StartLook.typeOfTab(10))
    }
}
