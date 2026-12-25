package com.revsic.app

import com.revsic.app.data.EnergyWindow
import com.revsic.app.data.SoundProfileWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackNarrativeTest {
    @Test
    fun describesOverallShapeAndGroupsAContinuousEnergyPullback() {
        val energy = (0 until 8).map { index ->
            val relative = if (index >= 6) -5.0 - (index - 6) else 0.0
            EnergyWindow(index * 5.0, index * 5.0 + 5.0, -8.0 + relative, relative)
        }

        val narrative = buildTrackNarrative(energy, emptyList(), 40.0)

        assertTrue(narrative.overview.contains("pulls back near the end"))
        val pullback = narrative.moments.single { it.title == "A quieter stretch" }
        assertEquals(30.0, pullback.startSeconds, 0.0)
        assertEquals(40.0, pullback.endSeconds, 0.0)
    }

    @Test
    fun groupsConsecutiveTextureChangesIntoOneListenerFriendlyMoment() {
        val sound = (0 until 8).map { index ->
            val body = if (index in 4..5) 0.32 else 0.20
            val bass = if (index in 4..5) 0.28 else 0.40
            SoundProfileWindow(
                startSeconds = index * 5.0,
                endSeconds = index * 5.0 + 5.0,
                bassShare = bass,
                bodyShare = body,
                presenceShare = 0.25,
                airShare = 0.15,
                rhythmicActivity = 0.08,
            )
        }

        val narrative = buildTrackNarrative(emptyList(), sound, 40.0)
        val bodyMoment = narrative.moments.single { it.title == "More midrange body" }

        assertEquals(20.0, bodyMoment.startSeconds, 0.0)
        assertEquals(30.0, bodyMoment.endSeconds, 0.0)
        assertTrue(bodyMoment.explanation.contains("middle-frequency range"))
    }

    @Test
    fun ignoresVeryShortFinalWindowThatCouldFakeAnOutroDrop() {
        val energy = (0 until 6).map { index ->
            EnergyWindow(index * 5.0, index * 5.0 + 5.0, -8.0, 0.0)
        } + EnergyWindow(30.0, 31.42, -49.0, -41.0)

        val narrative = buildTrackNarrative(energy, emptyList(), 31.42)

        assertTrue(narrative.overview.contains("fairly consistent"))
        assertTrue(narrative.moments.isEmpty())
    }

    @Test
    fun reportsInsufficientDataWithoutInventingAStory() {
        val narrative = buildTrackNarrative(emptyList(), emptyList(), 0.0)

        assertEquals(
            "There isn't enough timeline data to describe this track's overall shape yet.",
            narrative.overview,
        )
        assertTrue(narrative.moments.isEmpty())
    }
}
