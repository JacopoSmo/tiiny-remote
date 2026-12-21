package app.tiinyremote

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File

/** A picture picked from the phone, scaled down and encoded for the Tiiny. */
class PickedImage(val bytes: ByteArray, val mime: String, val preview: Bitmap) {
    val dataUri get() = "data:$mime;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)

    /** Already on a transparent background (over 5% see-through), so no cut-out is needed. */
    val transparent: Boolean by lazy {
        if (!preview.hasAlpha()) return@lazy false
        val k = minOf(1.0, 256.0 / maxOf(preview.width, preview.height))
        val small = Bitmap.createScaledBitmap(preview, maxOf(1, (preview.width * k).toInt()), maxOf(1, (preview.height * k).toInt()), false)
        val px = IntArray(small.width * small.height)
        small.getPixels(px, 0, small.width, 0, 0, small.width, small.height)
        px.count { (it ushr 24) < 16 } > px.size / 20
    }
}

/** An audio clip picked or recorded on the phone. */
/** [note]: something to know about this audio that isn't in it (only its first 5 minutes are here, say): shown under it and put before its transcript. */
class PickedAudio(val bytes: ByteArray, val mime: String, val name: String, val seconds: Double? = null, val note: String? = null) {
    /** [text] (a transcript of this audio) with the note in front, so nobody takes a part for the whole. */
    fun noted(text: String) = if (note.isNullOrBlank() || text.isBlank()) text else "[$note]\n\n$text"
}

object Inputs {
    /** Larger files would run the phone out of memory (they're sent to the Tiiny in one piece). */
    /** An audio file in memory at most this big (a larger one ran the phone out of memory, and the app closed). */
    const val MAX_AUDIO = 100L * 1024 * 1024

    /** Reads a stream, refusing more than `max` bytes instead of crashing on a huge file. */
    fun readCapped(input: java.io.InputStream, max: Long, what: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > max) throw MediaException("$what is too big (over ${max / (1024 * 1024)} MB).")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    /** Loads a picture, turned upright and at most maxSide pixels on its long side. PNG if it has transparency, else JPEG. */
    fun image(ctx: Context, uri: Uri, maxSide: Int = 1536): PickedImage {
        val bmp: Bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val scale = minOf(1.0, maxSide.toDouble() / maxOf(w, h))
                decoder.setTargetSize(maxOf(1, (w * scale).toInt()), maxOf(1, (h * scale).toInt()))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val b = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                ?: throw MediaException("Couldn't read that image.")
            val scale = minOf(1.0, maxSide.toDouble() / maxOf(b.width, b.height))
            val scaled = if (scale < 1.0) Bitmap.createScaledBitmap(b, (b.width * scale).toInt(), (b.height * scale).toInt(), true) else b
            // Android 8 doesn't turn photos upright by itself (ImageDecoder above does): apply the camera's orientation.
            val degrees = try {
                ctx.contentResolver.openInputStream(uri)?.use {
                    when (android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
                        android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                        android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                        android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                        else -> 0f
                    }
                } ?: 0f
            } catch (e: Exception) {
                0f
            }
            if (degrees == 0f) scaled
            else Bitmap.createBitmap(scaled, 0, 0, scaled.width, scaled.height, android.graphics.Matrix().apply { postRotate(degrees) }, true)
        }
        val out = ByteArrayOutputStream()
        val png = bmp.hasAlpha()
        bmp.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 92, out)
        return PickedImage(out.toByteArray(), if (png) "image/png" else "image/jpeg", bmp)
    }

    fun audio(ctx: Context, uri: Uri): PickedAudio = try {
        audioOrThrow(ctx, uri)
    } catch (e: OutOfMemoryError) {
        throw MediaException("That audio file is too big for the phone's memory: a shorter one, or MP3 instead of WAV or FLAC.")
    }

    private fun audioOrThrow(ctx: Context, uri: Uri): PickedAudio {
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { readCapped(it, MAX_AUDIO, "That file") }
            ?: throw MediaException("Couldn't read that audio file.")
        var name = "audio"
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.let { name = it }
        }
        val mime = ctx.contentResolver.getType(uri) ?: "audio/mpeg"
        val secs = try {
            val r = android.media.MediaMetadataRetriever()
            try {
                r.setDataSource(ctx, uri)
                r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { it / 1000.0 }
            } finally {
                r.release()
            }
        } catch (e: Exception) {
            null
        }
        // FLAC gets no answer at all from the Tiiny's speech-to-text (the request just hangs, found by Tiiny's API
        // notes); Ogg/Opus isn't on its list either. Those are decoded here into a WAV it reads.
        val lower = name.lowercase()
        if ("flac" in mime || "ogg" in mime || "opus" in mime || lower.endsWith(".flac") || lower.endsWith(".ogg") || lower.endsWith(".opus")) {
            val (wav, cut) = decodeToWav(ctx, uri) ?: throw MediaException("Couldn't read $name: please convert it to WAV or MP3 first.")
            // Cut, and said (5.8.29; 5.8.28 refused the file): the first 5 minutes go on, with a note under the file
            // and in front of the transcript. Never cut without a word: a transcript of a 20-minute file ended at
            // minute 5 as if that were all.
            // The limit is in memory, not time: about 5 minutes of 48 kHz stereo, more of a smaller format; said as measured.
            val kept = if (cut) wavSeconds(wav) else null
            val first = kept?.let { "${maxOf(1L, Math.round(it / 60))} minute${if (Math.round(it / 60) > 1) "s" else ""}" } ?: "5 minutes or so"
            val note = if (cut) "Only the first $first of $name" + (secs?.let { " (of about ${Math.round(it / 60)})" } ?: "") +
                ": as FLAC or Ogg the phone can pass on no more. Convert it to MP3 or WAV to use all of it." else null
            return PickedAudio(wav, "audio/wav", name.substringBeforeLast('.') + ".wav", kept ?: secs, note)
        }
        return PickedAudio(bytes, mime, name, secs)
    }

    /** An audio file decoded by the phone into a 16-bit WAV (at most ~5 minutes), or null if it can't be. */
    private fun decodeToWav(ctx: Context, uri: Uri): Pair<ByteArray, Boolean>? = try {
        decodeOrNull(ctx, uri)
    } catch (e: Exception) {
        null
    } catch (e: OutOfMemoryError) {
        null
    }

    /** The WAV, and whether it ends at the limit with more of the file left. */
    private fun decodeOrNull(ctx: Context, uri: Uri): Pair<ByteArray, Boolean>? {
        val ex = android.media.MediaExtractor()
        try {
            ex.setDataSource(ctx, uri, null)
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?: return null
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            val codec = android.media.MediaCodec.createDecoderByType(fmt.getString(android.media.MediaFormat.KEY_MIME)!!)
            var rate = fmt.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE)
            var channels = fmt.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT)
            val pcm = java.io.ByteArrayOutputStream()
            var cut = false
            val limit = 300L * 48_000 * 2 * 2 // ~5 minutes of 48 kHz stereo (three copies of it fit in memory)
            try {
                codec.configure(fmt, null, null, 0)
                codec.start()
                val info = android.media.MediaCodec.BufferInfo()
                var inputDone = false
                // A decoder that takes nothing in and gives nothing out any more ends the reading (5.8.84): the loop had
                // no deadline, so such a file kept the phone turning for good. Stopped, what was decoded so far is used.
                var moved = System.currentTimeMillis()
                while (true) {
                    if (pcm.size() >= limit) { cut = true; break }
                    if (decodeStalled(moved, System.currentTimeMillis())) {
                        ApiLog.add("Audio file: the phone's decoder stopped answering after ${pcm.size() / 1024} KB of sound; " + (if (pcm.size() == 0) "nothing could be read" else "what was read so far is used"), "Create", isProblem = true)
                        cut = pcm.size() > 0
                        break
                    }
                    if (!inputDone) {
                        val i = codec.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                            if (n < 0) {
                                codec.queueInputBuffer(i, 0, 0, 0, android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                                moved = System.currentTimeMillis()
                            } else {
                                moved = System.currentTimeMillis()
                                codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                                ex.advance()
                            }
                        }
                    }
                    val o = codec.dequeueOutputBuffer(info, 10_000)
                    if (o == android.media.MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        codec.outputFormat.let { f ->
                            rate = f.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE)
                            channels = f.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT)
                        }
                    } else if (o >= 0) {
                        moved = System.currentTimeMillis()
                        val buf = codec.getOutputBuffer(o)!!
                        val chunk = ByteArray(info.size)
                        buf.position(info.offset)
                        buf.get(chunk)
                        pcm.write(chunk)
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            } finally {
                codec.stop()
                codec.release()
            }
            return if (pcm.size() == 0) null else Wav.build(pcm.toByteArray(), rate, channels) to cut
        } finally {
            ex.release()
        }
    }

    /** A picture from the app's own results, to build on (e.g. a 3D model from a generated image). */
    fun fromFile(file: File): PickedImage? {
        val bytes = try {
            file.readBytes()
        } catch (e: Exception) {
            return null
        }
        val preview = thumbnail(file, 1536) ?: return null
        val (clean, mime) = Metadata.clean(bytes) ?: return null
        return PickedImage(clean, mime, preview)
    }

    // Previews of results and the Gallery, decoded once at display size (5.8.21): scrolling back doesn't decode again.
    private val previews = object : android.util.LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** A small preview of a result picture, without loading the full size into memory; kept while it's unchanged. */
    fun thumbnail(file: File, maxSide: Int = 1024): Bitmap? {
        val key = "${file.path}|${file.lastModified()}|$maxSide"
        previews.get(key)?.let { return it }
        return decodeThumb(file, maxSide)?.also { previews.put(key, it) }
    }

    private fun decodeThumb(file: File, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        return BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}

/** Has the phone's audio decoder stood still too long: nothing taken in and nothing given out for 20 s? */
internal fun decodeStalled(lastMovedMs: Long, nowMs: Long): Boolean = nowMs - lastMovedMs > 20_000
