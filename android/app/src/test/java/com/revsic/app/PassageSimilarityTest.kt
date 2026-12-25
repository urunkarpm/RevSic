package com.revsic.app

import com.revsic.app.data.EnergyWindow
import com.revsic.app.data.HarmonicFingerprintWindow
import com.revsic.app.data.SoundProfileWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PassageSimilarityTest {
    @Test
    fun findsReturnsWhenThreeConsecutiveWindowsAgreeAcrossSignals() {
        val harmonic = (0 until 10).map { index ->
            HarmonicFingerprintWindow(index * 5.0, index * 5.0 + 5.0, oneHot(0))
        }
        val sound = (0 until 10).map { index ->
            SoundProfileWindow(index * 5.0, index * 5.0 + 5.0, 0.4, 0.3, 0.2, 0.1, 0.08)
        }
        val energy = (0 until 10).map { index ->
            EnergyWindow(index * 5.0, index * 5.0 + 5.0, -10.0, -2.0)
        }

        val matches = findSimilarPassages(harmonic, sound, energy)

        assertTrue(matches.isNotEmpty())
        assertEquals(0.0, matches.first().firstStartSeconds, 0.0)
        assertEquals(15.0, matches.first().firstEndSeconds, 0.0)
        assertEquals(35.0, matches.first().secondStartSeconds, 0.0)
        assertEquals(50.0, matches.first().secondEndSeconds, 0.0)
        assertTrue(matches.first().similarity >= 0.90)
    }

    @Test
    fun rejectsAnIsolatedMatchingWindowWithoutASequenceReturn() {
        val harmonic = (0 until 10).map { index ->
            val pitchClass = when (index) {
                0, 1, 2, 6 -> 0
                7, 8 -> 2
                else -> 1
            }
            HarmonicFingerprintWindow(
                index * 5.0,
                index * 5.0 + 5.0,
                oneHot(pitchClass),
            )
        }
        val sound = (0 until 10).map { index ->
            SoundProfileWindow(
                index * 5.0,
                index * 5.0 + 5.0,
                0.4, 0.3, 0.2, 0.1, 0.08,
            )
        }

        assertTrue(findSimilarPassages(harmonic, sound, emptyList()).isEmpty())
    }

    @Test
    fun rejectsASequenceWhenTextureAndActivityDisagree() {
        val harmonic = (0 until 10).map { index ->
            HarmonicFingerprintWindow(index * 5.0, index * 5.0 + 5.0, oneHot(0))
        }
        val sound = (0 until 10).map { index ->
            if (index >= 6) {
                SoundProfileWindow(index * 5.0, index * 5.0 + 5.0, 0.0, 0.0, 0.0, 1.0, 0.9)
            } else {
                SoundProfileWindow(index * 5.0, index * 5.0 + 5.0, 1.0, 0.0, 0.0, 0.0, 0.0)
            }
        }

        assertTrue(findSimilarPassages(harmonic, sound, emptyList()).isEmpty())
    }


    @Test
    fun ignoresShortFinalWindowWhenBuildingPassageSequences() {
        val starts = listOf(0.0, 5.0, 10.0, 35.0, 40.0, 45.0)
        val harmonic = starts.mapIndexed { index, start ->
            val end = if (index == starts.lastIndex) 47.0 else start + 5.0
            HarmonicFingerprintWindow(start, end, oneHot(0))
        }
        val sound = starts.mapIndexed { index, start ->
            val end = if (index == starts.lastIndex) 47.0 else start + 5.0
            SoundProfileWindow(start, end, 0.4, 0.3, 0.2, 0.1, 0.08)
        }

        assertTrue(findSimilarPassages(harmonic, sound, emptyList()).isEmpty())
    }

    private fun oneHot(index: Int): List<Double> =
        List(12) { bin -> if (bin == index) 1.0 else 0.0 }
}
