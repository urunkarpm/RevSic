package com.revsic.app

import com.revsic.app.data.EnergyWindow
import com.revsic.app.data.HarmonicFingerprintWindow
import com.revsic.app.data.SoundProfileWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PassageSimilarityTest {
    @Test
    fun findsReturnsWhenHarmonyTextureRhythmAndEnergyAgree() {
        val harmonic = (0 until 7).map { index ->
            HarmonicFingerprintWindow(index * 5.0, index * 5.0 + 5.0, oneHot(0))
        }
        val sound = (0 until 7).map { index ->
            SoundProfileWindow(index * 5.0, index * 5.0 + 5.0, 0.4, 0.3, 0.2, 0.1, 0.08)
        }
        val energy = (0 until 7).map { index ->
            EnergyWindow(index * 5.0, index * 5.0 + 5.0, -10.0, -2.0)
        }

        val matches = findSimilarPassages(harmonic, sound, energy)

        assertTrue(matches.isNotEmpty())
        assertEquals(0.0, matches.first().first.startSeconds, 0.0)
        assertEquals(25.0, matches.first().second.startSeconds, 0.0)
        assertTrue(matches.first().similarity >= 0.90)
    }

    @Test
    fun rejectsHarmonicMatchWhenTextureAndActivityDisagree() {
        val harmonic = (0 until 6).map { index ->
            HarmonicFingerprintWindow(
                index * 5.0,
                index * 5.0 + 5.0,
                if (index == 0 || index == 5) oneHot(0) else oneHot(1),
            )
        }
        val sound = (0 until 6).map { index ->
            if (index == 5) {
                SoundProfileWindow(index * 5.0, index * 5.0 + 5.0, 0.0, 0.0, 0.0, 1.0, 0.9)
            } else {
                SoundProfileWindow(index * 5.0, index * 5.0 + 5.0, 1.0, 0.0, 0.0, 0.0, 0.0)
            }
        }
        val energy = emptyList<EnergyWindow>()

        assertTrue(findSimilarPassages(harmonic, sound, energy).isEmpty())
    }

    private fun oneHot(index: Int): List<Double> =
        List(12) { bin -> if (bin == index) 1.0 else 0.0 }
}
