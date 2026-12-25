package com.revsic.app.data

import android.content.ContentResolver
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileOutputStream
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal data class DecodedAudio(val sampleRateHz: Int, val channels: Int, val durationSeconds: Double)

internal class LocalAudioDecoder(private val resolver: ContentResolver) : LocalAudioDecoderPort {
    override suspend fun decode(uri: Uri, destination: File): DecodedAudio {
        val descriptor = try {
            resolver.openFileDescriptor(uri, "r")
                ?: throw IllegalArgumentException("RevSic could not open this audio file. Select it again.")
        } catch (error: SecurityException) {
            throw AudioAccessError.permissionRevoked(error)
        } catch (error: FileNotFoundException) {
            throw AudioAccessError.fileUnavailable(error)
        }
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var sampleRate = 0
        var channels = 0
        var duration = 0.0
        var inputEnded = false
        var outputEnded = false
        try {
            descriptor.use { pfd ->
                extractor.setDataSource(pfd.fileDescriptor)
                val track = (0 until extractor.trackCount).firstOrNull { index ->
                    extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                } ?: throw IllegalArgumentException("This file does not contain an audio track.")
                val inputFormat = extractor.getTrackFormat(track)
                val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                    ?: throw IllegalArgumentException("The audio codec could not be identified.")
                sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                duration = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) inputFormat.getLong(MediaFormat.KEY_DURATION) / 1_000_000.0 else 0.0
                if (duration > 0.0) {
                    require(duration <= MAX_DURATION_SECONDS) {
                        "Choose an audio track between 1 second and 15 minutes long."
                    }
                }
                extractor.selectTrack(track)
                val decoder = MediaCodec.createDecoderByType(mime)
                codec = decoder
                decoder.configure(inputFormat, null, null, 0)
                decoder.start()
                FileOutputStream(destination).use { output ->
                    val info = MediaCodec.BufferInfo()
                    while (!outputEnded) {
                        currentCoroutineContext().ensureActive()
                        if (!inputEnded) {
                            val inputIndex = decoder.dequeueInputBuffer(TIMEOUT_US)
                            if (inputIndex >= 0) {
                                val input = decoder.getInputBuffer(inputIndex)
                                    ?: throw IllegalStateException("Audio decoder input buffer unavailable.")
                                val size = extractor.readSampleData(input, 0)
                                if (size < 0) {
                                    decoder.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputEnded = true
                                } else {
                                    decoder.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                                    extractor.advance()
                                }
                            }
                        }
                        when (val outputIndex = decoder.dequeueOutputBuffer(info, TIMEOUT_US)) {
                            MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                            MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                sampleRate = decoder.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                channels = decoder.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            }
                            else -> if (outputIndex >= 0) {
                                val buffer = decoder.getOutputBuffer(outputIndex)
                                if (buffer != null && info.size > 0) {
                                    buffer.position(info.offset)
                                    buffer.limit(info.offset + info.size)
                                    writePcm16(
                                        buffer.slice().order(ByteOrder.LITTLE_ENDIAN),
                                        output,
                                        decoder.outputFormat,
                                        sampleRate.toLong() * channels * 2L * MAX_DURATION_SECONDS.toLong(),
                                    )
                                }
                                outputEnded = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                                decoder.releaseOutputBuffer(outputIndex, false)
                            }
                        }
                    }
                    output.fd.sync()
                }
            }
        } catch (error: CancellationException) {
            destination.delete()
            throw error
        } catch (error: SecurityException) {
            destination.delete()
            throw AudioAccessError.permissionRevoked(error)
        } catch (error: FileNotFoundException) {
            destination.delete()
            throw AudioAccessError.fileUnavailable(error)
        } catch (error: IllegalArgumentException) {
            destination.delete()
            throw error
        } catch (error: Exception) {
            destination.delete()
            throw IllegalArgumentException(
                "RevSic could not decode this audio. Try a standard WAV, MP3, FLAC, M4A or OGG file.", error,
            )
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
        require(destination.length() > 0L && sampleRate > 0 && channels > 0) {
            "The audio decoder returned no usable samples."
        }
        val decodedDuration = destination.length().toDouble() / (sampleRate.toLong() * channels * 2L)
        require(decodedDuration in 1.0..MAX_DURATION_SECONDS) {
            "Choose an audio track between 1 second and 15 minutes long."
        }
        return DecodedAudio(sampleRate, channels, decodedDuration)
    }

    private fun writePcm16(
        buffer: ByteBuffer,
        output: FileOutputStream,
        format: MediaFormat,
        maxOutputBytes: Long,
    ) {
        when (if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) format.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT) {
            AudioFormat.ENCODING_PCM_16BIT -> {
                val bytes = ByteArray(buffer.remaining())
                buffer.get(bytes)
                ensureCapacity(output, bytes.size, maxOutputBytes)
                output.write(bytes)
            }
            AudioFormat.ENCODING_PCM_FLOAT -> {
                val converted = ByteBuffer.allocate(buffer.remaining() / 2).order(ByteOrder.LITTLE_ENDIAN)
                while (buffer.remaining() >= Float.SIZE_BYTES) {
                    converted.putShort((buffer.float.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort())
                }
                ensureCapacity(output, converted.position(), maxOutputBytes)
                output.write(converted.array(), 0, converted.position())
            }
            AudioFormat.ENCODING_PCM_8BIT -> {
                val converted = ByteBuffer.allocate(buffer.remaining() * 2).order(ByteOrder.LITTLE_ENDIAN)
                while (buffer.hasRemaining()) {
                    converted.putShort((((buffer.get().toInt() and 0xff) - 128) shl 8).toShort())
                }
                ensureCapacity(output, converted.position(), maxOutputBytes)
                output.write(converted.array(), 0, converted.position())
            }
            else -> throw IllegalArgumentException("This device returned an unsupported decoded audio format.")
        }
    }

    private fun ensureCapacity(output: FileOutputStream, additionalBytes: Int, maximumBytes: Long) {
        require(output.channel.position() + additionalBytes <= maximumBytes) {
            "Decoded audio exceeds the 15-minute processing limit."
        }
    }

    companion object {
        private const val TIMEOUT_US = 10_000L
        private const val MAX_DURATION_SECONDS = 900.0
    }
}
