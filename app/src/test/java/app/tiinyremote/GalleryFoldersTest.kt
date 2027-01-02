package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.122: the Gallery's folders and Code projects, the chapters of Recommended models, the Translating model menu. */
class GalleryFoldersTest {
    @Test fun `a folder's name is trimmed, kept once and sorted`() {
        assertEquals(listOf("Characters", "project X"), GalleryFolders.sorted(listOf(" project X ", "Characters", "", "characters")))
        assertEquals("My  folder".replace("  ", " "), GalleryFolders.clean("  My \n folder  "))
        assertEquals(GalleryFolders.MOST_LETTERS, GalleryFolders.clean("x".repeat(80)).length)
        assertEquals("Give the folder a name.", GalleryFolders.whyNot("   ", emptyList()))
        assertEquals("A folder with this name exists already.", GalleryFolders.whyNot("characters", listOf("Characters")))
        assertNull(GalleryFolders.whyNot("Scenes", listOf("Characters")))
        // Renaming a folder to itself in other capitals is fine; to another folder's name it isn't.
        assertNull(GalleryFolders.whyNot("CHARACTERS", listOf("Characters", "Scenes"), renaming = "Characters"))
        assertEquals("A folder with this name exists already.", GalleryFolders.whyNot("scenes", listOf("Characters", "Scenes"), renaming = "Characters"))
    }

    @Test fun `an entry shows under All, its own folder, or No folder`() {
        assertTrue(GalleryFolders.shows(null, "Characters"))
        assertTrue(GalleryFolders.shows(null, ""))
        assertTrue(GalleryFolders.shows("Characters", "Characters"))
        assertFalse(GalleryFolders.shows("Characters", "Scenes"))
        assertFalse(GalleryFolders.shows("Characters", ""))
        assertTrue(GalleryFolders.shows(GalleryFolders.NONE, ""))
        assertFalse(GalleryFolders.shows(GalleryFolders.NONE, "Scenes"))
        assertEquals("3 items moved to \"Scenes\".", GalleryFolders.moved(3, "Scenes"))
        assertEquals("1 item taken out of its folder.", GalleryFolders.moved(1, ""))
        assertEquals("Folder \"Scenes\" removed; its 2 items are in no folder now.", GalleryFolders.removed("Scenes", 2))
        assertEquals("Folder \"Scenes\" removed.", GalleryFolders.removed("Scenes", 0))
    }

    @Test fun `an entry keeps its folder, and one from before has none`() {
        val e = ResultEntry("i", "image", "T", listOf("f.png"), "", "m", 5L, folder = "Characters")
        assertEquals(e, ResultEntry.fromJson(e.toJson()))
        assertFalse(e.copy(folder = "").toJson().has("folder"))
        assertEquals("", ResultEntry.fromJson(e.copy(folder = "").toJson()).folder)
        // A changed copy (a vectorised image's drawing) stays in the folder.
        assertEquals("Characters", e.copy(files = listOf("d.svg"), text = "").folder)
    }

    @Test fun `Code projects are listed by their last change`() {
        val a = CodeViewModel.ProjectCard("alpha-site", 3, 2048, 100L, page = true)
        val b = CodeViewModel.ProjectCard("Beta", 0, 0, 300L, page = false)
        val c = CodeViewModel.ProjectCard("tools", 40, 3 * 1024 * 1024, 200L, page = false)
        assertEquals(listOf("Beta", "tools", "alpha-site"), GalleryCode.shown(listOf(a, b, c), "").map { it.name })
        assertEquals(listOf("alpha-site"), GalleryCode.shown(listOf(a, b, c), " SITE ").map { it.name })
        // 5.9.4: word by word, as 🔍 searches everywhere else.
        assertEquals(listOf("alpha-site"), GalleryCode.shown(listOf(a, b, c), "site alpha").map { it.name })
        assertEquals("3 files · 2 KB · changed Monday · has a web page", GalleryCode.line(a, "Monday"))
        assertEquals("No files yet", GalleryCode.line(b, "Monday"))
        assertEquals("40 files · 3.0 MB · changed Monday", GalleryCode.line(c, "Monday"))
        assertEquals("900 B", GalleryCode.size(900))
    }

    @Test fun `Recommended models stand in three chapters`() {
        val ranked = RecRank.RANKED.first()
        val unranked = Recs.TASKS.map { it.key }.first { it !in RecRank.RANKED }
        assertEquals(RecChapters.TESTS, RecChapters.of(ranked, tested = true))
        assertEquals(RecChapters.AGREE, RecChapters.of(ranked, tested = false))
        assertEquals(RecChapters.UNRANKED, RecChapters.of(unranked, tested = false))
        // By chapter; within a chapter A to Z by the title (5.8.151; without titles, by the keys).
        val keys = Recs.TASKS.map { it.key }
        val sorted = RecChapters.sorted(keys, tested = setOf(ranked))
        assertEquals(ranked, sorted.first())
        assertEquals(keys.toSet(), sorted.toSet())
        val chapters = sorted.map { RecChapters.of(it, it == ranked) }
        assertEquals(chapters.sortedBy { RecChapters.ALL.indexOf(it) }, chapters)
        assertEquals(keys.filter { it !in RecRank.RANKED }.sorted(), sorted.filter { RecChapters.of(it, false) == RecChapters.UNRANKED })
    }

    @Test fun `the Translating model menu goes by the direction, then all directions, then A to Z`() {
        fun row(n: String, on: Boolean = false) = GraderList.Row("v/$n", n, on)
        val o = TranslatorList.options(
            listOf(row("Qwen"), row("Arete", true), row("Daisy"), row("gemma"), row("Sage")),
            direction = mapOf("v/Arete" to 10.0, "v/Daisy" to 8.5), overall = mapOf("v/Arete" to 9.2, "v/Daisy" to 8.9, "v/Sage" to 8.7), way = "English → Czech",
        )
        assertEquals(listOf(
            MENU_HEADING to "By your Translate test, best first (English → Czech)",
            "v/Arete" to "● Arete$MENU_TAIL · 10.0",
            "v/Sage" to "○ Sage$MENU_TAIL · 8.7 over all directions",
            "v/Daisy" to "○ Daisy$MENU_TAIL · 8.5",
            MENU_HEADING to GraderList.UNTESTED,
            "v/gemma" to "○ gemma",
            "v/Qwen" to "○ Qwen",
        ), o)
        // No direction chosen: the overall marks, without the words.
        assertEquals("○ Sage$MENU_TAIL · 8.7", TranslatorList.options(listOf(row("Sage")), emptyMap(), mapOf("v/Sage" to 8.7), null)[1].second)
        // No result at all: A to Z, no headings.
        assertEquals(listOf("v/gemma", "v/Qwen"), TranslatorList.options(listOf(row("Qwen"), row("gemma")), emptyMap(), emptyMap(), "a → b").map { it.first })
        // Speech: a wait for a first piece that ran out marks the model (said in the log's line).
        assertEquals(20_000L, StreamSpeech.firstPieceWait(25_000L))
    }
}
