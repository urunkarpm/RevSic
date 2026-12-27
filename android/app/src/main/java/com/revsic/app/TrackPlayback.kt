package com.revsic.app

import android.content.Context
import android.net.Uri
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.CircleShape
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.compose.runtime.withFrameNanos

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
    var expanded by rememberSaveable(controller) { mutableStateOf(false) }
    // Keep the scrubber responsive while playing, but do no periodic work while paused.
    // Compose animations themselves remain frame-synchronised to the display refresh rate.
    LaunchedEffect(controller, controller.isPlaying) {
        controller.refreshPosition()
        while (controller.isPlaying) {
            withFrameNanos { }
            controller.refreshPosition()
        }
    }
    BoxWithConstraints(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        val expandedWidth = maxWidth
        // One progress value drives width, height, shape and content. The old version
        // nested AnimatedVisibility's horizontal expansion inside an already animated
        // width, so the two layout animations fought and made the card bulge mid-open.
        val playerTransition = updateTransition(targetState = expanded, label = "original-player-transition")
        val panelWidth by playerTransition.animateDp(
            transitionSpec = { tween(durationMillis = 320, easing = FastOutSlowInEasing) },
            label = "original-player-width",
        ) { isExpanded -> if (isExpanded) expandedWidth else 56.dp }
        val panelHeight by playerTransition.animateDp(
            transitionSpec = { tween(durationMillis = 320, easing = FastOutSlowInEasing) },
            label = "original-player-height",
        ) { isExpanded -> if (isExpanded) 122.dp else 56.dp }
        val progress by playerTransition.animateFloat(
            transitionSpec = { tween(durationMillis = 320, easing = FastOutSlowInEasing) },
            label = "original-player-content",
        ) { isExpanded -> if (isExpanded) 1f else 0f }
        Surface(
            modifier = Modifier
                .width(panelWidth)
                .height(panelHeight)
                .clip(RoundedCornerShape(28.dp - 6.dp * progress)),
            shape = RoundedCornerShape(28.dp - 6.dp * progress),
            color = RevSicColors.elevatedSurface,
            contentColor = RevSicColors.ivory,
            shadowElevation = 8.dp,
            border = androidx.compose.foundation.BorderStroke(1.dp, RevSicColors.border.copy(alpha = 0.55f)),
        ) {
            Box(Modifier.fillMaxSize()) {
                // The compact affordance stays anchored at the left edge throughout.
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .alpha(1f - progress)
                        .clickable(enabled = !expanded) { expanded = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.GraphicEq,
                        contentDescription = "Expand original mix player",
                        tint = RevSicColors.chartreuse,
                    )
                }

                // Keep expanded content at its final width while the parent reveals it.
                // This prevents text and controls from reflowing on every animation frame.
                Column(
                    modifier = Modifier
                        .requiredWidth(expandedWidth)
                        .graphicsLayer { alpha = progress }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        IconButton(onClick = controller::togglePlayback) {
                            Icon(
                                imageVector = if (controller.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (controller.isPlaying) "Pause track" else "Play track",
                                tint = RevSicColors.chartreuse,
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text("Original mix", style = MaterialTheme.typography.titleSmall,
                                color = RevSicColors.ivory)
                            Text(
                                if (controller.isPlaying) "Playing" else "Ready when you are",
                                style = MaterialTheme.typography.labelSmall,
                                color = RevSicColors.mutedSage,
                            )
                        }
                        Text(
                            "${formatPlaybackTime(controller.positionMs)} / ${formatPlaybackTime(controller.durationMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = RevSicColors.mutedSage,
                        )
                        IconButton(onClick = { expanded = false }) {
                            Icon(Icons.Default.Close, contentDescription = "Collapse player",
                                tint = RevSicColors.mutedSage)
                        }
                    }
                    Slider(
                        value = controller.positionMs.toFloat().coerceIn(
                            0f, controller.durationMs.coerceAtLeast(1L).toFloat(),
                        ),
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
    }
}

private fun formatPlaybackTime(milliseconds: Long): String {
    val seconds = (milliseconds.coerceAtLeast(0L) / 1000L).toInt()
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
