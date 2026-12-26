package com.revsic.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

internal enum class UiSound {
    SUCCESS,
    FAILURE,
    TAP,
}

/**
 * Small, locally synthesised interface tones. No network, decoder or media-player
 * dependency is involved, and these never request audio focus from music playback.
 */
internal object UiSoundEffects {
    private const val SAMPLE_RATE = 44_100
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val playbackMutex = Mutex()
    private val lock = Any()
    private var activePlayback: Job? = null

    fun play(context: Context, sound: UiSound) {
        val appContext = context.applicationContext
        val manager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        if (manager.ringerMode != AudioManager.RINGER_MODE_NORMAL) return

        synchronized(lock) {
            activePlayback?.cancel()
            activePlayback = scope.launch {
                playbackMutex.withLock {
                    playNow(appContext, sound)
                }
            }
        }
    }

    private suspend fun playNow(context: Context, sound: UiSound) {
        val samples = generatePcm(sound, SAMPLE_RATE)
        val durationMs = samples.size * 1_000L / SAMPLE_RATE
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val format = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        var track: AudioTrack? = null
        try {
            track = AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(samples.size * Short.SIZE_BYTES)
                .build()
            if (track.state != AudioTrack.STATE_INITIALIZED) return
            val written = track.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
            if (written != samples.size) return
            track.setVolume(0.42f)
            track.play()
            delay(durationMs + 90L)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // A device audio-route failure must never affect the analysis flow.
        } finally {
            runCatching { track?.pause() }
            runCatching { track?.flush() }
            runCatching { track?.release() }
        }
    }

    internal fun generatePcm(sound: UiSound, sampleRate: Int = SAMPLE_RATE): ShortArray {
        require(sampleRate in 8_000..192_000)
        val durationMs = when (sound) {
            UiSound.SUCCESS -> 390
            UiSound.FAILURE -> 300
            UiSound.TAP -> 46
        }
        val startHz = when (sound) {
            UiSound.SUCCESS -> 620.0
            UiSound.FAILURE -> 480.0
            UiSound.TAP -> 1_850.0
        }
        val endHz = when (sound) {
            UiSound.SUCCESS -> 1_020.0
            UiSound.FAILURE -> 315.0
            UiSound.TAP -> 1_250.0
        }
        val amplitude = when (sound) {
            UiSound.SUCCESS -> 0.24
            UiSound.FAILURE -> 0.18
            UiSound.TAP -> 0.13
        }
        val count = durationMs * sampleRate / 1_000
        val durationSeconds = durationMs / 1_000.0
        return ShortArray(count) { index ->
            val time = index.toDouble() / sampleRate
            val progress = (time / durationSeconds).coerceIn(0.0, 1.0)
            val frequency = startHz + (endHz - startHz) * progress
            val phase = 2.0 * PI * (startHz * time +
                (endHz - startHz) * time * time / (2.0 * durationSeconds))
            val attackMs = if (sound == UiSound.TAP) 2.0 else 9.0
            val releaseMs = if (sound == UiSound.TAP) 28.0 else 58.0
            val attack = (time / (attackMs / 1_000.0)).coerceIn(0.0, 1.0)
            val release = ((durationSeconds - time) / (releaseMs / 1_000.0)).coerceIn(0.0, 1.0)
            val tapDecay = if (sound == UiSound.TAP) exp(-5.5 * progress) else 1.0
            val fundamental = sin(phase)
            val softHarmonic = sin(phase * 2.0) * 0.10
            val sample = (fundamental + softHarmonic) * amplitude *
                minOf(attack, release) * tapDecay
            (sample * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }
}
