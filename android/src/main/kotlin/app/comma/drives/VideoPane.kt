package app.comma.drives

import android.app.ActivityManager
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import app.comma.R
import app.comma.core.Timeline
import app.comma.ui.*

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun VideoPane(replay: Replay) {
    val context = LocalContext.current.applicationContext
    var quick by remember { mutableStateOf(context.getSystemService(ActivityManager::class.java).isLowRamDevice) }
    var visible by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf(false) }
    val player = remember(replay) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            setSeekParameters(SeekParameters.EXACT)
            addListener(object : Player.Listener {
                override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo,
                                                      newPosition: Player.PositionInfo, reason: Int) {
                    if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) replay.nextClip()
                }
                override fun onRenderedFirstFrame() { visible = true }
                override fun onPlayerError(error: PlaybackException) {
                    if (replay.lens == Lens.Road && !quick) {
                        quick = true
                    } else {
                        failure = true
                        replay.pause()
                    }
                }
            })
        }
    }
    DisposableEffect(player) {
        replay.decoder = player
        onDispose {
            replay.decoder = null
            player.release()
        }
    }
    LaunchedEffect(player, replay.lens, quick) {
        failure = false
        visible = false
        val clip = if (quick && replay.lens == Lens.Road) R.raw.qcamera else replay.lens.clip
        val uri = "android.resource://${context.packageName}/$clip".toUri()
        player.setMediaItem(MediaItem.fromUri(uri), replay.time % Timeline.CLIP_MS)
        replay.seek(replay.time)
        player.prepare()
    }
    LaunchedEffect(player, replay.playing, replay.speed, replay.muted) {
        player.setPlaybackSpeed(replay.speed)
        player.volume = if (replay.muted) 0f else 1f
        player.playWhenReady = replay.playing
    }
    val opacity = animateFloatAsState(if (visible && !failure) 1f else 0f, tween(150), label = "First frame")
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        AndroidView(factory = { TextureView(it).also(player::setVideoTextureView) },
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = 10f / 9f // Fill 16:10 from a 16:9 camera without stretching the frame.
                alpha = opacity.value
            }, onRelease = { player.clearVideoTextureView(it) })
        if (failure) Label("Video unavailable", Type.label, colors.muted)
        Lenses(replay, Modifier.align(Alignment.TopEnd).padding(Space.sm))
    }
}

@Composable
private fun Lenses(replay: Replay, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    BackHandler(open) { open = false }
    val surface = modifier.background(colors.bg.copy(alpha = .92f), CircleShape)
    if (open) {
        Row(surface.padding(horizontal = Space.sm)) {
            Lens.entries.forEach { item ->
                val current = item == replay.lens
                Box(Modifier.heightIn(min = Space.hit).widthIn(min = Space.row)
                    .semantics { selected = current }.driveClick {
                        replay.lens = item
                        open = false
                    }, Alignment.Center) {
                    Label(item.name, Type.label, if (current) colors.text else colors.muted)
                }
            }
        }
    } else {
        Row(surface.heightIn(min = Space.hit).driveClick("Lenses") { open = true }
            .padding(horizontal = Space.lg), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            Label(replay.lens.name, Type.label)
            Glyph(R.drawable.ic_chevron_down, colors.muted, Space.lg, "Lenses")
        }
    }
}
