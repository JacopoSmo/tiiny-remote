package app.tiinyremote

import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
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
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.flow.MutableStateFlow

/** The video playing now: the one opened last. The others pause (5.8.44: several open cards played together). */
internal object VideoNow {
    val current = MutableStateFlow<String?>(null)
}

/**
 * A result's video (5.8.44): it starts by itself and loops as before, but silent; 🔇 switches the sound on for this
 * video. Before, a video started with sound when its card opened or when it was swiped to.
 */
@Composable
internal fun ResultVideo(file: java.io.File, id: String, modifier: Modifier = Modifier) {
    var sound by remember(id) { mutableStateOf(false) }
    var player by remember(id) { mutableStateOf<android.media.MediaPlayer?>(null) }
    var view by remember(id) { mutableStateOf<VideoView?>(null) }
    val current by VideoNow.current.collectAsState()
    LaunchedEffect(id) { VideoNow.current.value = id }
    LaunchedEffect(current, player) {
        val v = view ?: return@LaunchedEffect
        runCatching { if (current == id) { if (!v.isPlaying) v.start() } else if (v.isPlaying) v.pause() }
    }
    LaunchedEffect(sound, player) { runCatching { player?.setVolume(if (sound) 1f else 0f, if (sound) 1f else 0f) } }
    DisposableEffect(id) {
        onDispose {
            player = null
            view = null
            if (VideoNow.current.value == id) VideoNow.current.value = null
        }
    }
    Box(modifier) {
        AndroidView(
            factory = { ctx ->
                VideoView(ctx).apply {
                    setVideoPath(file.absolutePath)
                    val mc = MediaController(ctx)
                    mc.setAnchorView(this)
                    setMediaController(mc)
                    setOnPreparedListener { mp ->
                        mp.isLooping = true
                        runCatching { mp.setVolume(0f, 0f) }
                        player = mp
                        if (VideoNow.current.value == id) start()
                    }
                    view = this
                }
            },
            modifier = Modifier.matchParentSize(),
        )
        TextButton(
            onClick = { sound = !sound; VideoNow.current.value = id },
            colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(50)),
        ) {
            if (sound) BtnLabel("Sound on", symbol = "🔊", note = "This video plays with sound: tap to silence it")
            else BtnLabel("Sound off", symbol = "🔇", note = "This video plays silent: tap for its sound")
        }
    }
}
