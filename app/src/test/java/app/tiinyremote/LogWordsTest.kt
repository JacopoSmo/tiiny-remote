package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileNotFoundException

/** The log names nothing of yours (5.9.4): no file's name, no words of a question or of an image's description. */
class LogWordsTest {
    private val marker = "Zanzibar"

    private fun job(kind: String, title: String) = NasAgent.NasJob("ab12", kind, "now", title, "done", 1L, 2L, 3L, "", "", emptyList(), false)

    @Test
    fun aFileByItsKind() {
        assertEquals("a .pdf file", LogWords.file("$marker.pdf"))
        assertEquals("a .html file", LogWords.file("site/$marker page/index.HTML"))
        assertEquals("a .env file", LogWords.file(".env"))
        assertEquals("a file", LogWords.file(marker))
        assertEquals("a file", LogWords.file("letter to $marker.family"))
    }

    @Test
    fun anErrorWithoutItsPath() {
        val e = FileNotFoundException("/data/user/0/app/files/code/$marker/index.html: open failed: ENOSPC (No space left on device)")
        assertEquals("FileNotFoundException ENOSPC (No space left on device)", LogWords.why(e))
        assertEquals("IllegalStateException", LogWords.why(IllegalStateException("$marker is odd")))
    }

    @Test
    fun aNasJobByItsNumberAndKind() {
        for (kind in listOf("image", "video", "music", "speech", "chat")) {
            val j = job(kind, "Something: $marker at night")
            assertEquals("Job ab12 ($kind)", NightShift.inLog(j))
            assertFalse(marker in NightShift.textInLog(j, "${j.title}: in the Gallery"))
        }
        // A test's title is the app's own and says what was tested.
        val test = job("speed", "Speed test: Arete + Qwen3-4B")
        assertTrue("Arete" in NightShift.inLog(test))
        assertEquals("2 pairs", NightShift.textInLog(test, "2 pairs"))
    }

    /** The lines themselves: none of these places puts a file's name or a job's title into the log. */
    @Test
    fun theLinesThatSaidNames() {
        val src = File(listOf(File("src/main/java"), File("app/src/main/java")).first { it.isDirectory }, "app/tiinyremote")
        val name = Regex("""ApiLog\.(?:add|once)\([^\n]*\$\{(?:file|f|s)\.name\}""")
        for (f in listOf("ImageTools.kt", "ToolsImages.kt", "StudioViewModel.kt", "StudioSend.kt", "StudioChats.kt", "GalleryImport.kt", "CodeWork.kt", "CodeFiles.kt", "CodeAnswer.kt", "CodeGitHub.kt"))
            assertEquals(f, null, name.find(File(src, f).readText())?.value)
        val title = Regex("""ApiLog\.(?:add|once)\([^\n]*\$\{j\.title\}""")
        for (f in listOf("NightShift.kt", "NightScreens.kt")) assertEquals(f, null, title.find(File(src, f).readText())?.value)
    }
}
