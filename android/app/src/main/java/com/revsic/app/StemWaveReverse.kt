package com.revsic.app

import java.io.File
import java.io.RandomAccessFile

/**
 * Creates a reversed copy of a PCM WAV without loading the complete stem into memory.
 * The WAV header and metadata chunks are retained; audio frames are reversed as whole frames.
 */
internal object StemWaveReverse {
    fun create(source: File): File {
        require(source.isFile && source.length() > 44L) { "Stem audio is not available for reverse playback." }
        val destination = File(source.parentFile, source.nameWithoutExtension + "-reverse.wav")
        if (destination.isFile && destination.length() == source.length() &&
            destination.lastModified() >= source.lastModified()
        ) return destination

        RandomAccessFile(source, "r").use { input ->
            val length = input.length()
            require(readAscii(input, 0, 4) == "RIFF" && readAscii(input, 8, 4) == "WAVE") {
                "Reverse playback currently supports PCM WAV stems."
            }
            var cursor = 12L
            var dataOffset = -1L
            var dataLength = -1L
            var blockAlign = 0
            while (cursor + 8L <= length) {
                input.seek(cursor)
                val chunkId = ByteArray(4).also(input::readFully).toString(Charsets.US_ASCII)
                val chunkSize = readUInt32(input)
                val chunkStart = cursor + 8L
                if (chunkId == "fmt " && chunkSize >= 16L) {
                    input.seek(chunkStart + 12L)
                    blockAlign = readUInt16(input)
                } else if (chunkId == "data") {
                    dataOffset = chunkStart
                    dataLength = chunkSize
                    break
                }
                cursor = chunkStart + chunkSize + (chunkSize and 1L)
            }
            require(dataOffset >= 0L && dataLength > 0L && blockAlign > 0 && dataLength % blockAlign == 0L) {
                "This WAV stem format cannot be reversed safely."
            }
            destination.parentFile?.mkdirs()
            RandomAccessFile(destination, "rw").use { output ->
                output.setLength(0L)
                val prefix = ByteArray(dataOffset.toInt())
                input.seek(0L)
                input.readFully(prefix)
                output.write(prefix)
                val trailingStart = dataOffset + dataLength
                var remaining = dataLength
                val maxFramesPerBlock = (1024 * 1024 / blockAlign).coerceAtLeast(1)
                while (remaining > 0L) {
                    val frames = minOf(maxFramesPerBlock.toLong(), remaining / blockAlign).toInt()
                    val bytesCount = frames * blockAlign
                    val blockStart = dataOffset + remaining - bytesCount
                    val block = ByteArray(bytesCount)
                    input.seek(blockStart)
                    input.readFully(block)
                    var left = 0
                    var right = bytesCount - blockAlign
                    val frame = ByteArray(blockAlign)
                    while (left < right) {
                        System.arraycopy(block, left, frame, 0, blockAlign)
                        System.arraycopy(block, right, block, left, blockAlign)
                        System.arraycopy(frame, 0, block, right, blockAlign)
                        left += blockAlign
                        right -= blockAlign
                    }
                    output.write(block)
                    remaining -= bytesCount
                }
                if (trailingStart < length) {
                    val trailing = ByteArray((length - trailingStart).toInt())
                    input.seek(trailingStart)
                    input.readFully(trailing)
                    output.write(trailing)
                }
                output.fd.sync()
            }
        }
        return destination
    }

    private fun readAscii(file: RandomAccessFile, offset: Long, size: Int): String {
        val bytes = ByteArray(size)
        file.seek(offset)
        file.readFully(bytes)
        return bytes.toString(Charsets.US_ASCII)
    }

    private fun readUInt16(file: RandomAccessFile): Int =
        file.readUnsignedByte() or (file.readUnsignedByte() shl 8)

    private fun readUInt32(file: RandomAccessFile): Long =
        (file.readUnsignedByte().toLong()) or
            (file.readUnsignedByte().toLong() shl 8) or
            (file.readUnsignedByte().toLong() shl 16) or
            (file.readUnsignedByte().toLong() shl 24)
}
