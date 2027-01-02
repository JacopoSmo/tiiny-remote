package app.tiinyremote

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** Test results cleared: what the recommendations showed by them goes at once (5.9.4: only after the next round of tests). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class ClearedResultsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val builtIn = Recs.basePicks().getValue("decide")[0]

    private fun model(id: String) = ModelInfo(id = id, name = id.substringAfterLast('/'), type = "Text Classification", npuUsage = 3.0, loadTimeSec = null, status = "stopped", busy = false)
    private fun result(id: String, right: Int) = DecisionRecord(at = 1L, id = id, name = id.substringAfterLast('/'), kind = "classify", right = right, asked = 30, medianSec = 1.0, failed = 0, npu = 3.0)
    private fun pick() = Recs.forTasks(listOf("decide")).first()

    @After fun tidy() = Recs.applyTests(emptyMap())

    @Test
    fun theDecisionPickFollowsAtOnce() {
        val tests = Tests(
            app, CoroutineScope(Dispatchers.Unconfined), app.getSharedPreferences("cleared-results", Context.MODE_PRIVATE),
            { DeviceClient("http://127.0.0.1:9", "") }, MutableStateFlow(false), {}, {}, { "" },
        )
        val other = "a/Decides-Better"
        tests.installedModels = listOf(model(builtIn), model(other))
        tests._decisionHistory.value = listOf(result(builtIn, 24), result(other, 30))
        tests.recsNow(tests.installedModels)
        assertEquals(other, pick().id)
        tests.clearDecisionHistory()
        assertEquals(builtIn, pick().id)
        assertNotEquals(true, pick().tested)
    }
}
