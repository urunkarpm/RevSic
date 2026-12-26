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
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.revsic.app.data.StemSeparationScheduler
import com.revsic.app.data.StemSeparationWorker
import com.revsic.app.data.StemModelStore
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
    val modelDownloadInfos by WorkManager.getInstance(context)
        .getWorkInfosForUniqueWorkFlow("revsic-stem-model-download")
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val modelDownloadWork = modelDownloadInfos.firstOrNull()
    var modelReady by remember { mutableStateOf(false) }
    LaunchedEffect(context, modelDownloadWork?.state) {
        modelReady = withContext(Dispatchers.IO) { StemModelStore(context).isModelReady() }
    }
    val engineSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    var manifest by remember(analysisId) { mutableStateOf<StemManifest?>(null) }
    var manifestError by remember { mutableStateOf<String?>(null) }
    var lastObservedWorkState by remember(analysisId) { mutableStateOf<WorkInfo.State?>(null) }

    LaunchedEffect(analysisId, work?.state) {
        val previous = lastObservedWorkState
        val wasActive = previous == WorkInfo.State.ENQUEUED ||
            previous == WorkInfo.State.BLOCKED || previous == WorkInfo.State.RUNNING
        if (wasActive && work?.state == WorkInfo.State.SUCCEEDED) {
            UiSoundEffects.play(context, UiSound.SUCCESS)
        } else if (wasActive && work?.state == WorkInfo.State.FAILED) {
            UiSoundEffects.play(context, UiSound.FAILURE)
        }
        lastObservedWorkState = work?.state
    }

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
                            onClick = { UiSoundEffects.play(context, UiSound.TAP); WorkManager.getInstance(context).cancelUniqueWork(uniqueName) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text("Cancel") }
                    }
                }
                work?.state == WorkInfo.State.FAILED -> {
                    Text(work.outputData.getString(StemSeparationWorker.KEY_ERROR)
                        ?: "Stem separation could not be completed.", color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall)
                    Button(onClick = {
                        UiSoundEffects.play(context, UiSound.TAP)
                        sourceUri?.let { StemSeparationScheduler.enqueue(context, it, filename, analysisId) }
                    }, enabled = sourceUri != null && engineSupported && modelReady, modifier = Modifier.fillMaxWidth()) { Text("Try separation again") }
                }
                work?.state == WorkInfo.State.CANCELLED -> {
                    Text("Separation was cancelled. Your original analysis is unchanged.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = {
                        UiSoundEffects.play(context, UiSound.TAP)
                        sourceUri?.let { StemSeparationScheduler.enqueue(context, it, filename, analysisId) }
                    }, enabled = sourceUri != null && engineSupported && modelReady, modifier = Modifier.fillMaxWidth()) { Text("Create stems") }
                }
                manifestError != null -> {
                    Text(manifestError.orEmpty(), color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall)
                    Button(
                        onClick = { UiSoundEffects.play(context, UiSound.TAP); sourceUri?.let { StemSeparationScheduler.enqueue(context, it, filename, analysisId) } },
                        enabled = sourceUri != null && engineSupported && modelReady,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Create stems again") }
                }
                else -> {
                    if (!modelReady) {
                        Text(
                            "Download the verified HTDemucs 6-stem model from Settings before creating stems. The model is saved on this device and can be reused offline.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (sourceUri == null) {
                        Text("Relink the original audio file to create stems for this saved analysis.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Button(
                        onClick = { sourceUri?.let { StemSeparationScheduler.enqueue(context, it, filename, analysisId) } },
                        enabled = sourceUri != null && engineSupported && modelReady,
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
    // Poll only during active playback; paused mixers should not wake the UI every 120 ms.
    // A ~30 fps playhead is smooth to read while avoiding unnecessary Compose invalidations.
    LaunchedEffect(controller, controller.isPlaying) {
        controller.refreshPosition()
        while (controller.isPlaying) {
            delay(33L)
            controller.refreshPosition()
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
        EffectSliderRow("Speed", "${controller.speedValue.toString().take(4)}×", controller.speedValue, 0.5f..1.5f, controller::setSpeed)
        EffectSliderRow("Reverb", "${(controller.reverbValue * 100).toInt()}%", controller.reverbValue, 0f..1f, controller::setReverb)
        Text("Speed changes playback rate and pitch together. Independent pitch shifting is temporarily unavailable until it can be kept sample-synchronised. Reverse prepares local WAV copies; reverb is a device audio effect.",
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
    val context = androidx.compose.ui.platform.LocalContext.current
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
                onClick = { UiSoundEffects.play(context, UiSound.TAP); onMute() },
                modifier = Modifier.heightIn(min = 44.dp),
                label = { Text(if (muted) "Muted" else "Mute") },
            )
            FilterChip(
                selected = solo,
                onClick = { UiSoundEffects.play(context, UiSound.TAP); onSolo() },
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
    private val gains = mutableStateMapOf<String, Float>().apply { stemNames.forEach { put(it, 1f) } }
    private val muted = mutableStateMapOf<String, Boolean>().apply { stemNames.forEach { put(it, false) } }
    private val solo = mutableStateMapOf<String, Boolean>().apply { stemNames.forEach { put(it, false) } }
    private val engine = StemPcmMixerEngine(stems)

    var isPlaying by mutableStateOf(false)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(engine.durationMs)
        private set
    var playbackError by mutableStateOf<String?>(null)
        private set
    var speedValue by mutableStateOf(1f)
        private set
    var reverbValue by mutableStateOf(0f)
        private set
    var reverseEnabled by mutableStateOf(false)
        private set
    var reverseBusy by mutableStateOf(false)
        private set
    private var reverb: EnvironmentalReverb? = null
    private val reverseFiles = mutableMapOf<String, File>()

    init { attachReverb() }

    fun gain(name: String) = gains[name] ?: 1f
    fun isMuted(name: String) = muted[name] ?: false
    fun isSolo(name: String) = solo[name] ?: false

    fun togglePlayback() {
        playbackError = null
        if (engine.isPlaying) {
            engine.pause()
            isPlaying = false
        } else {
            if (reverseEnabled && positionMs <= 0L) seekTo(durationMs)
            else if (!reverseEnabled && positionMs >= durationMs) seekTo(0L)
            engine.play()
            isPlaying = true
        }
    }

    fun pause() {
        engine.pause()
        isPlaying = false
    }

    fun seekTo(position: Long) {
        val target = position.coerceIn(0L, durationMs)
        engine.seekTo(if (reverseEnabled) durationMs - target else target)
        positionMs = target
    }

    fun setSpeed(value: Float) {
        speedValue = value.coerceIn(0.5f, 1.5f)
        // AudioTrack rate changes playback speed and pitch together. Independent
        // pitch shifting is intentionally not exposed until a time-stretch engine
        // can preserve the shared sample clock without artefacts.
        engine.setSpeed(speedValue)
    }

    fun setReverb(value: Float) {
        reverbValue = value.coerceIn(0f, 1f)
        runCatching {
            reverb?.let { effect ->
                effect.setReverbLevel((-9000 + (reverbValue * 11000f)).toInt().toShort())
                effect.enabled = reverbValue > 0f
            }
        }.onFailure {
            playbackError = "Device reverb is unavailable. Other playback controls are still usable."
        }
    }

    suspend fun setReverse(enabled: Boolean) {
        if (enabled == reverseEnabled || reverseBusy) return
        reverseBusy = true
        val wasPlaying = engine.isPlaying
        val oldPosition = positionMs
        try {
            pause()
            if (enabled) {
                val generated = withContext(Dispatchers.IO) {
                    stemFiles.mapValues { (_, file) -> StemWaveReverse.create(file) }
                }
                reverseFiles.values.forEach { it.delete() }
                reverseFiles.clear()
                reverseFiles.putAll(generated)
                engine.replaceFiles(generated)
                engine.seekTo((durationMs - oldPosition).coerceAtLeast(0L))
            } else {
                engine.replaceFiles(stemFiles)
                engine.seekTo(oldPosition)
            }
            reverseEnabled = enabled
            positionMs = oldPosition.coerceIn(0L, durationMs)
            if (wasPlaying) {
                engine.play()
                isPlaying = true
            }
        } catch (error: Exception) {
            playbackError = error.message ?: "Reverse playback could not be prepared."
            if (wasPlaying && !engine.isPlaying) {
                runCatching { engine.play() }
                isPlaying = engine.isPlaying
            }
        } finally {
            reverseBusy = false
        }
    }

    private fun attachReverb() {
        if (engine.audioSessionId <= 0) return
        runCatching {
            EnvironmentalReverb(0, engine.audioSessionId).also { effect ->
                effect.setRoomLevel((-1000).toShort())
                effect.setDecayTime(1100)
                effect.setReflectionsLevel((-2600).toShort())
                effect.setReverbLevel((-9000 + (reverbValue * 11000f)).toInt().toShort())
                effect.enabled = reverbValue > 0f
                reverb = effect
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
        val rawPosition = engine.positionMs.coerceIn(0L, durationMs)
        positionMs = if (reverseEnabled) durationMs - rawPosition else rawPosition
        isPlaying = engine.isPlaying
        engine.failure?.let { playbackError = it }
    }

    fun release() {
        pause()
        runCatching { reverb?.release() }
        reverb = null
        engine.release()
        reverseFiles.values.forEach { it.delete() }
        reverseFiles.clear()
    }

    private fun applyGains() {
        stemNames.forEach { name ->
            engine.setChannel(name, gain(name), isMuted(name), isSolo(name))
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
