package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 5.8.104: the image kind in Quality sets; "Reading again" is the long conversation's. */
class SetImageTest {
    @Test fun aQualitySetDrawsItsOwnImage() {
        val seen = HashSet<String>()
        for (seed in 0L until 80L) {
            val t = QualityGen.tasks(seed).last()
            assertEquals("q_image", t.id)
            val (number, red, blue) = t.image.split(':').map { it.toInt() }
            assertTrue(number in 1000..9999 && red >= 2 && blue >= 2 && red + blue <= 7)   // seven shapes fit the row
            assertEquals(red to blue, QualityImage.row(red, blue).let { r -> r.count { it } to r.count { !it } })
            val want = number + red * blue
            assertEquals("number=$want", t.check)
            assertEquals(10, QualityCheck.score(t.check, "$want")!!.first)
            // What a model says that read the number only, or added a count or both counts.
            for (wrong in listOf(number, number + red, number + blue, number + red + blue)) assertEquals(2, QualityCheck.score(t.check, "$wrong")!!.first)
            assertTrue(t.rubric.startsWith("Right answer: $want "))
            assertTrue(QualityImage.url(t.image).startsWith("data:image/png;base64,iVBOR"))
            seen += t.image
        }
        assertTrue(seen.size > 40)
        // The twelve kinds before it draw the same for a seed as they did in 5.8.102.
        assertEquals(listOf("q_journey", "q_booking", "q_list", "q_tank", "q_trace", "q_needle", "q_ledger", "q_memory", "q_tools", "q_notool", "q_ontask", "q_absent", "q_image"),
            QualityGen.tasks(7L).map { it.id })
        // It travels to the NAS with its image, and comes back from a kept set with it.
        val set = QualitySet("fresh1", "Quality", 1L, "A", QualityGen.tasks(7L))
        assertEquals(QualityGen.tasks(7L).last().image, QualityMath.setFrom(QualityMath.setJson(set))!!.tasks.last().image)
    }

    @Test fun readingAgainIsTheLongConversations() {
        // 24 Dec 2026, a night's Temperature test: 6,434 of 6,820 tokens reused in the long conversation's second
        // request, 0 of 577 in the longer task's. The report said "0 of 577".
        fun b(prompt: Int, cached: Int) = TempTest.Run(7.0, true, reasoning = "because", prompt = prompt, cached = cached)
        val figures = listOf(590 to 0, 6820 to 6434, 577 to 0)
        val phases = TempTest.TASKS.mapIndexed { i, t ->
            TempTest.Phase(t.name, TempTest.Run(10.0, true, reasoning = "because"), TempTest.Run(6.0, false, reasoning = "because"), b(figures[i].first, figures[i].second), TempTest.Run(5.0, true, reasoning = "because"))
        }
        val r = TempTest.build("Q/M", "M", 0.93, 0.7, phases, stopped = false, at = 1L)
        assertTrue("Reading again: 6434 of 6820 prompt tokens reused in the second request of the long conversation." in r.report)
        assertEquals(6434, r.cached); assertEquals(6820, r.prompt)
        // Without a long conversation's figure (an agent before 2.9.40 with a failed phase), another task's stands.
        val short = TempTest.build("Q/M", "M", 0.93, 0.7, phases.take(1), stopped = false, at = 1L)
        assertTrue("Reading again: 0 of 590 prompt tokens reused in the second request." in short.report)
    }
}
