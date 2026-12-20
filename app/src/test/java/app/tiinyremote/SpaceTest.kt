package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The table of distances (5.8.79): each layout in itself in order, and the square one never wider than the tall. */
class SpaceTest {
    @Test fun eachLayoutIsInOrder() {
        for (s in listOf(Space.TALL, Space.SQUARE)) {
            assertTrue("$s", s.tight < s.gap && s.gap <= s.section)
            assertTrue("$s", s.page <= s.card + s.gap)
        }
    }

    @Test fun squareIsNeverWider() {
        val t = Space.TALL
        val q = Space.SQUARE
        assertTrue(q.page <= t.page && q.card <= t.card && q.gap <= t.gap && q.tight <= t.tight && q.section <= t.section)
    }

    @Test fun theLayoutChoosesTheSet() {
        assertEquals(Space.TALL, Space.of(false))
        assertEquals(Space.SQUARE, Space.of(true))
        // A chip's own height: nothing reserved around it.
        assertEquals(32f, Space.TOUCH.value)
    }

    @Test fun extraSmallIsOffered() {
        assertEquals(listOf("Extra small", "Small", "Normal", "Large"), UI_SCALES.map { it.second })
        assertEquals(listOf(0.75f, 0.85f, 1f, 1.15f), UI_SCALES.map { it.first.toFloat() })
    }
}
