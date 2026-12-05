package app.tiinyremote

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** The app starts: its Application and the main screen are built without a crash. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF) // the test machine has no Conscrypt native library; the app falls back as on a phone without it
class StartTest {
    @Test
    fun appStarts() {
        // On a phone, AndroidX's startup provider sets WorkManager up; Robolectric doesn't run it.
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(androidx.test.core.app.ApplicationProvider.getApplicationContext())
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
