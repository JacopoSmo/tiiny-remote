package app.tiinyremote

import android.content.ClipboardManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** A copied key is cleared after 60 seconds, and nothing copied since goes with it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class ClipTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun aKeyGoesAfterAMinute() {
        Clip.copy(ctx, "sk-123", secret = true)
        assertEquals("sk-123", Clip.text(ctx))
        shadowOf(Looper.getMainLooper()).idleFor(61, TimeUnit.SECONDS)
        assertFalse(ctx.getSystemService(ClipboardManager::class.java).hasPrimaryClip())
    }

    /** 5.9.4: in the background the app can't look first, and an answer copied after the key was cleared. */
    @Test
    fun anAnswerCopiedSinceStays() {
        Clip.copy(ctx, "sk-123", secret = true)
        val key = Clip.made
        assertTrue(Clip.goes(key, null, "sk-123"))
        Clip.copy(ctx, "the answer")
        assertFalse(Clip.goes(key, null, "sk-123"))
        shadowOf(Looper.getMainLooper()).idleFor(61, TimeUnit.SECONDS)
        assertEquals("the answer", Clip.text(ctx))
    }

    /** In the foreground: something copied in another app meanwhile is left alone. */
    @Test
    fun anotherAppsCopyStaysInTheForeground() {
        Clip.copy(ctx, "sk-123", secret = true)
        assertFalse(Clip.goes(Clip.made, "from elsewhere", "sk-123"))
        assertTrue(Clip.goes(Clip.made, "sk-123", "sk-123"))
    }
}
