package app.tiinyremote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StorageMathTest {
    @Test fun bytesWithUsed() {
        val o = JSONObject("""{"status":"ok","data":{"total_bytes":2000000000000,"used_bytes":500000000000,"used_percent":25}}""")
        val (free, total) = StorageMath.freeAndTotalGb(o)!!
        assertEquals(1500.0, free, 1e-6)
        assertEquals(2000.0, total, 1e-6)
    }

    @Test fun asTiinyOs110SendsIt() {
        val o = JSONObject("""{"status":"ok","warns":[],"data":{"total_bytes":921123848192,"used_bytes":613014405120,"remaining_bytes":261284794368,
            "details":[{"name":"m","size_bytes":522422471537},{"name":"a","size_bytes":33090420209,"total_size":33090420209}]}}""")
        val (free, total) = StorageMath.freeAndTotalGb(o)!!
        assertEquals(261.28, free, 0.01)
        assertEquals(921.12, total, 0.01)
    }

    @Test fun biggestDiskAndUnitsFromNames() {
        val o = JSONObject("""{"data":[{"name":"boot","totalMb":512,"freeMb":200},{"name":"data","total_gb":1900,"available_gb":1200}],"warns":[]}""")
        val (free, total) = StorageMath.freeAndTotalGb(o)!!
        assertEquals(1200.0, free, 1e-6)
        assertEquals(1900.0, total, 1e-6)
    }

    @Test fun unitFromSizeWithoutName() {
        assertEquals(2000.0, StorageMath.gb("total", 2e12), 1e-6)
        assertEquals(2000.0, StorageMath.gb("total", 2e6), 1e-6)
        assertEquals(2000.0, StorageMath.gb("total", 2000.0), 1e-6)
    }

    @Test fun nothingUsable() {
        assertNull(StorageMath.freeAndTotalGb(JSONObject("""{"status":"ok","data":{"note":"x"},"warns":[]}""")))
    }

    @Test fun shapeHidesTexts() {
        assertEquals("{a: 1, b: …, c: [true]}", StorageMath.shape(JSONObject("""{"a":1,"b":"secret","c":[true]}""")))
    }
}
