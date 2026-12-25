package com.revsic.app

import com.revsic.app.data.AnalysisJobStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class AnalysisProgressCardTest {
    @Test
    fun queuedJobsDoNotPretendToHaveStartedAStage() {
        assertEquals(-1, analysisStageIndex("queued", AnalysisJobStatus.QUEUED))
    }

    @Test
    fun queuedJobsIgnoreAStaleStageFromAnEarlierAttempt() {
        assertEquals(-1, analysisStageIndex("Saving results", AnalysisJobStatus.QUEUED))
    }

    @Test
    fun decodeAndPrepareShareTheFirstMilestone() {
        assertEquals(0, analysisStageIndex("Preparing audio", AnalysisJobStatus.RUNNING))
        assertEquals(0, analysisStageIndex("Decoding audio", AnalysisJobStatus.RUNNING))
    }

    @Test
    fun signalAnalysisAndSavingAdvanceTheMilestones() {
        assertEquals(1, analysisStageIndex("Analysing signal", AnalysisJobStatus.RUNNING))
        assertEquals(2, analysisStageIndex("Saving results", AnalysisJobStatus.RUNNING))
    }

    @Test
    fun completedStatusSettlesAllMilestonesEvenIfStageTextIsStale() {
        assertEquals(3, analysisStageIndex("Saving results", AnalysisJobStatus.COMPLETED))
    }

    @Test
    fun unknownStagesDoNotInventProgress() {
        assertEquals(-1, analysisStageIndex("Waiting for system resources", AnalysisJobStatus.RUNNING))
    }
}
