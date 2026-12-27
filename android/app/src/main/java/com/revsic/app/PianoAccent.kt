package com.revsic.app

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

private const val PIANO_SAMPLE_RATE = 44_100
private const val FIRST_MIDI_NOTE = 60 // C4

@Composable
internal fun PianoAccent() {
    var expanded by remember { mutableIntStateOf(0) }
    val pianoPlayer = remember { PianoNotePlayer() }
    DisposableEffect(pianoPlayer) {
        onDispose { pianoPlayer.release() }
    }
    val density = LocalDensity.current
    val swipeThreshold = with(density) { 22.dp.toPx() }
    val barLevels = remember {
        listOf(0.28f, 0.44f, 0.34f, 0.62f, 0.48f, 0.78f, 0.55f, 0.88f, 0.67f,
            0.42f, 0.72f, 0.96f, 0.64f, 0.82f, 0.51f, 0.74f, 0.40f, 0.61f,
            0.86f, 0.57f, 0.76f, 0.46f, 0.66f, 0.35f, 0.54f, 0.30f)
    }

    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Canvas(
            modifier = Modifier.fillMaxWidth().height(66.dp)
                .clip(RoundedCornerShape(14.dp))
                .pointerInput(expanded, swipeThreshold) {
                    awaitEachGesture {
                        val down = awaitPointerEvent()
                        val start = down.changes.first().position
                        var last = start
                        var verticalTravel = 0f
                        var lastNote = -1
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.first()
                            if (!change.pressed) break
                            last = change.position
                            verticalTravel = last.y - start.y
                            if (expanded == 0 && verticalTravel < -swipeThreshold) {
                                expanded = 1
                                change.consume()
                                break
                            }
                            if (expanded == 0) {
                                val note = (last.x / size.width.coerceAtLeast(1) * 24)
                                    .toInt().coerceIn(0, 23) + FIRST_MIDI_NOTE
                                if (note != lastNote) {
                                    lastNote = note
                                    pianoPlayer.play(note)
                                }
                            }
                            change.consume()
                        }
                        if (expanded == 0 && kotlin.math.abs(verticalTravel) <= swipeThreshold) {
                            val note = (start.x / size.width.coerceAtLeast(1) * 24)
                                .toInt().coerceIn(0, 23) + FIRST_MIDI_NOTE
                            pianoPlayer.play(note)
                        }
                    }
                }
                .semantics {
                    contentDescription = "Interactive musical bars. Tap or glide across the bars to play notes. Swipe up to open the piano keyboard."
                },
        ) {
            val gap = 4.dp.toPx()
            val barWidth = (size.width - gap * (barLevels.size - 1)) / barLevels.size
            barLevels.forEachIndexed { index, level ->
                val barHeight = size.height * level
                val color = when {
                    index % 7 == 0 -> RevSicColors.coral
                    index % 5 == 0 -> RevSicColors.cyan
                    else -> RevSicColors.chartreuse
                }
                drawRoundRect(
                    color = color.copy(alpha = 0.92f),
                    topLeft = Offset(index * (barWidth + gap), (size.height - barHeight) / 2f),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
                )
            }
        }

        AnimatedVisibility(
            visible = expanded == 1,
            enter = expandVertically(
                animationSpec = tween(360, easing = FastOutSlowInEasing),
                expandFrom = androidx.compose.ui.Alignment.Top,
            ) + fadeIn(tween(220)),
            exit = shrinkVertically(
                animationSpec = tween(280, easing = FastOutSlowInEasing),
                shrinkTowards = androidx.compose.ui.Alignment.Top,
            ) + fadeOut(tween(160)),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.62f))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Canvas(
                    modifier = Modifier.fillMaxWidth().height(112.dp)
                        .pointerInput(expanded, swipeThreshold) {
                            awaitEachGesture {
                                val first = awaitPointerEvent().changes.first().position
                                var previousNote = pianoMidiNote(
                                    first.x.coerceIn(0f, size.width - 1f),
                                    size.width.toFloat(),
                                )
                                // A simple tap must play too; previously the keyboard
                                // only emitted notes after a move event.
                                pianoPlayer.play(previousNote)
                                var verticalTravel = 0f
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.first()
                                    if (!change.pressed) break
                                    verticalTravel = change.position.y - first.y
                                    if (verticalTravel > swipeThreshold) {
                                        expanded = 0
                                        change.consume()
                                        break
                                    }
                                    if (kotlin.math.abs(verticalTravel) <= swipeThreshold) {
                                        val x = change.position.x.coerceIn(0f, size.width - 1f)
                                        val note = pianoMidiNote(x, size.width.toFloat())
                                        if (note != previousNote) {
                                            previousNote = note
                                            pianoPlayer.play(note)
                                        }
                                    }
                                    change.consume()
                                }
                            }
                        }
                        .semantics { contentDescription = "Two-octave piano keyboard. Touch or slide across the keys to play." },
                ) {
                    val whiteCount = 14
                    val keyWidth = size.width / whiteCount
                    for (key in 0 until whiteCount) {
                        drawRoundRect(
                            color = Color(0xFFF4F0E8),
                            topLeft = Offset(key * keyWidth + 1.dp.toPx(), 0f),
                            size = Size(keyWidth - 2.dp.toPx(), size.height),
                            cornerRadius = CornerRadius(4.dp.toPx()),
                        )
                        drawLine(
                            color = Color(0xFF879078).copy(alpha = 0.45f),
                            start = Offset(key * keyWidth, 0f),
                            end = Offset(key * keyWidth, size.height),
                            strokeWidth = 1.dp.toPx(),
                        )
                    }
                    // Black-key pattern repeats across both octaves (no E#/B#).
                    val blackAfterWhite = setOf(0, 1, 3, 4, 5)
                    for (octave in 0..1) {
                        for (white in 0..6) {
                            if (white in blackAfterWhite) {
                                val x = (octave * 7 + white + 1) * keyWidth - keyWidth * 0.30f
                                drawRoundRect(
                                    color = Color(0xFF20251A),
                                    topLeft = Offset(x, 0f),
                                    size = Size(keyWidth * 0.60f, size.height * 0.61f),
                                    cornerRadius = CornerRadius(3.dp.toPx()),
                                )
                            }
                        }
                    }
                }
                Text(
                    "Swipe across the keys to play · swipe down to close",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun pianoMidiNote(x: Float, width: Float): Int {
    val keyWidth = width / 14f
    val safeX = x.coerceIn(0f, width - 0.01f)
    val whiteIndex = (safeX / keyWidth).toInt().coerceIn(0, 13)
    val localX = safeX - whiteIndex * keyWidth
    val blackAfter = setOf(0, 1, 3, 4, 5)
    val whiteSemitones = intArrayOf(0, 2, 4, 5, 7, 9, 11)
    val previousWhite = whiteIndex - 1
    val isBlackFromPrevious = previousWhite >= 0 &&
        previousWhite % 7 in blackAfter && localX <= keyWidth * 0.30f
    val isBlackAfterCurrent = whiteIndex % 7 in blackAfter && localX >= keyWidth * 0.70f
    if (isBlackFromPrevious) {
        val octave = previousWhite / 7
        return FIRST_MIDI_NOTE + octave * 12 + whiteSemitones[previousWhite % 7] + 1
    }
    val octave = whiteIndex / 7
    val semitone = whiteSemitones[whiteIndex % 7] + if (isBlackAfterCurrent) 1 else 0
    return FIRST_MIDI_NOTE + octave * 12 + semitone
}

private class PianoNotePlayer {
    private data class Voice(var active: Boolean = false, var phase: Double = 0.0, var phaseStep: Double = 0.0, var age: Int = 0)
    private val lock = java.lang.Object()
    private val voices = Array(MAX_VOICES) { Voice() }
    private val output = ShortArray(BLOCK_FRAMES)
    @Volatile private var released = false
    @Volatile private var audioTrack: AudioTrack? = null
    private val worker = Thread(::renderLoop, "RevSic-PianoAudio").apply { isDaemon = true; start() }

    fun play(midiNote: Int) {
        if (released || midiNote !in 0..127) return
        synchronized(lock) {
            val voice = voices.firstOrNull { !it.active } ?: voices.maxByOrNull { it.age } ?: return
            val frequency = 440.0 * 2.0.pow((midiNote - 69) / 12.0)
            voice.active = true; voice.phase = 0.0
            voice.phaseStep = 2.0 * PI * frequency / PIANO_SAMPLE_RATE
            voice.age = 0; lock.notifyAll()
        }
    }

    private fun renderLoop() {
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) }
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        val format = AudioFormat.Builder().setSampleRate(PIANO_SAMPLE_RATE)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
        val minimumBytes = AudioTrack.getMinBufferSize(PIANO_SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(BLOCK_FRAMES * Short.SIZE_BYTES)
        val track = runCatching {
            AudioTrack.Builder().setAudioAttributes(attributes).setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(maxOf(minimumBytes, BLOCK_FRAMES * Short.SIZE_BYTES * 4)).build()
        }.getOrNull()
        if (track == null || track.state != AudioTrack.STATE_INITIALIZED) {
            track?.release(); synchronized(lock) { released = true; lock.notifyAll() }; return
        }
        audioTrack = track
        try {
            while (!released) {
                synchronized(lock) {
                    while (!released && voices.none { it.active }) lock.wait()
                    if (released) break
                    renderBlockLocked()
                }
                if (track.playState != AudioTrack.PLAYSTATE_PLAYING) track.play()
                var offset = 0
                while (offset < output.size && !released) {
                    val written = track.write(output, offset, output.size - offset, AudioTrack.WRITE_BLOCKING)
                    if (written < 0) throw IllegalStateException("Piano audio output failed ($written).")
                    if (written == 0) break
                    offset += written
                }
                if (synchronized(lock) { voices.none { it.active } }) { track.pause(); track.flush() }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (_: Exception) {
            // Optional piano feedback must never interrupt analysis or playback.
        } finally {
            runCatching { track.pause(); track.flush(); track.stop() }; runCatching { track.release() }; audioTrack = null
        }
    }

    private fun renderBlockLocked() {
        for (frame in output.indices) {
            var mixed = 0.0
            for (voice in voices) {
                if (!voice.active) continue
                val t = voice.age.toDouble() / PIANO_SAMPLE_RATE
                val envelope = (1.0 - kotlin.math.exp(-t * 9.0)) * kotlin.math.exp(-t * 3.8) *
                    (1.0 - voice.age.toDouble() / NOTE_FRAMES).coerceAtLeast(0.0)
                mixed += (kotlin.math.sin(voice.phase) + 0.34 * kotlin.math.sin(voice.phase * 2.0) +
                    0.12 * kotlin.math.sin(voice.phase * 3.0)) * envelope
                voice.phase += voice.phaseStep
                if (voice.phase >= 2.0 * PI) voice.phase -= 2.0 * PI
                voice.age++; if (voice.age >= NOTE_FRAMES) voice.active = false
            }
            output[frame] = (mixed * 6_500.0).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    fun release() {
        if (released) return
        released = true; synchronized(lock) { lock.notifyAll() }
        runCatching { audioTrack?.stop() }; worker.interrupt(); runCatching { worker.join(600L) }
    }

    private companion object { const val MAX_VOICES = 8; const val BLOCK_FRAMES = 256; const val NOTE_FRAMES = (PIANO_SAMPLE_RATE * 0.42).toInt() }
}
    fun play(midiNote: Int) {
        val samples = createNote(midiNote)
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val format = AudioFormat.Builder()
            .setSampleRate(PIANO_SAMPLE_RATE)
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
            if (track.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING) != samples.size) return
            track.setVolume(0.82f)
            track.play()
            Thread.sleep(420)
        } catch (_: Exception) {
            // Instrument interaction is optional and must never interrupt analysis.
        } finally {
            runCatching { track?.pause() }
            runCatching { track?.flush() }
            runCatching { track?.release() }
        }
    }

    private fun createNote(midiNote: Int): ShortArray {
        val duration = 0.42
        val count = (PIANO_SAMPLE_RATE * duration).toInt()
        val frequency = 440.0 * 2.0.pow((midiNote - 69) / 12.0)
        return ShortArray(count) { index ->
            val t = index.toDouble() / PIANO_SAMPLE_RATE
            val envelope = (1.0 - kotlin.math.exp(-t * 9.0)) *
                kotlin.math.exp(-t * 3.8) * (1.0 - index.toDouble() / count).coerceAtLeast(0.0)
            val tone = sin(2.0 * PI * frequency * t) +
                0.34 * sin(4.0 * PI * frequency * t) +
                0.12 * sin(6.0 * PI * frequency * t)
            (tone * envelope * 8_500.0).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }
}
