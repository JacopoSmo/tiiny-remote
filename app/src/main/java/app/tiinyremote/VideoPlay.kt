package app.tiinyremote

import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player as Media3Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import kotlinx.coroutines.flow.MutableStateFlow

/** The video playing now: the one opened last. The others pause (5.8.44: several open cards played together). */
internal object VideoNow {
    val current = MutableStateFlow<String?>(null)
}

/** What a video shows when the phone can't play it (its format in [detail], as the player names it). */
internal fun videoCantPlay(detail: String): String =
    "This phone can't play this video here" + (if (detail.isBlank()) "" else " ($detail)") + ". Share or Save to phone opens it in another app."

/**
 * A result's video. It starts by itself, silent, and loops; a tap on it pauses it or plays it on; 🔇 switches the
 * sound on for this video. Only the video opened last plays.
 *
 * 5.8.50: played by the app's own player (Media3) on a plain texture, with its own buttons. Before, Android's video
 * view showed MiniMax-H3-Turbo's clips (AV1) black with their sound, its buttons showed only for a moment at the
 * bottom, and a tap on the video did not start it.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun ResultVideo(
    file: java.io.File, id: String, modifier: Modifier = Modifier, frame: java.io.File? = null,
    /** For the picture alone, not the slider under it: the full view's swipe to the next result, which a drag of the slider must not start. */
    picture: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    var sound by remember(id) { mutableStateOf(false) }
    var wanted by remember(id) { mutableStateOf(true) } // false once you paused it
    var away by remember(id) { mutableStateOf(false) } // the app isn't on the screen
    var playing by remember(id) { mutableStateOf(false) }
    var ratio by remember(id) { mutableStateOf(0f) }
    var failed by remember(id) { mutableStateOf<String?>(null) }
    var texture by remember(id) { mutableStateOf<TextureView?>(null) }
    var shown by remember(id) { mutableStateOf(false) } // its first frame is on the screen
    val current by VideoNow.current.collectAsState()
    val player = remember(id) {
        ExoPlayer.Builder(ctx, DefaultRenderersFactory(ctx).setEnableDecoderFallback(true)).build().apply {
            repeatMode = Media3Player.REPEAT_MODE_ALL
            volume = 0f
            setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(file)))
            prepare()
        }
    }
    DisposableEffect(id) {
        val listener = object : Media3Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) ratio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
            }
            override fun onRenderedFirstFrame() { shown = true }
            override fun onPlayerError(error: PlaybackException) {
                val detail = listOfNotNull(error.errorCodeName, error.cause?.message?.take(160)).joinToString(": ")
                failed = videoCantPlay(player.videoFormat?.sampleMimeType ?: "")
                ApiLog.add("Video player: ${file.name} didn't play: $detail", "Create", isProblem = true)
            }
        }
        // Which decoder the phone used and for which format, once per video: what tells a format the phone lacks
        // from a fault of the app. The two come in either order, so the line waits for both.
        val seen = object : AnalyticsListener {
            var decoder: String? = null
            var mime: String? = null
            fun say() {
                val d = decoder ?: return
                val m = mime ?: return
                if (VideoSeen.add(file.name)) ApiLog.add("Video player: ${file.name} ($m) plays with the phone's decoder $d", "Create")
            }
            override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                decoder = decoderName
                say()
            }
            override fun onVideoInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: androidx.media3.common.Format, decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?) {
                mime = format.sampleMimeType ?: format.codecs ?: "format not named"
                say()
            }
        }
        player.addListener(listener)
        player.addAnalyticsListener(seen)
        onDispose {
            player.removeListener(listener)
            player.removeAnalyticsListener(seen)
            player.release()
            if (VideoNow.current.value == id) VideoNow.current.value = null
        }
    }
    // The Gallery tile's frame, where the phone's reader gave none: what is on the screen now, taken once.
    LaunchedEffect(shown, texture) {
        val t = texture ?: return@LaunchedEffect
        if (!shown || frame == null || frame.exists()) return@LaunchedEffect
        kotlinx.coroutines.delay(200) // the texture has the frame a moment after the player says so
        val b = runCatching { t.bitmap }.getOrNull() ?: return@LaunchedEffect
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { VideoFrames.keep(b, frame) }
    }
    LaunchedEffect(id) { VideoNow.current.value = id }
    LaunchedEffect(current, wanted, away) { player.playWhenReady = current == id && wanted && !away }
    LaunchedEffect(sound) { player.volume = if (sound) 1f else 0f }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { away = true }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { away = false }
    // A tap: the video opened last pauses or plays on; another one takes over and plays.
    val toggle: () -> Unit = {
        if (current != id) {
            VideoNow.current.value = id
            wanted = true
        } else {
            wanted = !wanted
        }
    }
    // Where it is, for the slider (5.8.84): read four times a second while this video is on the screen.
    var pos by remember(id) { mutableStateOf(0L) }
    var dur by remember(id) { mutableStateOf(0L) }
    LaunchedEffect(id) {
        while (true) {
            pos = player.currentPosition
            dur = player.duration.takeIf { it > 0 } ?: 0L
            kotlinx.coroutines.delay(250)
        }
    }
    Column(modifier.background(Color.Black)) {
    BoxWithConstraints(
        Modifier.weight(1f).fillMaxWidth().then(picture).clickable(
            interactionSource = remember { MutableInteractionSource() }, indication = null,
            onClickLabel = "Pause or play this video", onClick = toggle,
        ),
        contentAlignment = Alignment.Center,
    ) {
        // The picture keeps its shape inside the space it has (black beside or above it).
        val r = if (ratio > 0f) ratio else 16f / 9f
        val box = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else r
        AndroidView(
            factory = { c -> TextureView(c).also { player.setVideoTextureView(it); texture = it } },
            modifier = if (r >= box) Modifier.fillMaxWidth().aspectRatio(r) else Modifier.fillMaxHeight().aspectRatio(r, matchHeightConstraintsFirst = true),
        )
        failed?.let {
            Text(it, color = Color.White, style = MaterialTheme.typography.bodySmall, modifier = Modifier.align(Alignment.Center).padding(Space.card))
        }
        val pill = Modifier.padding(4.dp).background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(50))
        val white = ButtonDefaults.textButtonColors(contentColor = Color.White)
        if (failed == null) TextButton(onClick = toggle, colors = white, modifier = Modifier.align(Alignment.BottomStart).then(pill)) {
            if (playing) BtnLabel("Pause", symbol = "⏸", note = "Pause this video; a tap on the video does the same")
            else BtnLabel("Play", symbol = "▶", note = "Play this video; a tap on the video does the same")
        }
        TextButton(onClick = { sound = !sound; VideoNow.current.value = id }, colors = white, modifier = Modifier.align(Alignment.TopEnd).then(pill)) {
            if (sound) BtnLabel("Sound on", symbol = "🔊", note = "This video plays with sound: tap to silence it")
            else BtnLabel("Sound off", symbol = "🔇", note = "This video plays silent: tap for its sound")
        }
    }
    if (failed == null) SeekBar(pos, dur, Modifier.fillMaxWidth().padding(horizontal = Space.card), light = true) { player.seekTo(it); pos = it }
    }
}

/**
 * The slider of a playing song or video (5.8.84): it moves with the playing, and a drag moves the playing to that
 * moment. Left of it the moment now, right of it the length. Nothing shows until the length is known.
 */
@Composable
internal fun SeekBar(posMs: Long, durMs: Long, modifier: Modifier = Modifier, light: Boolean = false, onSeek: (Long) -> Unit) {
    if (durMs <= 0) return
    var drag by remember { mutableStateOf<Float?>(null) }
    val at = drag ?: seekPart(posMs, durMs)
    val ink = if (light) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.gap)) {
        Text(clock((at * durMs).toLong()), style = MaterialTheme.typography.labelSmall, color = ink)
        Slider(
            value = at,
            onValueChange = { drag = it },
            onValueChangeFinished = { drag?.let { onSeek((it * durMs).toLong()) }; drag = null },
            modifier = Modifier.weight(1f).hint("Drag to move through it"),
        )
        Text(clock(durMs), style = MaterialTheme.typography.labelSmall, color = ink)
    }
}

/** How far through it is, 0 to 1. */
internal fun seekPart(posMs: Long, durMs: Long): Float = if (durMs <= 0) 0f else (posMs.toFloat() / durMs).coerceIn(0f, 1f)

/** The slider of the sound [file] while the app's player plays it; nothing otherwise. And why it didn't play, if it didn't. */
@Composable
internal fun SoundSeek(file: java.io.File, modifier: Modifier = Modifier) {
    Player.failed?.takeIf { it.first == file.name }?.let { Text(it.second, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    if (Player.playing != file.name) return
    var pos by remember(file.name) { mutableStateOf(0L) }
    var dur by remember(file.name) { mutableStateOf(0L) }
    LaunchedEffect(file.name) {
        while (true) {
            val (p, d) = Player.where()
            pos = p.toLong(); dur = d.toLong()
            kotlinx.coroutines.delay(250)
        }
    }
    SeekBar(pos, dur, modifier.fillMaxWidth()) { Player.seek(it.toInt()); pos = it }
}

/** A video's frame for its Gallery tile: scaled to 384 at most and kept as a JPEG. Returns what was kept. */
internal object VideoFrames {
    fun keep(b: android.graphics.Bitmap, to: java.io.File): android.graphics.Bitmap? = try {
        val (w, h) = frameSize(b.width, b.height)
        val small = if (w == b.width) b else android.graphics.Bitmap.createScaledBitmap(b, w, h, true)
        val tmp = java.io.File(to.parentFile, to.name + ".tmp")
        tmp.outputStream().use { small.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) }
        if (!tmp.renameTo(to)) tmp.delete()
        small
    } catch (e: Exception) {
        null
    }
}

/** A frame's size for a tile: its longer side 384 at most, its shape kept, never under 1. */
internal fun frameSize(w: Int, h: Int, max: Int = 384): Pair<Int, Int> {
    val long = maxOf(w, h)
    if (long <= max || long <= 0) return w to h
    return maxOf(1, w * max / long) to maxOf(1, h * max / long)
}

/** The videos whose decoder was logged already (one log line per video, not one per opening). */
internal object VideoSeen {
    private val names = java.util.Collections.synchronizedSet(HashSet<String>())
    fun add(name: String) = names.add(name)
}
