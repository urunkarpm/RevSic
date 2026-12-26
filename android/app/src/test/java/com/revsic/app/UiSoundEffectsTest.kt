package com.revsic.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UiSoundEffectsTest {
    @Test
    fun eachToneHasItsIntendedShortDuration() {
        assertEquals(17_199, UiSoundEffects.generatePcm(UiSound.SUCCESS).size)
        assertEquals(13_230, UiSoundEffects.generatePcm(UiSound.FAILURE).size)
        assertEquals(2_028, UiSoundEffects.generatePcm(UiSound.TAP).size)
    }

    @Test
    fun generatedSamplesStayWithinPcm16RangeAndFadeAtEdges() {
        UiSound.values().forEach { sound ->
            val samples = UiSoundEffects.generatePcm(sound)
            assertTrue(samples.any { it != 0.toShort() })
            assertTrue(samples.all { it.toInt() in Short.MIN_VALUE..Short.MAX_VALUE })
            assertTrue(kotlin.math.abs(samples.first().toInt()) <= 2)
            assertTrue(kotlin.math.abs(samples.last().toInt()) <= 5)
        }
    }

    @Test
    fun touchToneIsMuchShorterThanCompletionAndFailureTones() {
        val tap = UiSoundEffects.generatePcm(UiSound.TAP).size
        assertTrue(tap < UiSoundEffects.generatePcm(UiSound.FAILURE).size / 5)
        assertTrue(tap < UiSoundEffects.generatePcm(UiSound.SUCCESS).size / 5)
    }
}
