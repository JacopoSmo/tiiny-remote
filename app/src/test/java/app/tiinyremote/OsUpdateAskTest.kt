package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Test

/** The question before a TiinyOS install names the version the step installs. */
class OsUpdateAskTest {
    @Test
    fun namesTheVersionThatIsInstalled() {
        assertEquals("Install TiinyOS 0.1.66?", OsUpdateSteps.installAsk(OsUpdateSteps.target("0.1.66", "0.1.65", "0.1.64")))
        // 5.9.4: downloaded, but no longer offered: it read "Install TiinyOS ?".
        assertEquals("Install TiinyOS 0.1.65?", OsUpdateSteps.installAsk(OsUpdateSteps.target(null, "0.1.65", "0.1.64")))
        assertEquals("Install the downloaded TiinyOS?", OsUpdateSteps.installAsk(null))
    }
}
