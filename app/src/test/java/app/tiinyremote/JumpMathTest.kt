package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Test

/** ⤒ ⤓ on a page that scrolls as one piece (5.8.67): where one press goes. */
class JumpMathTest {
    private val marks = listOf(0, 400, 1500, 2600)

    @Test fun upGoesToTheStartOfThisSectionThenTheOneBefore() {
        assertEquals(1500, JumpMath.up(1900, marks, 800))  // partway down a section: its start
        assertEquals(400, JumpMath.up(1500, marks, 800))   // at a start: the one before
        assertEquals(400, JumpMath.up(1505, marks, 800))   // just landed on it (a few pixels' slack)
        assertEquals(0, JumpMath.up(300, marks, 800))
        assertEquals(0, JumpMath.up(0, marks, 800))
    }

    @Test fun downGoesToTheNextStartAndThenTheEnd() {
        assertEquals(400, JumpMath.down(0, 3000, marks, 800))
        assertEquals(1500, JumpMath.down(400, 3000, marks, 800))
        assertEquals(2600, JumpMath.down(1600, 3000, marks, 800))
        assertEquals(3000, JumpMath.down(2600, 3000, marks, 800)) // no start below: the end
        assertEquals(2000, JumpMath.down(1600, 2000, marks, 800)) // a start beyond the end: the end
    }

    @Test fun withoutSectionsOnePressMovesNineTenthsOfAScreen() {
        assertEquals(280, JumpMath.up(1000, emptyList(), 800))
        assertEquals(0, JumpMath.up(500, emptyList(), 800))
        assertEquals(1720, JumpMath.down(1000, 3000, emptyList(), 800))
        assertEquals(3000, JumpMath.down(2800, 3000, emptyList(), 800))
    }
}
