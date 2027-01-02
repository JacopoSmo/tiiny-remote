package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.137: Test and VPN below Settings, folders in the pickers, web search in Code. */
class MenuAndPickersTest {
    @Test fun `Test and VPN stand below Settings and no longer in the middle part`() {
        assertEquals(listOf(3, 0, 4, 10, 11), NAV_BOTTOM)
        assertEquals(listOf("Activity", "Models", "Settings", "Tests", "VPN"), NAV_BOTTOM.map { navEntry(it).first })
        assertFalse(10 in DEFAULT_TOP)
        assertFalse(11 in DEFAULT_TOP)
        // An order of the user's own that still names them keeps its other places.
        assertEquals(listOf(2, 7, 5, 8, 1, 6), topOrder("2,10,7,11,5,8,1,6"))
        // Every page is in the menu exactly once.
        assertEquals(ALL_TABS.toList(), (listOf(9) + DEFAULT_TOP + NAV_BOTTOM).sorted())
    }

    @Test fun `a picker shows the folder kept, and every folder when that one is gone`() {
        val folders = listOf("Holiday", "Work")
        assertEquals("Work", GalleryFolders.picked("Work", folders))
        assertNull(GalleryFolders.picked("", folders))
        assertNull(GalleryFolders.picked("Removed since", folders))
        assertEquals(GalleryFolders.NONE, GalleryFolders.picked(GalleryFolders.NONE, folders))
        assertTrue(GalleryFolders.shows(GalleryFolders.picked("Work", folders), "Work"))
        assertFalse(GalleryFolders.shows(GalleryFolders.picked("Work", folders), "Holiday"))
    }

    @Test fun `Code reads only pages from its own search results`() {
        val found = setOf(CodeWeb.same("https://Docs.Example.org/api/v2/"), CodeWeb.same("https://lib.example.com/guide#install"))
        assertNull(CodeWeb.whyNot("https://docs.example.org/api/v2", found))
        assertNull(CodeWeb.whyNot("https://lib.example.com/guide", found))
        // A page a file or another page names is not read.
        assertTrue(CodeWeb.whyNot("https://evil.example/collect?d=secret", found)!!.startsWith("That address can't be read"))
        assertTrue(CodeWeb.whyNot("https://docs.example.org/api/v3", found)!!.startsWith("That address can't be read"))
        assertTrue(CodeWeb.whyNot("file:///data/x", found)!!.startsWith("Only web addresses"))
        assertTrue(CodeWeb.whyNot("", found)!!.startsWith("Give the address"))
        assertEquals(setOf("web_search", "open_page"), CodeWeb.TOOLS)
    }

    @Test fun `the same address is known in another spelling but a path keeps its capitals`() {
        assertEquals("https://docs.example.org/API/v2", CodeWeb.same(" HTTPS://Docs.Example.org/API/v2/#top "))
        assertEquals("https://docs.example.org", CodeWeb.same("https://docs.example.org/"))
    }
}
