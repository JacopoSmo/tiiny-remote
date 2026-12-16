package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Video lengths: what a model takes, learnt from the Tiiny's own refusal. */
class VideoRuleTest {
    private val said = "MiniMax package supports 124..192 frames in increments of 17 for 832x480"

    @Test fun learntFromTheRefusal() {
        val (rule, size) = VideoRule.said(said)!!
        assertEquals(VideoRule(124, 192, 17), rule)
        assertEquals("832x480", size)
        assertEquals(listOf(124, 141, 158, 175, 192), rule.frames)
        assertNull(VideoRule.said("Request failed"))
    }

    @Test fun keptAsText() {
        assertEquals(VideoRule(124, 192, 17), VideoRule.of(VideoRule(124, 192, 17).text()))
        assertNull(VideoRule.of(""))
        assertNull(VideoRule.of("192,124,17"))
    }

    /** The whole seconds sent beside a frame count, and the request with the count under its name. */
    @Test fun framesInTheRequest() {
        assertEquals(5, videoSecondsBeside(124))
        assertEquals(8, videoSecondsBeside(192))
        assertEquals(listOf("frames", "num_frames", "form"), VIDEO_WAYS)
    }

    /** flux-3-image-klein takes about 36% though it registers 22%; other models as they register. */
    @Test fun realShares() {
        assertEquals(36.0, RealShare.of("black-forest-labs/flux-3-image-klein", 22.0)!!, 0.0)
        assertEquals(14.0, RealShare.extra("black-forest-labs/flux-3-image-klein", 22.0), 0.0)
        assertEquals(56.0, RealShare.of("RadixArk/DaisyRose-27B-Turbo", 56.0)!!, 0.0)
        assertEquals(14.0, RealShare.extra(mapOf("black-forest-labs/flux-3-image-klein" to 22.0, "x/y" to 5.0)), 0.0)
    }

    @Test fun labels() {
        assertEquals("Square 480p", sizeLabel("480x480"))
        assertEquals(
            listOf("1280x768" to "Wide 768p · 1280 × 768", "832x480" to "Wide 480p", "1344x768" to "Wide 768p · 1344 × 768"),
            sizeLabels(listOf("1280x768", "832x480", "1344x768")),
        )
    }

    /** 5.8.50: Format, then Resolution; the size follows. */
    @Test fun formatAndResolution() {
        val c = listOf("832x480", "480x832", "1344x768", "768x1344", "640x640")
        assertEquals(listOf("Square", "Tall", "Wide"), videoFormats(c))
        assertEquals("Wide", videoFormat("832x480"))
        assertEquals("Tall", videoFormat("480x832"))
        assertEquals(480, videoRes("480x832"))
        assertEquals(listOf("832x480" to "480p", "1344x768" to "768p"), videoResolutions(c, "Wide"))
        assertEquals("768x1344", videoPick(c, "Tall", 768))
        assertEquals("640x640", videoPick(c, "Square", 768)) // no 768p square: the format's smallest
        assertEquals(
            listOf("1280x768" to "768p · 1280 × 768", "1344x768" to "768p · 1344 × 768"),
            videoResolutions(listOf("1280x768", "1344x768"), "Wide"),
        )
    }

    @Test fun secondsBesideFrames() {
        assertEquals("5.2", videoSecondsLabel(124, 24))
        assertEquals("8", videoSecondsLabel(192, 24))
        assertEquals("6.6", videoSecondsLabel(158, 24))
    }

    @Test fun meshRefusal() {
        assertEquals(true, meshWantsExport("1 validation error for Trellis2TextureRequest\n  Value error, export_options and geometry_artifact require export=true"))
        assertEquals(false, meshWantsExport("model not loaded"))
    }

    /** 5.8.51: a stage that asks for a "mesh" gets the model, whatever the stage before called it. */
    @Test fun meshNames() {
        assertEquals(true, meshInput("mesh"))
        assertEquals(true, meshInput("mesh_glb"))
        assertEquals(false, meshInput("shape_artifact"))
        assertEquals(false, meshInput("image"))
        assertEquals(true, meshKind("mesh_glb"))
        assertEquals(true, meshKind("shape_mesh"))
        assertEquals(false, meshKind("mesh_preview"))
        assertEquals(false, meshKind("shape"))
    }
}
