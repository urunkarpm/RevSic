package com.revsic.app

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.roundToInt

/**
 * Streams all stems through one AudioTrack. Every stem is read at the same
 * source-frame cursor, so no independent decoder clocks or drift correction
 * are involved. PCM buffers are bounded to BLOCK_FRAMES regardless of track
 * duration.
 */
internal class StemPcmMixerEngine(
    stems: List<StemTrackFile>,
) {
    private val lock = Any()
    private val sourceIoLock = Any()
    private var sources = stems.map { PcmStemSource(it.name, it.file) }
    private val gains = stems.associate { it.name to 1f }.toMutableMap()
    private val muted = stems.associate { it.name to false }.toMutableMap()
    private val solo = stems.associate { it.name to false }.toMutableMap()
    private val sampleRate = SAMPLE_RATE
    private val totalFrames = sources.minOfOrNull { it.frameCount } ?: 0L
    private val minBufferBytes = AudioTrack.getMinBufferSize(
        sampleRate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT,
    ).coerceAtLeast(BLOCK_FRAMES * CHANNELS * 2)
    private val track = AudioTrack.Builder()
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build(),
        )
        .setAudioFormat(
            AudioFormat.Builder()
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .build(),
        )
        .setBufferSizeInBytes(maxOf(minBufferBytes, BLOCK_FRAMES * CHANNELS * 2 * 4))
        .setTransferMode(AudioTrack.MODE_STREAM)
        .build()

    @Volatile private var released = false
    @Volatile private var playing = false
    @Volatile private var positionFrames = 0L
    @Volatile private var epochStartFrame = 0L
    @Volatile private var submittedFrame = 0L
    @Volatile private var playbackHeadBase = 0L
    @Volatile private var pendingSeek: Long? = null
    @Volatile private var speed = 1f
    @Volatile var failure: String? = null
        private set
    private var writer: Thread? = null

    val durationMs: Long get() = totalFrames * 1000L / sampleRate
    val positionMs: Long get() = currentPositionFrames * 1000L / sampleRate
    private val currentPositionFrames: Long
        get() {
            pendingSeek?.let { return it }
            if (!playing) return positionFrames
            val played = (playbackHeadPosition() - playbackHeadBase) and 0xffff_ffffL
            return (epochStartFrame + played).coerceIn(epochStartFrame, submittedFrame.coerceAtLeast(epochStartFrame))
        }

    private fun playbackHeadPosition(): Long = track.playbackHeadPosition.toLong() and 0xffff_ffffL
    val isPlaying: Boolean get() = playing
    val audioSessionId: Int get() = track.audioSessionId

    init {
        require(sources.isNotEmpty()) { "No separated stems were supplied." }
        require(sources.all { it.frameCount == totalFrames }) {
            "The separated stems have different durations and cannot be synchronised."
        }
        require(totalFrames > 0L) { "The separated stems contain no audio frames." }
        require(track.state == AudioTrack.STATE_INITIALIZED) { "The device audio output could not be initialised." }
    }

    fun setChannel(name: String, gain: Float, isMuted: Boolean, isSolo: Boolean) {
        synchronized(lock) {
            gains[name] = gain.coerceIn(0f, 1f)
            muted[name] = isMuted
            solo[name] = isSolo
        }
    }

    fun setSpeed(value: Float) {
        speed = value.coerceIn(0.5f, 1.5f)
        track.playbackRate = (sampleRate * speed).roundToInt()
    }

    fun seekTo(milliseconds: Long) {
        synchronized(lock) {
            pendingSeek = (milliseconds.coerceIn(0L, durationMs) * sampleRate / 1000L)
            if (!playing) positionFrames = pendingSeek ?: 0L
        }
    }

    fun play() {
        if (released || playing) return
        if (positionFrames >= totalFrames) seekTo(0L)
        playing = true
        track.play()
        if (writer?.isAlive != true) {
            writer = Thread(::writeLoop, "RevSic-PcmMixer").apply { start() }
        }
    }

    fun pause() {
        if (released) return
        positionFrames = currentPositionFrames
        playing = false
        if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause()
    }

    /** Swap to pre-reversed WAVs while stopped; the transport remains sample-aligned. */
    fun replaceFiles(files: Map<String, File>) {
        pause()
        synchronized(sourceIoLock) {
            synchronized(lock) {
                val replacements = sources.map { source ->
                    val file = files[source.name] ?: source.file
                    PcmStemSource(source.name, file)
                }
                require(replacements.all { it.frameCount == totalFrames }) {
                    "The reversed audio does not match the original duration."
                }
                sources.forEach(PcmStemSource::close)
                sources = replacements
                pendingSeek = null
                track.flush()
            }
        }
    }

    private fun writeLoop() {
        runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO) }
        val pcmBuffers = Array(sources.size) { ShortArray(BLOCK_FRAMES * CHANNELS) }
        val gainBuffers = FloatArray(sources.size)
        val mixed = ShortArray(BLOCK_FRAMES * CHANNELS)
        var cursor = positionFrames
        try {
            while (!released) {
                if (!playing) {
                    Thread.sleep(8L)
                    continue
                }
                val seek = synchronized(lock) { pendingSeek.also { pendingSeek = null } }
                if (seek != null) {
                    cursor = seek
                    track.pause()
                    track.flush()
                    epochStartFrame = seek
                    submittedFrame = seek
                    positionFrames = seek
                    playbackHeadBase = playbackHeadPosition()
                    if (playing) track.play()
                }
                if (cursor >= totalFrames) {
                    val framesToDrain = (totalFrames - epochStartFrame).coerceAtLeast(0L)
                    while (
                        playing && !released && pendingSeek == null &&
                        ((playbackHeadPosition() - playbackHeadBase) and 0xffff_ffffL) < framesToDrain
                    ) {
                        Thread.sleep(4L)
                    }
                    if (playing && pendingSeek == null) {
                        positionFrames = totalFrames
                        playing = false
                        track.pause()
                    }
                    continue
                }
                val frames = minOf(BLOCK_FRAMES.toLong(), totalFrames - cursor).toInt()
                val sourceSnapshot = synchronized(lock) { sources }
                val readCompleted = synchronized(sourceIoLock) {
                    val gainsReady = synchronized(lock) {
                        if (sources !== sourceSnapshot) false else {
                            val activeSolo = solo.values.any { it }
                            sourceSnapshot.forEachIndexed { index, source ->
                                gainBuffers[index] = StemMixLogic.effectiveGain(
                                    gain = gains[source.name] ?: 1f,
                                    muted = muted[source.name] == true,
                                    solo = solo[source.name] == true,
                                    anySolo = activeSolo,
                                )
                            }
                            true
                        }
                    }
                    if (gainsReady) sourceSnapshot.forEachIndexed { index, source ->
                        source.read(cursor, frames, pcmBuffers[index])
                    }
                    gainsReady
                }
                if (!readCompleted) continue
                StemPcmMath.mix(pcmBuffers, gainBuffers, mixed, frames)
                var offset = 0
                val sampleCount = frames * CHANNELS
                while (offset < sampleCount && playing && !released) {
                    val written = track.write(mixed, offset, sampleCount - offset, AudioTrack.WRITE_BLOCKING)
                    if (written < 0) error("Audio output failed (code $written).")
                    if (written == 0) break
                    check(written % CHANNELS == 0) { "Audio output returned a partial stereo frame." }
                    offset += written
                }
                if (offset > 0) {
                    cursor += offset / CHANNELS
                    submittedFrame = cursor
                }
            }
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (error: Exception) {
            failure = error.message ?: "Audio playback failed."
            playing = false
            runCatching { track.pause() }
        }
    }

    fun release() {
        if (released) return
        released = true
        playing = false
        runCatching { track.pause(); track.flush(); track.stop() }
        writer?.interrupt()
        runCatching { writer?.join(500L) }
        runCatching { track.release() }
        sources.forEach(PcmStemSource::close)
    }

    private class PcmStemSource(val name: String, val file: File) {
        private val input = RandomAccessFile(file, "r")
        private val readBuffer = ByteArray(BLOCK_FRAMES * CHANNELS * 2)
        private val dataOffset: Long
        private val dataBytes: Long
        val frameCount: Long

        init {
            require(input.length() >= 44L)
            fun readAscii(offset: Long, size: Int): String {
                val bytes = ByteArray(size)
                input.seek(offset)
                input.readFully(bytes)
                return bytes.toString(Charsets.US_ASCII)
            }
            require(readAscii(0, 4) == "RIFF" && readAscii(8, 4) == "WAVE") {
                "$name is not a WAV file."
            }
            var cursor = 12L
            var foundFormat = false
            var foundData = false
            var dataStart = 0L
            var bytes = 0L
            while (cursor + 8L <= input.length()) {
                input.seek(cursor)
                val chunk = ByteArray(4).also(input::readFully).toString(Charsets.US_ASCII)
                val size = readU32(cursor + 4L)
                val start = cursor + 8L
                require(start + size <= input.length()) { "$name contains a truncated WAV chunk." }
                when (chunk) {
                    "fmt " -> {
                        require(size >= 16L)
                        val format = readU16(start)
                        val channels = readU16(start + 2L)
                        val rate = readU32(start + 4L)
                        val bits = readU16(start + 14L)
                        require(format == 1 && channels == 2 && rate == SAMPLE_RATE.toLong() && bits == 16) {
                            "$name must be stereo 44.1 kHz PCM16."
                        }
                        foundFormat = true
                    }
                    "data" -> {
                        dataStart = start
                        bytes = size
                        foundData = true
                    }
                }
                cursor = start + size + (size and 1L)
            }
            require(foundFormat && foundData && bytes > 0L && bytes % 4L == 0L) {
                "$name has no valid PCM data."
            }
            dataOffset = dataStart
            dataBytes = bytes
            frameCount = dataBytes / (CHANNELS * 2L)
        }

        fun read(startFrame: Long, frames: Int, destination: ShortArray) {
            val byteCount = frames * CHANNELS * 2
            input.seek(dataOffset + startFrame * CHANNELS * 2L)
            input.readFully(readBuffer, 0, byteCount)
            for (index in 0 until frames * CHANNELS) {
                val offset = index * 2
                val low = readBuffer[offset].toInt() and 0xff
                val high = readBuffer[offset + 1].toInt()
                destination[index] = (low or (high shl 8)).toShort()
            }
        }

        private fun readU16(offset: Long): Int {
            input.seek(offset)
            return input.readUnsignedByte() or (input.readUnsignedByte() shl 8)
        }

        private fun readU32(offset: Long): Long {
            input.seek(offset)
            return input.readUnsignedByte().toLong() or
                (input.readUnsignedByte().toLong() shl 8) or
                (input.readUnsignedByte().toLong() shl 16) or
                (input.readUnsignedByte().toLong() shl 24)
        }

        fun close() = input.close()
    }

    companion object {
        private const val SAMPLE_RATE = 44_100
        private const val CHANNELS = 2
        private const val BLOCK_FRAMES = 2_048
    }
}

/** Pure PCM summing logic, separately testable without Android audio hardware. */
internal object StemPcmMath {
    internal data class Input(val samples: ShortArray, val gain: Float)

    fun mix(inputs: List<Input>, output: ShortArray, frames: Int) {
        val sampleCount = frames * 2
        require(inputs.all { it.samples.size >= sampleCount })
        require(output.size >= sampleCount)
        for (index in 0 until sampleCount) {
            var sum = 0f
            inputs.forEach { sum += it.samples[index] * it.gain.coerceIn(0f, 1f) }
            output[index] = sum.coerceIn(Short.MIN_VALUE.toFloat(), Short.MAX_VALUE.toFloat()).toInt().toShort()
        }
    }

    fun mix(stems: Array<ShortArray>, gains: FloatArray, output: ShortArray, frames: Int) {
        val sampleCount = frames * 2
        require(stems.size == gains.size && stems.all { it.size >= sampleCount })
        require(output.size >= sampleCount)
        for (index in 0 until sampleCount) {
            var sum = 0f
            for (stem in stems.indices) sum += stems[stem][index] * gains[stem].coerceIn(0f, 1f)
            output[index] = sum.coerceIn(Short.MIN_VALUE.toFloat(), Short.MAX_VALUE.toFloat()).toInt().toShort()
        }
    }
}
