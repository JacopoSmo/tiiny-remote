package app.tiinyremote

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import java.io.ByteArrayOutputStream

/**
 * Images kept in chats. A message's images go to the Tiiny at full size; when the next message is sent, the images of
 * the messages before shrink to [SMALL] px on their long side (smaller chat files, lighter requests), except those
 * marked ◎ Full size. The Tiiny's prompt cache misses once either way, so shrinking then rather than right after the
 * answer costs nothing more and leaves time to mark an image.
 */
object ChatImages {
    const val SMALL = 1024

    private fun bytes(uri: String): ByteArray? = try {
        Base64.decode(uri.substringAfter("base64,", ""), Base64.DEFAULT).takeIf { it.isNotEmpty() }
    } catch (e: IllegalArgumentException) {
        null
    }

    private fun mime(uri: String) = uri.removePrefix("data:").substringBefore(';')

    /** [uri] at most [SMALL] px on its long side, or null if it already is (or can't be read). */
    fun shrink(uri: String): String? {
        val b = bytes(uri) ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, bounds)
        val long = maxOf(bounds.outWidth, bounds.outHeight)
        if (long <= SMALL) return null
        var sample = 1
        while (long / (sample * 2) >= SMALL) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val k = minOf(1.0, SMALL.toDouble() / maxOf(bmp.width, bmp.height))
        val s = if (k < 1.0) Bitmap.createScaledBitmap(bmp, maxOf(1, (bmp.width * k).toInt()), maxOf(1, (bmp.height * k).toInt()), true) else bmp
        val out = ByteArrayOutputStream()
        val png = s.hasAlpha()
        s.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 85, out)
        return "data:${if (png) "image/png" else "image/jpeg"};base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    /** Images of [m] that would still shrink (not shrunk yet, not marked). */
    fun pending(m: ChatMsg): Boolean = m.image != null && !m.imagesSmall && m.images.indices.any { it !in m.fullImages }

    /**
     * The messages with their unmarked images shrunk; null if nothing changed. [old] must not hold the message being
     * sent. Each message is looked at once (then marked imagesSmall).
     */
    fun shrinkOld(old: List<ChatMsg>): Map<ChatMsg, ChatMsg>? {
        val changed = java.util.IdentityHashMap<ChatMsg, ChatMsg>()
        for (m in old) {
            if (!pending(m)) continue
            val imgs = m.images.mapIndexed { i, u -> if (i in m.fullImages) u else (shrink(u) ?: u) }
            changed[m] = m.copy(image = imgs.first(), moreImages = imgs.drop(1), imagesSmall = true)
        }
        return changed.takeIf { it.isNotEmpty() }
    }

    // Thumbnails for the chat, decoded once (a scroll doesn't decode the image again).
    private val thumbs = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    private fun key(uri: String) = "${uri.length}:${uri.hashCode()}:${uri.takeLast(32)}"

    /** A small preview of [uri] (about 192 px), cached. Off the main thread. */
    fun thumb(uri: String): Bitmap? {
        val k = key(uri)
        thumbs.get(k)?.let { return it }
        val b = bytes(uri) ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 192) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        thumbs.put(k, bmp)
        return bmp
    }

    /** An image of a chat, to attach again (at the size it's kept at). Off the main thread. */
    fun picked(uri: String): PickedImage? {
        val b = bytes(uri) ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1536) sample *= 2
        val preview = BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        return PickedImage(b, mime(uri).ifBlank { "image/jpeg" }, preview)
    }
}

/**
 * Removes metadata (camera details, GPS location, comments, a generator's prompt or workflow) from an image file.
 * JPEG: the APP1 (Exif, XMP) and APP13 (IPTC) segments and comments; PNG: the eXIf and text chunks; colour profiles
 * stay, the image isn't re-encoded. [strip] gives null when it can't read the file; [clean] then saves it anew.
 */
object Metadata {
    fun strip(b: ByteArray): ByteArray? = try {
        when {
            b.size > 4 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() -> jpeg(b)
            b.size > 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() -> png(b)
            else -> null
        }
    } catch (e: Exception) {
        null
    }

    /** [b] without metadata, and its type: stripped as above, else saved anew (PNG with transparency, else JPEG). */
    fun clean(b: ByteArray): Pair<ByteArray, String>? {
        strip(b)?.let { return it to (if (b[0] == 0x89.toByte()) "image/png" else "image/jpeg") }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 2048) sample *= 2
        val bmp = try {
            BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = sample })
        } catch (e: OutOfMemoryError) {
            null
        } ?: return null
        val out = ByteArrayOutputStream()
        val png = bmp.hasAlpha()
        bmp.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 92, out)
        return out.toByteArray() to (if (png) "image/png" else "image/jpeg")
    }

    private fun jpeg(b: ByteArray): ByteArray? {
        val out = ByteArrayOutputStream(b.size)
        out.write(b, 0, 2)
        var i = 2
        while (i + 4 <= b.size) {
            if (b[i] != 0xFF.toByte()) return null
            val marker = b[i + 1].toInt() and 0xFF
            if (marker == 0xFF) { i++; continue } // fill byte
            if (marker == 0x01 || marker in 0xD0..0xD7) { out.write(b, i, 2); i += 2; continue } // no length
            if (marker == 0xDA) { out.write(b, i, b.size - i); return out.toByteArray() } // image data to the end
            val len = ((b[i + 2].toInt() and 0xFF) shl 8) or (b[i + 3].toInt() and 0xFF)
            if (len < 2 || i + 2 + len > b.size) return null
            val drop = marker == 0xE1 || marker == 0xED || marker == 0xFE
            if (!drop) out.write(b, i, 2 + len)
            i += 2 + len
        }
        return null
    }

    private fun png(b: ByteArray): ByteArray? {
        val out = ByteArrayOutputStream(b.size)
        out.write(b, 0, 8)
        var i = 8
        while (i + 12 <= b.size) {
            val len = ((b[i].toInt() and 0xFF) shl 24) or ((b[i + 1].toInt() and 0xFF) shl 16) or
                ((b[i + 2].toInt() and 0xFF) shl 8) or (b[i + 3].toInt() and 0xFF)
            if (len < 0 || i + 12 + len > b.size) return null
            val type = String(b, i + 4, 4, Charsets.US_ASCII)
            if (type !in setOf("eXIf", "tEXt", "iTXt", "zTXt")) out.write(b, i, 12 + len)
            i += 12 + len
            if (type == "IEND") return out.toByteArray()
        }
        return null
    }
}
