package app.tiinyremote

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which status colour stands for what (his choice of 2 Jan 2027, 5.9.5), and how well the strong red can be read. */
class StatusColoursTest {
    private val c = StatusColours.DARK

    @Test fun aLoadHasFourColoursByTheFigureShown() {
        assertEquals(listOf(c.good, c.good, c.work, c.work), listOf(0.0, 50.0, 51.0, 75.0).map { c.load(it) })
        assertEquals(listOf(c.bad, c.bad, c.worst, c.worst), listOf(76.0, 90.0, 91.0, 100.0).map { c.load(it) })
        // 90.6 is shown as 91%, 90.4 as 90%.
        assertEquals(listOf(c.worst, c.bad), listOf(90.6, 90.4).map { c.load(it) })
    }

    @Test fun offlineAndEightyDegreesAreStrongRed() {
        assertEquals(listOf(DeviceState.UNREACHABLE), DeviceState.entries.filter { deviceTone(it) == Tone.WORST })
        assertEquals(c.worst, heatColour(80.0, c))
        assertEquals(c.work, heatColour(79.9, c))
    }

    private fun contrast(a: Color, b: Color): Float {
        val x = a.luminance() + 0.05f
        val y = b.luminance() + 0.05f
        return if (x > y) x / y else y / x
    }

    /** The strong red is under the 4.5:1 the other colours keep: known and chosen, so held here at what it has. */
    @Test fun theStrongRedOnADarkPageKeepsWhatItHas() {
        for (style in Look.STYLES.map { it.first }) {
            val look = Look.colors(style, true) ?: continue
            val bar = c.good.copy(alpha = 0.22f).compositeOver(look.surface) // the status bar's ground while online
            assertTrue("$style on the bar: ${contrast(c.worst, bar)}", contrast(c.worst, bar) >= 2.8f)
            assertTrue("$style on the page: ${contrast(c.worst, look.surface)}", contrast(c.worst, look.surface) >= 4.2f)
        }
    }

    @Test fun theStrongRedOnALightPageCanBeReadEverywhere() {
        val l = StatusColours.LIGHT
        for (style in Look.STYLES.map { it.first }) {
            val look = Look.colors(style, false) ?: continue
            for (t in listOf(l.good, l.worst)) { // online, offline
                val bar = t.copy(alpha = 0.22f).compositeOver(look.surface)
                assertTrue("$style: ${contrast(l.worst, bar)}", contrast(l.worst, bar) >= 4.5f)
            }
        }
    }
}

/** What the loaded models take of the NPU: one sum wherever it is shown (5.9.5). */
class NpuTakenTest {
    private fun model(id: String, share: Double?, status: String = "running") =
        ModelInfo(id = id, name = id, type = "Text Generation", npuUsage = share, loadTimeSec = 5, status = status, busy = false)

    @Test fun theLoadedOnesCountWithWhatTheyReallyTake() {
        assertEquals(0.0, RealShare.taken(emptyList()), 0.0)
        // flux-3-image-klein registers 22% and takes 36%; one that isn't loaded, or says nothing, adds nothing.
        val all = listOf(model("black-forest/flux-3-image-klein", 22.0), model("a/Chat", 40.0), model("a/Idle", 30.0, "stopped"), model("a/Loading", 9.0, "loading"), model("a/Silent", null))
        assertEquals(76.0, RealShare.taken(all), 0.001)
    }
}
