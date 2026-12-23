package app.tiinyremote

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * The image of the Quality test's image task (5.8.101), drawn by the app so it is the same every time and holds
 * nothing but what the task asks about: a four-digit number in large seven-segment digits and, under it, a row of
 * red squares and blue circles. Written as a PNG by plain code: no Android here, so the automated tests check it.
 */
object QualityImage {
    const val SIZE = 448

    /** The Reference's image: 5830, three red squares, four blue circles. A task names its image as "number:red:blue". */
    const val REFERENCE = "5830:3:4"

    /** The shapes' order for [red] squares and [blue] circles: spread out, never all of one kind first. */
    internal fun row(red: Int, blue: Int): List<Boolean> {
        val out = ArrayList<Boolean>()
        var r = 0
        var b = 0
        // The kind that is further behind its share comes next (red first on a tie).
        while (r < red || b < blue) {
            val nextRed = b >= blue || (r < red && r * (blue + 1) <= b * (red + 1))
            if (nextRed) { out += true; r++ } else { out += false; b++ }
        }
        return out
    }

    // Seven segments, top to bottom: a (top), f and b (upper left, upper right), g (middle), e and c (lower left, lower right), d (bottom).
    private val SEGMENTS = mapOf(
        0 to "abcdef", 1 to "bc", 2 to "abged", 3 to "abgcd", 4 to "fgbc", 5 to "afgcd", 6 to "afgedc", 7 to "abc", 8 to "abcdefg", 9 to "abfgcd",
    )

    /** The pixels, red-green-blue, row by row. */
    internal fun pixels(number: Int, red: Int, blue: Int): ByteArray {
        val px = ByteArray(SIZE * SIZE * 3) { 255.toByte() }
        fun rect(x0: Int, y0: Int, w: Int, h: Int, r: Int, g: Int, b: Int) {
            for (y in y0.coerceAtLeast(0) until (y0 + h).coerceAtMost(SIZE)) for (x in x0.coerceAtLeast(0) until (x0 + w).coerceAtMost(SIZE)) {
                val i = (y * SIZE + x) * 3
                px[i] = r.toByte(); px[i + 1] = g.toByte(); px[i + 2] = b.toByte()
            }
        }
        val digits = number.coerceIn(0, 9999).toString().padStart(4, '0')
        val w = 72
        val h = 150
        val t = 16
        for ((n, ch) in digits.withIndex()) {
            val x = 44 + n * 96
            val y = 60
            val on = SEGMENTS.getValue(ch - '0')
            if ('a' in on) rect(x, y, w, t, 0, 0, 0)
            if ('g' in on) rect(x, y + (h - t) / 2, w, t, 0, 0, 0)
            if ('d' in on) rect(x, y + h - t, w, t, 0, 0, 0)
            if ('f' in on) rect(x, y, t, h / 2 + t / 2, 0, 0, 0)
            if ('b' in on) rect(x + w - t, y, t, h / 2 + t / 2, 0, 0, 0)
            if ('e' in on) rect(x, y + h / 2 - t / 2, t, h / 2 + t / 2, 0, 0, 0)
            if ('c' in on) rect(x + w - t, y + h / 2 - t / 2, t, h / 2 + t / 2, 0, 0, 0)
        }
        val shapes = row(red.coerceIn(0, 7), blue.coerceIn(0, 7)).take(7)
        val step = 56
        val side = 40
        val x0 = (SIZE - shapes.size * step) / 2 + (step - side) / 2
        val y0 = 300
        for ((n, isRed) in shapes.withIndex()) {
            val x = x0 + n * step
            if (isRed) rect(x, y0, side, side, 215, 40, 40)
            else {
                val c = side / 2.0
                for (dy in 0 until side) for (dx in 0 until side) {
                    val ox = dx + 0.5 - c
                    val oy = dy + 0.5 - c
                    if (ox * ox + oy * oy <= c * c) rect(x + dx, y0 + dy, 1, 1, 40, 80, 215)
                }
            }
        }
        return px
    }

    private fun chunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        fun int(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
        val name = type.toByteArray(Charsets.US_ASCII)
        out.write(int(data.size))
        out.write(name)
        out.write(data)
        out.write(int(CRC32().apply { update(name); update(data) }.value.toInt()))
    }

    /** The image as a PNG file's bytes. */
    fun png(number: Int, red: Int, blue: Int): ByteArray {
        val px = pixels(number, red, blue)
        // Each row with a 0 in front (no filter), then deflated.
        val raw = ByteArray(SIZE * (SIZE * 3 + 1))
        for (y in 0 until SIZE) System.arraycopy(px, y * SIZE * 3, raw, y * (SIZE * 3 + 1) + 1, SIZE * 3)
        val packed = ByteArrayOutputStream()
        val d = Deflater(Deflater.BEST_COMPRESSION)
        d.setInput(raw)
        d.finish()
        val buf = ByteArray(8192)
        while (!d.finished()) packed.write(buf, 0, d.deflate(buf))
        d.end()
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        val head = ByteArrayOutputStream()
        for (v in listOf(SIZE, SIZE)) head.write(byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte()))
        head.write(byteArrayOf(8, 2, 0, 0, 0)) // 8 bits a colour, red-green-blue, no interlace
        chunk(out, "IHDR", head.toByteArray())
        chunk(out, "IDAT", packed.toByteArray())
        chunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    private val made = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** The image a task names ([key], "number:red:blue") as a data URL for a chat request; blank for a key that isn't one. */
    fun url(key: String): String {
        val p = key.split(':').mapNotNull { it.toIntOrNull() }
        if (p.size != 3) return ""
        return made.getOrPut(key) { "data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(png(p[0], p[1], p[2])) }
    }
}
