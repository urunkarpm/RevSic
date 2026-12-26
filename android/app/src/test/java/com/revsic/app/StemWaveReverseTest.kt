package com.revsic.app

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Test

class StemWaveReverseTest {
    @Test
    fun reversesPcmFramesAndPreservesWaveHeader() {
        val directory = createTempDir(prefix = "revsic-reverse-test")
        try {
            val source = File(directory, "source.wav")
            val samples = shortArrayOf(100, 200, 300, 400)
            source.writeBytes(pcmWave(samples))
            val reversed = StemWaveReverse.create(source)

            RandomAccessFile(reversed, "r").use { file ->
                val header = ByteArray(44)
                file.readFully(header)
                assertArrayEquals("RIFF".toByteArray(), header.copyOfRange(0, 4))
                assertArrayEquals("WAVE".toByteArray(), header.copyOfRange(8, 12))
                val bytes = ByteArray(8)
                file.readFully(bytes)
                val actual = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                    .asShortBuffer().let { buffer -> ShortArray(buffer.remaining()).also(buffer::get) }
                assertArrayEquals(shortArrayOf(400, 300, 200, 100), actual)
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun pcmWave(samples: ShortArray): ByteArray {
        val dataSize = samples.size * 2
        val out = ByteArrayOutputStream()
        fun ascii(value: String) = out.write(value.toByteArray())
        fun u16(value: Int) {
            out.write(value and 0xff)
            out.write((value shr 8) and 0xff)
        }
        fun u32(value: Int) {
            u16(value and 0xffff)
            u16((value ushr 16) and 0xffff)
        }
        ascii("RIFF")
        u32(36 + dataSize)
        ascii("WAVEfmt ")
        u32(16)
        u16(1)
        u16(1)
        u32(8000)
        u32(16000)
        u16(2)
        u16(16)
        ascii("data")
        u32(dataSize)
        samples.forEach { u16(it.toInt() and 0xffff) }
        return out.toByteArray()
    }
}
