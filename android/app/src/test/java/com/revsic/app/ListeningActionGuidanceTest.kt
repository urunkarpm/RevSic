package com.revsic.app

import org.junit.Assert.assertTrue
import org.junit.Test

class ListeningActionGuidanceTest {
    @Test
    fun providesSpecificLowRiskNextStepsForEveryInsightCategory() {
        val categories = listOf(
            "Dynamics", "Tonal balance", "Tonal movement",
            "Transient activity", "Spectral balance", "Pulse",
        )
        val guidance = categories.map(::listeningActionFor)
        assertTrue(guidance.all { it.length >= 80 })
        assertTrue(guidance.distinct().size == categories.size)
        assertTrue(guidance.any { it.contains("level-matched reference") })
        assertTrue(guidance.any { it.contains("half-time and double-time") })
    }

    @Test
    fun unknownCategoriesReceiveSafeInvestigativeGuidance() {
        val guidance = listeningActionFor("Future metric")
        assertTrue(guidance.contains("verify"))
        assertTrue(!guidance.contains("apply compression"))
    }
}
