package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.151: quieter live channels, the list A to Z, the quality line by two tests, a loaded-only memory line. */
class LiveChannelsTest {
    /** A LiveNotes with a clock moved by hand: [run] moves it on and runs what has come due. */
    private class Clock {
        var t = 0L
        val lines = ArrayList<String>()
        val kept = HashMap<String, String>()
        private val due = ArrayList<Pair<Long, () -> Unit>>()
        val notes = LiveNotes({ lines += it }, { ms, f -> due += (t + ms) to f }, { kept[it].orEmpty() }, { k, v -> kept[k] = v }, { t })
        fun run(ms: Long) { t += ms; val now = due.filter { it.first <= t }; due.removeAll(now); now.forEach { it.second() } }
    }

    @Test fun `both channels connect in one line and a new start of the app says nothing`() {
        val c = Clock()
        c.notes.connected("NPU status", "(a).")
        c.run(1_000); c.notes.connected("models", "(b).")
        c.run(3_000)
        assertEquals(listOf("Live channels (NPU status, models): connected (the app no longer asks every few seconds while it's open; a load or unload shows at once)."), c.lines)
        // The app starts again: what was said last is kept.
        val again = LiveNotes({ c.lines += it }, { _, f -> f() }, { c.kept[it].orEmpty() }, { k, v -> c.kept[k] = v }, { 0L })
        again.connected("NPU status", "(a)."); again.connected("models", "(b).")
        assertEquals(1, c.lines.size)
    }

    @Test fun `a loss that is over within the hold is never said`() {
        val c = Clock()
        c.notes.connected("models", "(b)."); c.run(3_000)
        c.notes.off("models", "couldn't connect"); c.run(4_000)
        c.notes.connected("models", "(b)."); c.run(20_000)
        assertEquals(listOf("Live models: connected (b)."), c.lines)
    }

    @Test fun `a loss that lasts is said once for both and the return too`() {
        val c = Clock()
        c.notes.connected("NPU status", "(a)."); c.notes.connected("models", "(b)."); c.run(3_000)
        c.notes.off("NPU status", "no answer (timeout)"); c.run(500); c.notes.off("models", "no answer (timeout)")
        c.run(9_000); assertEquals(1, c.lines.size) // the first hold not over yet
        c.run(1_000)
        assertEquals("Live channels (NPU status, models): off, no answer (timeout); the app asks as before.", c.lines.last())
        c.notes.connected("NPU status", "(a)."); c.run(3_000)
        assertEquals("Live NPU status: connected (a).", c.lines.last())
        assertEquals(3, c.lines.size)
    }

    @Test fun `an earlier timer does not cut a later hold short`() {
        val c = Clock()
        c.notes.connected("models", "(b)."); c.run(3_000)
        c.notes.off("models", "x"); c.run(2_000); c.notes.connected("models", "(b).")
        c.run(7_000); c.notes.off("models", "y")   // the first loss's timer fires one second after this
        c.run(1_000); assertEquals(1, c.lines.size)
        c.run(9_000); assertEquals("Live models: off, y; the app asks as before.", c.lines.last())
    }

    @Test fun `a call in text that cannot be read is known as such`() {
        val g = TextToolCalls.Gate(true)
        // As another user saw it on 29 Dec 2026: no closing marks for the values and the function.
        val shown = g.pass("Let me look.\n\n<tool_call>\n<function=read_file>\n<parameter=path>\nindex.html\n\n<parameter=from_line>\n228\n\n\n</tool_call>")
        assertEquals("Let me look.\n\n", shown)
        assertTrue(g.settle(structured = false, offered = setOf("read_file")).startsWith("<tool_call>"))
        assertTrue(g.unread); assertEquals(null, g.found)
        // A complete one is read, and nothing is "unread".
        val ok = TextToolCalls.Gate(true)
        ok.pass("<tool_call>\n<function=read_file>\n<parameter=path>\nindex.html\n</parameter>\n</function>\n</tool_call>")
        assertEquals("", ok.settle(structured = false, offered = setOf("read_file")))
        assertFalse(ok.unread); assertEquals("read_file", ok.found?.calls?.single()?.name)
    }

    @Test fun `the functions stand A to Z inside each part`() {
        val label = mapOf("translate" to "Translate", "describe" to "Describe an image", "tools" to "Uses tools (Automate)", "longdoc" to "Long documents", "image" to "Create images", "song" to "Songs")
        val sorted = RecChapters.sorted(listOf("translate", "describe", "tools", "longdoc", "song", "image"), tested = setOf("translate", "describe", "tools", "longdoc")) { label.getValue(it) }
        assertEquals(listOf("describe", "longdoc", "translate", "tools", "image", "song"), sorted)
    }

    private fun t(id: String, overall: Double, rate: Double, ref: Double? = null) =
        RecRank.Tested(id, id, overall = overall, chatRate = rate, others = if (ref == null) emptyMap() else mapOf("reference" to (ref to emptyMap())))

    @Test fun `one test on the quality line does not change a fast pick`() {
        val base = mapOf("chatfast" to listOf("plain"))
        // The figures of 29 Dec 2026: in the Reference the pick is a hair outside the 0.5; the other build is inside and slower.
        val reference = listOf(t("best", 9.83, 9.6), t("plain", 9.28, 25.0), t("uncensored", 9.44, 23.1))
        assertEquals("uncensored", RecRank.picks(reference, base, "the Reference test")["chatfast"]?.id) // one test alone: as before
        // With the newest set measured too, where the pick is close (9.4 against 9.8): it stays.
        val both = listOf(t("best", 9.83, 9.6, ref = 9.8), t("plain", 9.28, 25.0, ref = 9.4), t("uncensored", 9.44, 23.1, ref = 9.2))
        assertFalse("chatfast" in RecRank.picks(both, base, "the Reference test"))
        // Behind in both: it goes.
        val behind = listOf(t("best", 9.83, 9.6, ref = 9.8), t("plain", 9.28, 25.0, ref = 9.1), t("uncensored", 9.44, 23.1, ref = 9.5))
        assertEquals("uncensored", RecRank.picks(behind, base, "the Reference test")["chatfast"]?.id)
        // Close elsewhere, but another close model is clearly faster: speed still decides.
        val faster = listOf(t("best", 9.83, 9.6, ref = 9.8), t("plain", 9.28, 20.0, ref = 9.4), t("uncensored", 9.44, 23.1, ref = 9.2))
        assertEquals("uncensored", RecRank.picks(faster, base, "the Reference test")["chatfast"]?.id)
    }

    @Test fun `the second pick for Translate is DaisyRose`() {
        assertEquals(listOf("NousResearch/Arete-27B-Turbo", "RadixArk/DaisyRose-27B-Turbo"), Recs.basePicks()["translate"])
    }

    @Test fun `a model measured loaded only gets no at most`() {
        val pika = MemRecord(0L, "Pika-Labs/Pika-H3-Flex-Turbo", "Pika-H3-Flex-Turbo", "0.1.64", "nas", 49024.0, 0.0, 0.0, Double.NaN, Double.NaN, Double.NaN,
            12.0, Double.NaN, Double.NaN, 16.0, 28.0, "loaded only: a video takes minutes")
        assertEquals("Pika-H3-Flex-Turbo: 0.0 GB of the NPU's memory after loading, not measured at work: such a model takes its memory only while it works; " +
            "it registers 28% (loaded only: a video takes minutes)", pika.line())
        val asr = pika.copy(name = "Asr", loadedMb = 2048.0)
        assertTrue(asr.line().startsWith("Asr: 2.0 GB of the NPU's memory after loading, not measured at work; it registers 28%"))
    }
}
