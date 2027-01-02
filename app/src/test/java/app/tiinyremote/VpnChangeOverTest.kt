package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The change from the primary VPN to the secondary (5.9.5): when it is made, and why not. */
class VpnChangeOverTest {
    @Test fun itIsMadeThoughTheAppOpenedWireGuardAndLeftTheScreen() {
        assertNull(VpnAuto.noChange(homeNow = false, homeBefore = false, onScreen = true, openedWireGuard = false))
        // 2 Jan 2027, 10:39: WireGuard was opened to wake it, the app was off the screen, and nothing more came.
        assertNull(VpnAuto.noChange(false, false, onScreen = false, openedWireGuard = true))
        assertNull(VpnAuto.noChange(null, null, onScreen = true, openedWireGuard = false))
    }

    @Test fun whenItIsNotMadeTheReasonIsSaid() {
        assertEquals("the app isn't on screen", VpnAuto.noChange(false, false, onScreen = false, openedWireGuard = false))
        assertEquals("you're on your home network", VpnAuto.noChange(true, false, onScreen = true, openedWireGuard = true))
        assertEquals("the network changed meanwhile", VpnAuto.noChange(null, false, onScreen = true, openedWireGuard = true))
    }

    @Test fun aDifferenceThatRoundsToNothingHasNoMinus() {
        assertEquals(listOf("±0 s", "±0 s", "+1 s", "−5 s"), listOf(-0.4, 0.2, 0.6, -5.1).map { TempTest.signedSecs(it) })
    }
}
