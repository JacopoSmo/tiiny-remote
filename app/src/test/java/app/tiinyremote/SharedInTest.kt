package app.tiinyremote

import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** Shared into the app from another one (Android's share menu). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class SharedInTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @After
    fun tearDown() { Shared.incoming.value = null }

    private fun several(n: Int) = Intent(Intent.ACTION_SEND_MULTIPLE).setType("application/pdf")
        .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList((1..n).map { Uri.parse("content://files.example/$it") }))

    /** 5.9.4: several documents weren't offered this app at all, only several images. */
    @Test
    fun whatOneFileMayBeSeveralMayBeToo() {
        for (kind in Docs.MIMES.map { it.replace("text/*", "text/plain") } + "image/png") for (action in listOf(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)) {
            val found = ctx.packageManager.queryIntentActivities(Intent(action).setType(kind).addCategory(Intent.CATEGORY_DEFAULT).setPackage(ctx.packageName), 0)
            assertTrue("$action with $kind", found.any { it.activityInfo.name.endsWith("MainActivity") })
        }
    }

    @Test
    fun tenAtMostAndTheRestIsSaid() {
        Shared.take(ctx, several(3))
        assertEquals(3, Shared.incoming.value!!.uris.size)
        assertNull(Shared.cutSaid(3, 3))
        Shared.take(ctx, several(12))
        val inc = Shared.incoming.value!!
        assertEquals(10, inc.uris.size)
        assertEquals("12 files were shared; the first 10 are taken.", Shared.cutSaid(inc.sent, inc.uris.size))
    }

    /** Another app's files only: never a path on the phone, never this app's own results. */
    @Test
    fun onlyAnotherAppsFiles() {
        Shared.take(ctx, Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM,
            arrayListOf(Uri.parse("file:///data/x"), Uri.parse("content://${ctx.packageName}.files/y"), Uri.parse("content://other/z"))))
        assertEquals(listOf("content://other/z"), Shared.incoming.value!!.uris.map { it.toString() })
    }
}
