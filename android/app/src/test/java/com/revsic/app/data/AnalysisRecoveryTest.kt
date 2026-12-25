package com.revsic.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AnalysisRecoveryTest {
    @Test
    fun prefersPreviouslyActiveJobWhenSeveralJobsAreInFlight() {
        val jobs = listOf(
            job("newer", AnalysisJobStatus.RUNNING),
            job("older", AnalysisJobStatus.QUEUED),
        )
        assertEquals("older", AnalysisRecovery.findResumable(jobs, "older")?.id)
    }

    @Test
    fun fallsBackToMostRecentInFlightJobWhenSavedIdIsMissing() {
        val jobs = listOf(
            job("finished", AnalysisJobStatus.COMPLETED),
            job("running", AnalysisJobStatus.RUNNING),
            job("queued", AnalysisJobStatus.QUEUED),
        )
        assertEquals("running", AnalysisRecovery.findResumable(jobs, null)?.id)
    }

    @Test
    fun doesNotReattachToTerminalJobs() {
        assertNull(AnalysisRecovery.findResumable(
            listOf(job("done", AnalysisJobStatus.COMPLETED), job("failed", AnalysisJobStatus.FAILED)),
            "done",
        ))
    }

    private fun job(id: String, status: AnalysisJobStatus) = AnalysisJob(
        id = id, filename = "$id.flac", status = status, stage = status.name,
        result = null, error = null, createdAt = "", updatedAt = "",
    )
}
