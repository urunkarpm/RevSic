package com.revsic.app

import org.junit.Assert.assertEquals
import org.junit.Test

class StemPcmMathTest {
    @Test fun alignedImpulsesSumAtTheSameSample() {
        val first = ShortArray(8)
        val second = ShortArray(8)
        first[4] = 1_000
        second[4] = 2_000
        val output = ShortArray(8)

        StemPcmMath.mix(arrayOf(first, second), floatArrayOf(1f, 1f), output, frames = 4)

        assertEquals(0, output[2].toInt())
        assertEquals(3_000, output[4].toInt())
    }

    @Test fun zeroGainRemovesOnlyThatStem() {
        val first = ShortArray(8) { 1_000 }
        val second = ShortArray(8) { 2_000 }
        val output = ShortArray(8)

        StemPcmMath.mix(arrayOf(first, second), floatArrayOf(0f, 1f), output, frames = 4)

        assertEquals(2_000, output[0].toInt())
    }

    @Test fun gainScalesSignal() {
        val input = ShortArray(8) { 10_000 }
        val output = ShortArray(8)
        StemPcmMath.mix(arrayOf(input), floatArrayOf(0.25f), output, frames = 4)
        assertEquals(2_500, output[0].toInt())
    }

    @Test fun sumClipsAtPcm16Limits() {
        val loud = ShortArray(8) { 30_000 }
        val output = ShortArray(8)
        StemPcmMath.mix(arrayOf(loud, loud), floatArrayOf(1f, 1f), output, frames = 4)
        assertEquals(Short.MAX_VALUE.toInt(), output[0].toInt())
    }
}
