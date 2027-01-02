package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** What is typed in Settings stays until one of the form's own fields is saved (5.9.7). */
class SettingsFormTest {
    private val s = AppSettings(tiinyUrl = "http://192.168.1.5", apiKey = "k")

    @Test fun `a setting outside the form keeps what is being typed`() {
        for (other in listOf(
            s.copy(layout = "tall"), s.copy(helperOn = !s.helperOn), s.copy(nightShift = !s.nightShift), s.copy(nightFrom = s.nightFrom + 1),
            s.copy(stayConnected = !s.stayConnected), s.copy(loadAhead = "auto"), s.copy(vpnPrimary = "tailscale"), s.copy(autoVpn = !s.autoVpn),
            s.copy(appLock = !s.appLock), s.copy(helperModel = "a/b"), s.copy(keepDecide = !s.keepDecide),
        )) assertEquals(settingsForm(s), settingsForm(other))
    }

    @Test fun `saving a field of the form shows what was saved`() {
        val saved = listOf(
            s.copy(tiinyUrl = "http://192.168.1.6"), s.copy(tiinyUrlAlt = "x"), s.copy(tiinyPrefer = "x"), s.copy(apiKey = "x"), s.copy(nasHost = "x"),
            s.copy(nasPort = 2222), s.copy(nasUser = "x"), s.copy(nasPassword = "x"), s.copy(unlockCommand = "x"), s.copy(autoUnlock = !s.autoUnlock),
            s.copy(tiinyPassword = "x"), s.copy(searxUrl = "x"), s.copy(searchMode = "x"), s.copy(tavilyKey = "x"),
        )
        assertEquals(settingsForm(s).size, saved.size)
        for (x in saved) assertNotEquals(settingsForm(s), settingsForm(x))
    }
}
