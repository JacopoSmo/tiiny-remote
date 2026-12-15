package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** A tool call the Tiiny passed on as text is read and carried out (5.8.43, GitHub issue 12). */
class TextToolCallsTest {
    private val tools = setOf("edit_file", "write_file", "read_file")

    // The form of the reported answer (Qwen4-35B-A3B in Code), shortened.
    private val reported = "<tool_call>\n<function=edit_file>\n<parameter=path>\nindex.html\n</parameter>\n<parameter=old>\n" +
        "    if(cropAR && m !== \"move\"){ // keep\n      const iw = img.naturalWidth;\n    }\n</parameter>\n<parameter=new>\n" +
        "    if(cropAR && m !== \"move\"){\n      const isCorner = m.length === 2;\n    }\n</parameter>\n</function>\n</tool_call>"

    @Test
    fun theReportedCallIsRead() {
        val found = TextToolCalls.read(reported, tools)
        assertNotNull(found)
        assertEquals(1, found!!.calls.size)
        assertEquals("edit_file", found.calls[0].name)
        val a = JSONObject(found.calls[0].args)
        assertEquals("index.html", a.getString("path"))
        // To the letter: the indent stays, only the line breaks around the value go.
        assertEquals("    if(cropAR && m !== \"move\"){ // keep\n      const iw = img.naturalWidth;\n    }", a.getString("old"))
        assertEquals("", found.after)
    }

    @Test
    fun theJsonFormAndTwoCallsAreRead() {
        val text = "<tool_call>{\"name\": \"read_file\", \"arguments\": {\"path\": \"a.txt\"}}</tool_call>\n" +
            "<tool_call>\n<function=write_file>\n<parameter=path>\nb.txt\n</parameter>\n<parameter=content>\nhello\n</parameter>\n</function>\n</tool_call>"
        val found = TextToolCalls.read(text, tools)!!
        assertEquals(listOf("read_file", "write_file"), found.calls.map { it.name })
        assertEquals("a.txt", JSONObject(found.calls[0].args).getString("path"))
        assertEquals("hello", JSONObject(found.calls[1].args).getString("content"))
    }

    @Test
    fun whatIsNotACompleteOfferedCallIsLeftAlone() {
        assertNull("a tool that wasn't offered", TextToolCalls.read(reported.replace("edit_file", "delete_everything"), tools))
        assertNull("cut off before the end", TextToolCalls.read(reported.substringBefore("</parameter>\n</function>"), tools))
        assertNull("just the mark in a sentence", TextToolCalls.read("<tool_call> is how models ask for a tool.", tools))
        assertNull("no tools offered", TextToolCalls.read(reported, emptySet()))
    }

    private fun stream(pieces: List<String>, structured: Boolean = false): Pair<String, TextToolCalls.Found?> {
        val gate = TextToolCalls.Gate(true)
        val shown = StringBuilder()
        for (p in pieces) shown.append(gate.pass(p))
        shown.append(gate.settle(structured, tools))
        return shown.toString() to gate.found
    }

    @Test
    fun theCallNeverShowsWhileItStreams() {
        val whole = "Let me rewrite that block correctly:$reported"
        // In pieces that cut the mark and everything else at odd places, as a stream does.
        for (size in listOf(1, 3, 7, 50, 5000)) {
            val (shown, found) = stream(whole.chunked(size))
            assertEquals("pieces of $size", "Let me rewrite that block correctly:", shown)
            assertEquals("pieces of $size", "edit_file", found!!.calls[0].name)
        }
    }

    @Test
    fun textThatOnlyLooksLikeACallIsShownWhole() {
        val plain = "Use a < b here, and <tool_call> is only a word in this sentence."
        for (size in listOf(1, 4, 100)) assertEquals(plain, stream(plain.chunked(size)).first)
        val cut = "Fixing it:" + reported.take(120)
        assertEquals(cut, stream(cut.chunked(9)).first)
        // With a real call beside it, the Tiiny did its part: the text is shown as it came.
        assertEquals("x$reported", stream(listOf("x", reported), structured = true).first)
    }

    @Test
    fun withoutToolsNothingIsHeld() {
        val gate = TextToolCalls.Gate(false)
        assertEquals("<tool_call>", gate.pass("<tool_call>"))
        assertEquals("", gate.settle(false, emptySet()))
    }
}
