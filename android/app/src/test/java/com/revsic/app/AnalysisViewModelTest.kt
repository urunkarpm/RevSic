package com.revsic.app

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import com.revsic.app.data.AnalysisJob
import com.revsic.app.data.AnalysisJobStatus
import com.revsic.app.data.AnalysisApiException
import com.revsic.app.data.AnalysisResult
import com.revsic.app.data.AudioAnalysisDataSource
import com.revsic.app.data.AudioMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.mock

@OptIn(ExperimentalCoroutinesApi::class)
class AnalysisViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun acceptedJobIsPolledUntilResultIsAvailable() = runTest(dispatcher) {
        val completed = sampleJob(AnalysisJobStatus.COMPLETED, sampleResult())
        val repository = FakeRepository(
            jobResponses = ArrayDeque(
                listOf(sampleJob(AnalysisJobStatus.QUEUED), completed),
            ),
        )
        val savedState = SavedStateHandle()
        val viewModel = AnalysisViewModel(repository, savedState)

        viewModel.analyze(mock(Uri::class.java))
        runCurrent()

        assertEquals(AnalysisJobStatus.QUEUED, viewModel.uiState.value.activeJob?.status)
        assertEquals("job-1", repository.submittedJobId)

        advanceTimeBy(1_500)
        runCurrent()

        assertEquals(AnalysisJobStatus.COMPLETED, viewModel.uiState.value.activeJob?.status)
        assertEquals(sampleResult(), viewModel.uiState.value.activeJob?.result)
        assertNull(savedState.get<String>("active_analysis_job_id"))
    }

    @Test
    fun restoredJobIdResumesPollingAfterViewModelRecreation() = runTest(dispatcher) {
        val repository = FakeRepository(
            jobResponses = ArrayDeque(listOf(sampleJob(AnalysisJobStatus.COMPLETED, sampleResult()))),
        )
        val savedState = SavedStateHandle(mapOf("active_analysis_job_id" to "job-1"))
        val viewModel = AnalysisViewModel(repository, savedState)

        runCurrent()

        assertEquals(AnalysisJobStatus.COMPLETED, viewModel.uiState.value.activeJob?.status)
        assertNull(savedState.get<String>("active_analysis_job_id"))
    }

    @Test
    fun refreshHistoryClearsStaleSavedIdAndRestoresTerminalResult() = runTest(dispatcher) {
        val running = sampleJob(AnalysisJobStatus.RUNNING)
        val completed = sampleJob(AnalysisJobStatus.COMPLETED, sampleResult())
        val repository = FakeRepository(
            jobResponses = ArrayDeque(listOf(running)),
            initialHistory = listOf(running),
        )
        val savedState = SavedStateHandle()
        val viewModel = AnalysisViewModel(repository, savedState)
        viewModel.openAnalysis(running)
        runCurrent()
        assertEquals("job-1", savedState.get<String>("active_analysis_job_id"))

        repository.history = listOf(completed)
        viewModel.refreshHistory()
        runCurrent()

        assertEquals(AnalysisJobStatus.COMPLETED, viewModel.uiState.value.activeJob?.status)
        assertEquals(sampleResult(), viewModel.uiState.value.activeJob?.result)
        assertNull(savedState.get<String>("active_analysis_job_id"))
    }

    @Test
    fun refreshHistoryClearsActiveJobWhenSavedJobIsNoLongerRetained() = runTest(dispatcher) {
        val running = sampleJob(AnalysisJobStatus.RUNNING)
        val repository = FakeRepository(
            jobResponses = ArrayDeque(listOf(running)),
            initialHistory = listOf(running),
        )
        val savedState = SavedStateHandle()
        val viewModel = AnalysisViewModel(repository, savedState)
        viewModel.openAnalysis(running)
        runCurrent()
        assertEquals("job-1", savedState.get<String>("active_analysis_job_id"))

        repository.history = emptyList()
        viewModel.refreshHistory()
        runCurrent()

        assertNull(viewModel.uiState.value.activeJob)
        assertNull(savedState.get<String>("active_analysis_job_id"))
    }

    @Test
    fun cancelRequestStopsPollingWhenServerConfirmsCancellation() = runTest(dispatcher) {
        val repository = FakeRepository(
            jobResponses = ArrayDeque(listOf(sampleJob(AnalysisJobStatus.RUNNING))),
            cancelResponse = sampleJob(AnalysisJobStatus.CANCELLED),
        )
        val savedState = SavedStateHandle()
        val viewModel = AnalysisViewModel(repository, savedState)
        viewModel.openAnalysis(sampleJob(AnalysisJobStatus.RUNNING))
        runCurrent()

        viewModel.cancelAnalysis()
        runCurrent()

        assertEquals(AnalysisJobStatus.CANCELLED, viewModel.uiState.value.activeJob?.status)
        assertNull(savedState.get<String>("active_analysis_job_id"))
    }

    @Test
    fun rateLimitKeepsSavedJobAndRetriesInsteadOfDiscardingIt() = runTest(dispatcher) {
        val repository = FakeRepository(
            jobResponses = ArrayDeque(listOf(sampleJob(AnalysisJobStatus.COMPLETED, sampleResult()))),
            getErrors = ArrayDeque(listOf(AnalysisApiException(429, "Rate limited"))),
        )
        val savedState = SavedStateHandle()
        val viewModel = AnalysisViewModel(repository, savedState)
        viewModel.openAnalysis(sampleJob(AnalysisJobStatus.RUNNING))
        runCurrent()

        assertEquals("job-1", savedState.get<String>("active_analysis_job_id"))
        assertEquals(AnalysisJobStatus.RUNNING, viewModel.uiState.value.activeJob?.status)

        advanceTimeBy(3_000)
        runCurrent()

        assertEquals(AnalysisJobStatus.COMPLETED, viewModel.uiState.value.activeJob?.status)
        assertNull(savedState.get<String>("active_analysis_job_id"))
    }

    @Test
    fun duplicateSubmissionsAreIgnoredWhileUploadIsInProgress() = runTest(dispatcher) {
        val repository = FakeRepository(
            jobResponses = ArrayDeque(listOf(sampleJob(AnalysisJobStatus.COMPLETED, sampleResult()))),
            submitDelayMs = 2_000,
        )
        val viewModel = AnalysisViewModel(repository, SavedStateHandle())
        val uri = mock(Uri::class.java)

        viewModel.analyze(uri)
        runCurrent()
        viewModel.analyze(uri)
        runCurrent()
        advanceTimeBy(2_000)
        runCurrent()

        assertEquals(1, repository.submitCount)
        assertEquals(AnalysisJobStatus.COMPLETED, viewModel.uiState.value.activeJob?.status)
    }

    private inner class FakeRepository(
        private val jobResponses: ArrayDeque<AnalysisJob> = ArrayDeque(),
        private val cancelResponse: AnalysisJob = sampleJob(AnalysisJobStatus.CANCELLED),
        private val submitDelayMs: Long = 0,
        private val getErrors: ArrayDeque<Exception> = ArrayDeque(),
        initialHistory: List<AnalysisJob> = emptyList(),
    ) : AudioAnalysisDataSource {
        var submitCount = 0
        var submittedJobId: String? = null
        var history: List<AnalysisJob>? = initialHistory.takeIf { it.isNotEmpty() }
        private var lastJob = sampleJob(AnalysisJobStatus.QUEUED)

        override suspend fun submit(uri: Uri): AnalysisJob {
            submitCount += 1
            if (submitDelayMs > 0) delay(submitDelayMs)
            lastJob = sampleJob(AnalysisJobStatus.QUEUED)
            submittedJobId = lastJob.id
            return lastJob
        }

        override suspend fun get(jobId: String): AnalysisJob {
            if (getErrors.isNotEmpty()) throw getErrors.removeFirst()
            lastJob = if (jobResponses.isEmpty()) lastJob else jobResponses.removeFirst()
            return lastJob
        }

        override suspend fun list(): List<AnalysisJob> = history ?: listOf(lastJob)

        override suspend fun cancel(jobId: String): AnalysisJob {
            lastJob = cancelResponse
            return lastJob
        }

        override suspend fun delete(jobId: String) = Unit
    }

    private fun sampleResult() = AnalysisResult(
        filename = "sample.flac",
        audio = AudioMetadata(durationSeconds = 42.0, sampleRateHz = 44100, channels = 2),
        tempoBpm = 128.0,
        beatCandidateCount = 4,
        estimatedKey = "F minor",
        estimatedKeyConfidence = 0.72,
        spectralCentroidMeanHz = 2200.0,
        rmsDbfs = -12.0,
        energyTimeline = emptyList(),
    )

    private fun sampleJob(
        status: AnalysisJobStatus,
        result: AnalysisResult? = null,
    ) = AnalysisJob(
        id = "job-1",
        filename = "sample.flac",
        status = status,
        stage = status.name.lowercase(),
        result = result,
        error = null,
        createdAt = "2026-12-25T00:00:00Z",
        updatedAt = "2026-12-25T00:00:00Z",
    )
}
