package com.revsic.app

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay

internal class TrackPlaybackController(context: Context, uri: Uri) {
    private val player = ExoPlayer.Builder(context.applicationContext).build()
    var isPlaying by mutableStateOf(false)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var rangeEndMs = C.TIME_UNSET

    init {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) durationMs = player.duration.coerceAtLeast(0L)
            }
            override fun onPlayerError(exception: androidx.media3.common.PlaybackException) {
                error = "This audio file could not be played. Try choosing the original file again."
                isPlaying = false
            }
            override fun onEvents(player: Player, events: Player.Events) {
                if (rangeEndMs != C.TIME_UNSET && player.currentPosition >= rangeEndMs) {
                    rangeEndMs = C.TIME_UNSET
                    player.pause()
                }
            }
        })
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
    }

    fun playAt(startSeconds: Double, endSeconds: Double? = null) {
        val start = (startSeconds.coerceAtLeast(0.0) * 1000.0).toLong()
        rangeEndMs = endSeconds?.let { (it.coerceAtLeast(startSeconds) * 1000.0).toLong() } ?: C.TIME_UNSET
        player.seekTo(start)
        player.play()
        error = null
    }

    fun togglePlayback() {
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_ENDED) {
                rangeEndMs = C.TIME_UNSET
                player.seekTo(0L)
            }
            player.play()
        }
    }

    fun seekTo(position: Long) {
        rangeEndMs = C.TIME_UNSET
        player.seekTo(position.coerceIn(0L, durationMs.coerceAtLeast(0L)))
    }

    fun release() = player.release()

    fun refreshPosition() {
        if (rangeEndMs != C.TIME_UNSET && player.currentPosition >= rangeEndMs) {
            rangeEndMs = C.TIME_UNSET
            player.pause()
        }
        positionMs = player.currentPosition.coerceAtLeast(0L)
        if (player.duration != C.TIME_UNSET) durationMs = player.duration.coerceAtLeast(0L)
    }
}

private object C {
    const val TIME_UNSET = -9223372036854775807L
}

@Composable
internal fun TrackPlaybackPanel(controller: TrackPlaybackController) {
    LaunchedEffect(controller) {
        while (true) {
            controller.refreshPosition()
            delay(250)
        }
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconButton(onClick = controller::togglePlayback) {
                    Icon(
                        imageVector = if (controller.isPlaying) Icons.Default.Pause
                            else Icons.Default.PlayArrow,
                        contentDescription = if (controller.isPlaying) "Pause track" else "Play track",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Listen to the original mix", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (controller.isPlaying) "Playing" else "Ready when you are",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "${formatPlaybackTime(controller.positionMs)} / ${formatPlaybackTime(controller.durationMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Slider(
                value = controller.positionMs.toFloat().coerceIn(0f, controller.durationMs.coerceAtLeast(1L).toFloat()),
                onValueChange = { controller.seekTo(it.toLong()) },
                valueRange = 0f..controller.durationMs.coerceAtLeast(1L).toFloat(),
                enabled = controller.durationMs > 0L,
            )
            controller.error?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

private fun formatPlaybackTime(milliseconds: Long): String {
    val seconds = (milliseconds.coerceAtLeast(0L) / 1000L).toInt()
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
