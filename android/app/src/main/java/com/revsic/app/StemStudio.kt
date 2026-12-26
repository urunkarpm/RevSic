package com.revsic.app

import android.content.Context
import android.net.Uri
import android.media.audiofx.EnvironmentalReverb
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.ExoPlayer
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.revsic.app.data.StemSeparationScheduler
import com.revsic.app.data.StemSeparationWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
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
                    Text("Shape the balance of each separated part", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(
                "Separate this mix on your device, then balance each available part. The first run downloads a verified model; later runs can use the saved model offline.",
                style = MaterialTheme.typography.bodyMedium,
            )
            when {
                mixer != null -> StemMixerPanel(mixer, onStemPlaybackStarted)
                !engineSupported -> Text("Stem separation currently requires Android 10 or later.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                work?.state == WorkInfo.State.RUNNING || work?.state == WorkInfo.State.ENQUEUED || work?.state == WorkInfo.State.BLOCKED -> {
                    val progress = work.progress.getFloat(StemSeparationWorker.KEY_PROGRESS, 0f)
                    val stage = work.progress.getString(StemSeparationWorker.KEY_STAGE) ?: "Preparing separation"
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(stage, style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                        Text("${(progress.coerceIn(0f, 1f) * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Slider(value = progress.coerceIn(0f, 1f), onValueChange = {}, enabled = false)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            "Runs locally; longer tracks need more time and memory.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { WorkManager.getInstance(context).cancelUniqueWork(uniqueName) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text("Cancel") }
                    }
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
                manifestError != null -> {
                    Text(manifestError.orEmpty(), color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall)
                    Button(
                        onClick = { sourceUri?.let { StemSeparationScheduler.enqueue(context, it, filename, analysisId) } },
                        enabled = sourceUri != null && engineSupported,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Create stems again") }
                }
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
                "These are estimates separated from the stereo mix, not original studio recordings. Guitar and piano are experimental channels; other instruments remain in Other, and some sound may bleed between parts.",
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
        val scope = rememberCoroutineScope()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Playback tools", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TextButton(enabled = !controller.reverseBusy,
                onClick = { scope.launch { controller.setReverse(!controller.reverseEnabled) } }) {
                Text(when { controller.reverseBusy -> "Preparing…"; controller.reverseEnabled -> "Play forward"; else -> "Reverse" })
            }
        }
        EffectSliderRow("Pitch", "${controller.pitchValue.toString().take(4)}×", controller.pitchValue, 0.5f..2f, controller::setPitch)
        EffectSliderRow("Speed", "${controller.speedValue.toString().take(4)}×", controller.speedValue, 0.5f..1.5f, controller::setSpeed)
        EffectSliderRow("Reverb", "${(controller.reverbValue * 100).toInt()}%", controller.reverbValue, 0f..1f, controller::setReverb)
        Text("Pitch changes tone independently of speed. Reverse prepares local WAV copies; reverb is a device audio effect.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        controller.playbackError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Text("Stem balance", style = MaterialTheme.typography.titleSmall)
        Text(
            "Adjust each part, then mute or solo it to compare what the separation retained.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
private fun EffectSliderRow(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValue: (Float) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Text(label, modifier = Modifier.size(width = 58.dp, height = 24.dp), style = MaterialTheme.typography.labelMedium)
        Slider(value = value, onValueChange = onValue, valueRange = range, modifier = Modifier.weight(1f).heightIn(min = 44.dp))
        Text(valueLabel, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(width = 42.dp, height = 24.dp))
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
            Text(stemDisplayName(name), modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = muted,
                onClick = onMute,
                modifier = Modifier.heightIn(min = 44.dp),
                label = { Text(if (muted) "Muted" else "Mute") },
            )
            FilterChip(
                selected = solo,
                onClick = onSolo,
                modifier = Modifier.padding(start = 8.dp).heightIn(min = 44.dp),
                label = { Text(if (solo) "Soloing" else "Solo") },
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Text("Level", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Slider(value = gain, onValueChange = onGain, modifier = Modifier.weight(1f).heightIn(min = 44.dp))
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
    private val stemFiles = stems.associate { it.name to it.file }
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
    var pitchValue by mutableStateOf(1f)
        private set
    var speedValue by mutableStateOf(1f)
        private set
    var reverbValue by mutableStateOf(0f)
        private set
    var reverseEnabled by mutableStateOf(false)
        private set
    var reverseBusy by mutableStateOf(false)
        private set
    private val reverbs = mutableMapOf<String, EnvironmentalReverb>()
    private val reverseFiles = mutableMapOf<String, File>()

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
                if (state == Player.STATE_READY) {
                    if (stem.name == masterName) this@StemMixerController.durationMs = player.duration.coerceAtLeast(0L)
                    attachReverb(stem.name, player)
                    player.playbackParameters = PlaybackParameters(speedValue, pitchValue)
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
            if (reverseEnabled && positionMs <= 0L) seekTo(durationMs)
            else if (!reverseEnabled && durationMs > 0L && positionMs >= durationMs) seekTo(0L)
            val target = players[masterName]?.currentPosition ?: 0L
            players.values.forEach { player ->
                // Align every decoder to the same master-clock position immediately
                // before starting; independent ExoPlayers cannot guarantee sample-accurate starts.
                player.seekTo(target)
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
        val playerTarget = if (reverseEnabled) (durationMs - target).coerceAtLeast(0L) else target
        players.values.forEach { it.seekTo(playerTarget) }
        positionMs = target
    }

    fun setPitch(value: Float) {
        pitchValue = value.coerceIn(0.5f, 2f)
        players.values.forEach { it.playbackParameters = PlaybackParameters(speedValue, pitchValue) }
    }

    fun setSpeed(value: Float) {
        speedValue = value.coerceIn(0.5f, 1.5f)
        players.values.forEach { it.playbackParameters = PlaybackParameters(speedValue, pitchValue) }
    }

    fun setReverb(value: Float) {
        reverbValue = value.coerceIn(0f, 1f)
        reverbs.values.forEach { effect ->
            runCatching {
                effect.setReverbLevel((-9000 + (reverbValue * 11000f)).toInt().toShort())
                effect.enabled = reverbValue > 0f
            }.onFailure {
                playbackError = "Device reverb is unavailable. Other playback controls are still usable."
            }
        }
    }

    suspend fun setReverse(enabled: Boolean) {
        if (enabled == reverseEnabled || reverseBusy) return
        reverseBusy = true
        val wasPlaying = isPlaying
        val oldPosition = positionMs
        try {
            if (enabled) {
                val generated = withContext(Dispatchers.IO) {
                    stemFiles.mapValues { (_, file) -> StemWaveReverse.create(file) }
                }
                reverseFiles.putAll(generated)
            }
            val target = if (enabled) {
                if (oldPosition <= 0L) 0L else (durationMs - oldPosition).coerceAtLeast(0L)
            } else {
                (durationMs - (players[masterName]?.currentPosition ?: 0L)).coerceAtLeast(0L)
            }
            stemNames.forEach { name ->
                val player = players[name] ?: return@forEach
                val file = if (enabled) reverseFiles[name] else stemFiles[name]
                if (file != null) {
                    player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                    player.prepare()
                    player.seekTo(target)
                    player.playbackParameters = PlaybackParameters(speedValue, pitchValue)
                }
            }
            reverseEnabled = enabled
            positionMs = if (enabled) (durationMs - target).coerceAtLeast(0L) else target
            applyGains()
            if (wasPlaying) players.values.forEach { it.play() }
        } catch (error: Exception) {
            playbackError = error.message ?: "Reverse playback could not be prepared."
        } finally {
            reverseBusy = false
        }
    }

    private fun attachReverb(name: String, player: ExoPlayer) {
        if (player.audioSessionId <= 0 || reverbs.containsKey(name)) return
        runCatching {
            EnvironmentalReverb(0, player.audioSessionId).also { effect ->
                effect.setRoomLevel((-1000).toShort())
                effect.setDecayTime(1100)
                effect.setReflectionsLevel((-2600).toShort())
                effect.setReverbLevel((-9000 + (reverbValue * 11000f)).toInt().toShort())
                effect.enabled = reverbValue > 0f
                reverbs[name] = effect
            }
        }.onFailure {
            playbackError = "Device reverb is unavailable. Other playback controls are still usable."
        }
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
        val rawPosition = master.currentPosition.coerceAtLeast(0L)
        if (master.duration > 0L) durationMs = master.duration
        positionMs = if (reverseEnabled) (durationMs - rawPosition).coerceAtLeast(0L) else rawPosition
        if (master.isPlaying) {
            players.filterKeys { it != masterName }.values.forEach { player ->
                if (kotlin.math.abs(player.currentPosition - rawPosition) > 25L) player.seekTo(rawPosition)
            }
        }
    }

    fun release() {
        pause()
        players.values.forEach { it.release() }
        reverbs.values.forEach { runCatching { it.release() } }
        reverbs.clear()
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

private fun stemDisplayName(name: String): String = when (name) {
    "guitar" -> "Guitar · experimental"
    "piano" -> "Piano · experimental"
    else -> name.replaceFirstChar { it.uppercase() }
}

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
