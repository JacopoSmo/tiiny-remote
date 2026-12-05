package app.tiinyremote

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The app starts: its Application and the main screen are built without a crash. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StartTest {
    @Test
    fun appStarts() {
        try {
            Robolectric.buildActivity(MainActivity::class.java).setup()
        } catch (e: Throwable) {
            val frames = generateSequence(e) { it.cause }.take(4).joinToString("\ncaused by ") { t ->
                t.javaClass.name + ": " + t.message + "\n" + t.stackTrace.take(25).joinToString("\n") { "  at $it" }
            }
            throw AssertionError("STARTCRASH " + frames.replace("\n", " || "))
        }
    }
}
