package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 5.8.93: what a 3D stage's model input gets, and the agent's version out of any answer. */
class RepairTest {
    private val shape = org.json.JSONObject().put("task_id", "t1").put("artifact_id", "shape")
    private val geometry = org.json.JSONObject().put("task_id", "t2").put("artifact_id", "geometry")
    private val glb = org.json.JSONObject().put("task_id", "t3").put("artifact_id", "glb")

    // 22 Dec 2026, TRELLIS.2-4B: texture lists "mesh_glb" as optional ("Edited GLB to encode before texture inference").
    // Shape returned "shape", simplify "geometry"; neither is a model file. The stage failed: "Is a directory".
    @Test fun anOptionalModelInputIsLeftEmptyWithoutAModelFile() {
        assertNull(meshRefFor("mesh_glb", optional = true, own = null, mesh = null, last = geometry))   // after simplify (40k)
        assertNull(meshRefFor("mesh_glb", optional = true, own = null, mesh = null, last = shape))      // Polygon budget Full
        assertEquals(glb, meshRefFor("mesh_glb", optional = true, own = null, mesh = glb, last = geometry))  // a real model file: passed on
        assertEquals(shape, meshRefFor("shape_artifact", optional = false, own = shape, mesh = null, last = geometry))  // its own result
    }

    // Hunyuan3D-2.1 (5.8.51): simplify requires a "mesh"; the shape stage calls its result "shape".
    @Test fun aRequiredModelInputStillGetsTheNewestModel() {
        assertEquals(shape, meshRefFor("mesh", optional = false, own = null, mesh = null, last = shape))
        assertEquals(glb, meshRefFor("mesh", optional = false, own = null, mesh = glb, last = shape))
        assertNull(meshRefFor("image", optional = false, own = null, mesh = glb, last = shape))   // not a model input
    }

    @Test fun theAgentsVersionComesWithEveryAnswer() {
        assertEquals("2.9.36", NasAgent.agentOf("TiinyRemoteNasAgent/2.9.36 Python/3.13.1"))
        assertNull(NasAgent.agentOf("nginx/1.27.3"))
        assertNull(NasAgent.agentOf(null))
    }
}
