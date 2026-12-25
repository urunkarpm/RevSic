package com.revsic.app

import android.net.Uri
import com.revsic.app.data.AnalysisResult
import com.revsic.app.data.AudioAnalysisDataSource
import com.revsic.app.data.AudioMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
    fun successfulAnalysisPublishesResult() = runTest(dispatcher) {
        val expected = sampleResult()
        val viewModel = AnalysisViewModel(object : AudioAnalysisDataSource {
            override suspend fun analyze(uri: Uri) = expected
        })

        viewModel.analyze(mock(Uri::class.java))
        advanceUntilIdle()

        assertEquals(AnalysisUiState.Success(expected), viewModel.uiState.value)
    }

    @Test
    fun repositoryFailureBecomesActionableFailureState() = runTest(dispatcher) {
        val viewModel = AnalysisViewModel(object : AudioAnalysisDataSource {
            override suspend fun analyze(uri: Uri): AnalysisResult {
                throw IllegalStateException("Network unavailable")
            }
        })

        viewModel.analyze(mock(Uri::class.java))
        advanceUntilIdle()

        assertEquals(
            AnalysisUiState.Failure("Network unavailable"),
            viewModel.uiState.value,
        )
    }

    @Test
    fun cancellationReturnsUiToIdle() = runTest(dispatcher) {
        val viewModel = AnalysisViewModel(object : AudioAnalysisDataSource {
            override suspend fun analyze(uri: Uri): AnalysisResult {
                awaitCancellation()
            }
        })

        viewModel.analyze(mock(Uri::class.java))
        advanceUntilIdle()
        assertEquals(AnalysisUiState.Uploading, viewModel.uiState.value)

        viewModel.cancelAnalysis()
        advanceUntilIdle()

        assertEquals(AnalysisUiState.Idle, viewModel.uiState.value)
    }

    @Test
    fun duplicateAnalysisRequestsAreIgnoredWhileBusy() = runTest(dispatcher) {
        var invocationCount = 0
        val viewModel = AnalysisViewModel(object : AudioAnalysisDataSource {
            override suspend fun analyze(uri: Uri): AnalysisResult {
                invocationCount += 1
                awaitCancellation()
            }
        })

        val uri = mock(Uri::class.java)
        viewModel.analyze(uri)
        advanceUntilIdle()
        viewModel.analyze(uri)
        advanceUntilIdle()

        assertEquals(1, invocationCount)
        assertTrue(viewModel.uiState.value == AnalysisUiState.Uploading)
        viewModel.cancelAnalysis()
        advanceUntilIdle()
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
    )
}
