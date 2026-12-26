package com.revsic.app

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.revsic.app.data.StemSeparationScheduler
import com.revsic.app.data.StemSeparationWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

internal data class StemTrackFile(val name: String, val file: File)
internal data class StemManifest(val id: String, val durationSeconds: Double, val stems: List<StemTrackFile>)

@Composable
internal fun StemStudioSection(
    analysisId: String,
    filename: String,
    sourceUri: Uri?,
    originalIsPlaying: Boolean,
    onStemPlaybackStarted: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val uniqueName = "revsic-stem-separation-$analysisId"
    val workInfos by WorkManager.getInstance(context)
        .getWorkInfosForUniqueWorkFlow(uniqueName)
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val work = workInfos.firstOrNull()
    val engineSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    var manifest by remember(analysisId) { mutableStateOf<StemManifest?>(null) }
    var manifestError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(analysisId, work?.state, work?.outputData) {
        if (work?.state == WorkInfo.State.SUCCEEDED) {
            val outputDir = work.outputData.getString(StemSeparationWorker.KEY_OUTPUT_DIR)
            if (outputDir != null) {
                val parsed = withContext(Dispatchers.IO) { readStemManifest(File(outputDir, "manifest.json")) }
                manifest = parsed
                manifestError = if (parsed == null) "The separated audio files could not be opened." else null
            }
        } else if (manifest == null) {
            val saved = withContext(Dispatchers.IO) {
                readStemManifest(File(context.filesDir, "stem-studio/$analysisId/manifest.json"))
            }
            if (saved != null) manifest = saved
        }
    }

    val mixer = remember(manifest) {
        manifest?.let { StemMixerController(context, it.stems) }
    }
    DisposableEffect(mixer) { onDispose { mixer?.release() } }
    LaunchedEffect(originalIsPlaying) {
        if (originalIsPlaying) mixer?.pause()
    }

    StemStudioCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Surface(shape = CircleShape, color = RevSicColors.chartreuse.copy(alpha = 0.20f)) {
                    Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                        Text("S", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Stem Studio", style = MaterialTheme.typography.titleLarge)
                    Text("Hear the parts of this mix independently", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(
                "Create local AI-separated stems, then mute, solo or rebalance vocals, drums, bass, guitar, piano and the remaining instruments. First use downloads a verified model; it stays on this device.",
                style = MaterialTheme.typography.bodyMedium,
            )
            when {
                mixer != null -> StemMixerPanel(mixer, onStemPlaybackStarted)
                !engineSupported -> Text("Stem separation currently requires Android 10 or later.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                work?.state == WorkInfo.State.RUNNING || work?.state == WorkInfo.State.ENQUEUED || work?.state == WorkInfo.State.BLOCKED -> {
                    val progress = work.progress.getFloat(StemSeparationWorker.KEY_PROGRESS, 0f)
                    val stage = work.progress.getString(StemSeparationWorker.KEY_STAGE) ?: "Preparing separation"
                    Text(stage, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Slider(value = progress.coerceIn(0f, 1f), onValueChange = {}, enabled = false)
                    Text("This runs on your device. Longer tracks can take a while and use significant memory.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                work?.state == WorkInfo.State.FAILED -> {
                    Text(work.outputData.getString(StemSeparationWorker.KEY_ERROR)
                        ?: "Stem separation could not be completed.", color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall)
                    Button(onClick = {
                        sourceUri?.let { StemSeparationScheduler.enqueue(context, it, filename, analysisId) }
                    }, enabled = sourceUri != null && engineSupported, modifier = Modifier.fillMaxWidth()) { Text("Try separation again") }
                }
                work?.state == WorkInfo.State.CANCELLED -> {
                    Text("Separation was cancelled. Your original analysis is unchanged.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = {
                        sourceUri?.let { StemSeparationScheduler.enqueue(context, it, filename, analysisId) }
                    }, enabled = sourceUri != null && engineSupported, modifier = Modifier.fillMaxWidth()) { Text("Create stems") }
                }
                manifestError != null -> Text(manifestError.orEmpty(), color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
                else -> {
                    if (sourceUri == null) {
                        Text("Relink the original audio file to create stems for this saved analysis.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Button(
                        onClick = { sourceUri?.let { StemSeparationScheduler.enqueue(context, it, filename, analysisId) } },
                        enabled = sourceUri != null && engineSupported,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Create stems on this device") }
                }
            }
            Text(
                "These are AI estimates from a stereo mix, not original studio tracks. Some sounds may remain in more than one stem.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StemMixerPanel(controller: StemMixerController, onPlaybackStarted: () -> Unit) {
    LaunchedEffect(controller) {
        while (true) {
            controller.refreshPosition()
            delay(120)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(onClick = {
                if (!controller.isPlaying) onPlaybackStarted()
                controller.togglePlayback()
            }) {
                Icon(if (controller.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (controller.isPlaying) "Pause stems" else "Play stems",
                    tint = MaterialTheme.colorScheme.primary)
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(if (controller.isPlaying) "Playing separated mix" else "Separated mix ready",
                    style = MaterialTheme.typography.titleSmall)
                Text("${formatStemTime(controller.positionMs)} / ${formatStemTime(controller.durationMs)}",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = controller::resetMix) { Text("Reset mix") }
        }
        Slider(
            value = controller.positionMs.toFloat().coerceIn(0f, controller.durationMs.coerceAtLeast(1L).toFloat()),
            onValueChange = { controller.seekTo(it.toLong()) },
            valueRange = 0f..controller.durationMs.coerceAtLeast(1L).toFloat(),
            enabled = controller.durationMs > 0L,
        )
        controller.playbackError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        controller.stemNames.forEach { name ->
            StemChannelRow(
                name = name,
                color = stemColor(name),
                gain = controller.gain(name),
                muted = controller.isMuted(name),
                solo = controller.isSolo(name),
                onGain = { controller.setGain(name, it) },
                onMute = { controller.toggleMute(name) },
                onSolo = { controller.toggleSolo(name) },
            )
        }
    }
}

@Composable
private fun StemChannelRow(
    name: String,
    color: Color,
    gain: Float,
    muted: Boolean,
    solo: Boolean,
    onGain: (Float) -> Unit,
    onMute: () -> Unit,
    onSolo: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(color))
            Text(name.replaceFirstChar { it.uppercase() }, modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall)
            TextButton(onClick = onMute) { Text(if (muted) "Unmute" else "Mute") }
            TextButton(onClick = onSolo) { Text(if (solo) "Solo on" else "Solo") }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Text("VOL", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Slider(value = gain, onValueChange = onGain, modifier = Modifier.weight(1f))
            Text("${(gain * 100).toInt()}%", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun StemStudioCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            content()
        }
    }
}

internal class StemMixerController(context: Context, stems: List<StemTrackFile>) {
    val stemNames = stems.map { it.name }
    private val masterName = stemNames.first()
    private val gains = mutableStateMapOf<String, Float>().apply { stemNames.forEach { put(it, 1f) } }
    private val muted = mutableStateMapOf<String, Boolean>().apply { stemNames.forEach { put(it, false) } }
    private val solo = mutableStateMapOf<String, Boolean>().apply { stemNames.forEach { put(it, false) } }

    var isPlaying by mutableStateOf(false)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    var playbackError by mutableStateOf<String?>(null)
        private set

    private val players = stems.associate { stem ->
        val player = ExoPlayer.Builder(context.applicationContext).build()
        player.setAudioAttributes(AudioAttributes.DEFAULT, false)
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(stem.file)))
        player.volume = 0f
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                if (stem.name == masterName) this@StemMixerController.isPlaying = playing
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (stem.name == masterName && state == Player.STATE_READY) {
                    this@StemMixerController.durationMs = player.duration.coerceAtLeast(0L)
                }
                if (stem.name == masterName && state == Player.STATE_ENDED) {
                    this@StemMixerController.pause()
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                this@StemMixerController.playbackError =
                    "A stem could not be played. Try creating the stems again."
                this@StemMixerController.pause()
            }
        })
        player.prepare()
        stem.name to player
    }

    init { applyGains() }

    fun gain(name: String) = gains[name] ?: 1f
    fun isMuted(name: String) = muted[name] ?: false
    fun isSolo(name: String) = solo[name] ?: false

    fun togglePlayback() {
        playbackError = null
        if (isPlaying) {
            pause()
        } else {
            if (durationMs > 0L && positionMs >= durationMs) seekTo(0L)
            val target = positionMs
            players.values.forEach { player ->
                if (kotlin.math.abs(player.currentPosition - target) > 80L) player.seekTo(target)
                player.play()
            }
            isPlaying = true
        }
    }

    fun pause() {
        players.values.forEach { it.pause() }
        isPlaying = false
    }

    fun seekTo(position: Long) {
        val target = position.coerceIn(0L, durationMs.coerceAtLeast(0L))
        players.values.forEach { it.seekTo(target) }
        positionMs = target
    }

    fun setGain(name: String, value: Float) {
        gains[name] = value.coerceIn(0f, 1f)
        applyGains()
    }

    fun toggleMute(name: String) {
        muted[name] = !(muted[name] ?: false)
        applyGains()
    }

    fun toggleSolo(name: String) {
        solo[name] = !(solo[name] ?: false)
        applyGains()
    }

    fun resetMix() {
        stemNames.forEach {
            gains[it] = 1f
            muted[it] = false
            solo[it] = false
        }
        applyGains()
    }

    fun refreshPosition() {
        val master = players[masterName] ?: return
        positionMs = master.currentPosition.coerceAtLeast(0L)
        if (master.duration > 0L) durationMs = master.duration
        if (master.isPlaying) {
            players.filterKeys { it != masterName }.values.forEach { player ->
                if (kotlin.math.abs(player.currentPosition - positionMs) > 120L) player.seekTo(positionMs)
            }
        }
    }

    fun release() {
        pause()
        players.values.forEach { it.release() }
    }

    private fun applyGains() {
        val anySolo = solo.values.any { it }
        players.forEach { (name, player) ->
            player.volume = StemMixLogic.effectiveGain(
                gain = gain(name), muted = isMuted(name), solo = isSolo(name), anySolo = anySolo,
            )
        }
    }
}

private fun readStemManifest(file: File): StemManifest? = runCatching {
    val json = JSONObject(file.readText())
    val array = json.getJSONArray("stems")
    val stems = buildList {
        for (index in 0 until array.length()) {
            val item = array.getJSONObject(index)
            val name = item.getString("name")
            if (name in setOf("vocals", "drums", "bass", "guitar", "piano", "other")) {
                val path = File(item.getString("path"))
                require(path.isFile && path.length() > 44L)
                add(StemTrackFile(name, path))
            }
        }
    }
    require(stems.map { it.name }.toSet().containsAll(setOf("vocals", "drums", "bass", "other")))
    StemManifest(json.getString("id"), json.getDouble("duration_seconds"), stems)
}.getOrNull()

private fun stemColor(name: String): Color = when (name) {
    "vocals" -> RevSicColors.cyan
    "drums" -> RevSicColors.coral
    "bass" -> RevSicColors.chartreuse
    "guitar" -> RevSicColors.sonicBlue
    "piano" -> RevSicColors.ivory
    else -> RevSicColors.sonicBlue
}

private fun formatStemTime(milliseconds: Long): String {
    val seconds = (milliseconds.coerceAtLeast(0L) / 1000L).toInt()
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
