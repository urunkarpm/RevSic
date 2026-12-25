package com.revsic.app.data

import android.app.Application
import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class LocalAudioAnalysisWorkerTest {
    @Test
    fun workManagerExecutesMissingInputFailureAndSuccessfulAnalysisPaths() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val runner = object : LocalAudioAnalysisRunner {
            override suspend fun analyzeNow(
                uri: Uri,
                jobId: String,
                filename: String,
                createdAt: String,
                onStage: suspend (String) -> Unit,
            ): AnalysisJob {
                onStage("Saving results")
                return AnalysisJob(
                    id = jobId,
                    filename = filename,
                    status = AnalysisJobStatus.COMPLETED,
                    stage = "completed",
                    result = null,
                    error = null,
                    createdAt = createdAt,
                    updatedAt = createdAt,
                )
            }
        }
        val factory = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ): ListenableWorker? =
                if (workerClassName == LocalAudioAnalysisWorker::class.java.name) {
                    TestableLocalAudioAnalysisWorker(appContext, workerParameters, runner)
                } else null
        }
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder()
                .setExecutor(SynchronousExecutor())
                .setWorkerFactory(factory)
                .setMinimumLoggingLevel(android.util.Log.ERROR)
                .build(),
        )

        val workManager = WorkManager.getInstance(context)
        val missingInputRequest = OneTimeWorkRequestBuilder<LocalAudioAnalysisWorker>().build()
        workManager.enqueue(missingInputRequest).result.get(10, TimeUnit.SECONDS)
        val missingInput = workManager.getWorkInfoById(missingInputRequest.id).get(10, TimeUnit.SECONDS)

        assertNotNull(missingInput)
        assertEquals(WorkInfo.State.FAILED, missingInput!!.state)
        assertTrue(
            missingInput.outputData.getString(LocalAudioAnalysisWorker.KEY_ERROR)
                ?.contains("selected audio file", ignoreCase = true) == true,
        )

        val successRequest = OneTimeWorkRequestBuilder<LocalAudioAnalysisWorker>()
            .setInputData(workDataOf(
                LocalAudioAnalysisWorker.KEY_URI to "content://test/audio",
                LocalAudioAnalysisWorker.KEY_FILENAME to "fixture.wav",
                LocalAudioAnalysisWorker.KEY_CREATED_AT to "2026-12-25T00:00:00Z",
            ))
            .build()
        workManager.enqueue(successRequest).result.get(10, TimeUnit.SECONDS)
        val completed = workManager.getWorkInfoById(successRequest.id).get(10, TimeUnit.SECONDS)

        assertNotNull(completed)
        assertEquals(WorkInfo.State.SUCCEEDED, completed!!.state)
        assertEquals(successRequest.id.toString(), completed.outputData.getString(LocalAudioAnalysisWorker.KEY_JOB_ID))
        assertTrue(completed.outputData.getBoolean(LocalAudioAnalysisWorker.KEY_RESULT_READY, false))

        // Exercise the real repository orchestration and JSON history persistence while
        // substituting only Android's codec boundary and the embedded Python runtime.
        val integrationId = "repository-integration-success"
        val repositoryDecoder = object : LocalAudioDecoderPort {
            override suspend fun decode(uri: Uri, destination: File): DecodedAudio {
                destination.writeBytes(byteArrayOf(1, 2, 3, 4))
                return DecodedAudio(sampleRateHz = 44_100, channels = 2, durationSeconds = 2.0)
            }
        }
        val fixtureJson = """
            {
              "filename":"fixture.wav",
              "audio":{"duration_seconds":2.0,"sample_rate_hz":44100,"channels":2},
              "tempo_bpm":120.0,
              "tempo_confidence":0.8,
              "beat_times_seconds":[0.0,0.5,1.0,1.5],
              "key_estimate":{"label":"C major","confidence":0.7},
              "spectral":{"centroid_mean_hz":1000.0},
              "loudness":{"rms_dbfs":-12.0},
              "energy_timeline":[{"start_seconds":0.0,"end_seconds":2.0,"level_dbfs":-12.0,"relative_db":0.0}]
            }
        """.trimIndent()
        val repositoryAnalyzer = LocalAudioAnalyzer { pcm, audio, filename ->
            assertTrue("PCM must exist before analysis", pcm.exists())
            assertEquals(4L, pcm.length())
            assertEquals(44_100, audio.sampleRateHz)
            fixtureJson.replace("fixture.wav", filename)
        }
        val repository = LocalAudioAnalysisRepository(
            context,
            mock(android.content.ContentResolver::class.java),
            repositoryDecoder,
            repositoryAnalyzer,
        )
        val stored = runBlocking {
            repository.analyzeNow(
                Uri.parse("content://revsic.test/fixture"),
                integrationId,
                "fixture.wav",
                "2026-12-25T00:00:00Z",
            ) {}
            repository.get(integrationId)
        }
        assertEquals(AnalysisJobStatus.COMPLETED, stored.status)
        val storedResult = requireNotNull(stored.result)
        assertEquals(120.0, storedResult.tempoBpm!!, 0.001)
        assertEquals(4, storedResult.beatCandidateCount)
        assertTrue("Completed analysis must be persisted in history", storedResult.energyTimeline.isNotEmpty())
        assertTrue("Temporary PCM must be deleted after success", !File(context.cacheDir, "revsic-$integrationId.pcm").exists())

        val failureId = "repository-integration-failure"
        val failingRepository = LocalAudioAnalysisRepository(
            context,
            mock(android.content.ContentResolver::class.java),
            repositoryDecoder,
            LocalAudioAnalyzer { _, _, _ -> throw IOException("simulated analysis failure") },
        )
        val failure = runCatching {
            runBlocking {
                failingRepository.analyzeNow(
                    Uri.parse("content://revsic.test/fixture"),
                    failureId,
                    "fixture.wav",
                    "2026-12-25T00:00:00Z",
                ) {}
            }
        }.exceptionOrNull()
        assertTrue(failure is IOException)
        assertTrue("Temporary PCM must be deleted after failure", !File(context.cacheDir, "revsic-$failureId.pcm").exists())

        val cancellationId = "repository-integration-cancelled"
        val cancellationRepository = LocalAudioAnalysisRepository(
            context,
            mock(android.content.ContentResolver::class.java),
            object : LocalAudioDecoderPort {
                override suspend fun decode(uri: Uri, destination: File): DecodedAudio {
                    destination.writeBytes(byteArrayOf(9, 8, 7, 6))
                    throw CancellationException("simulated cancellation")
                }
            },
            LocalAudioAnalyzer { _, _, _ -> error("Analyzer must not run after decoder cancellation") },
        )
        runBlocking {
            launch {
                cancellationRepository.analyzeNow(
                    Uri.parse("content://revsic.test/fixture"),
                    cancellationId,
                    "fixture.wav",
                    "2026-12-25T00:00:00Z",
                ) {}
            }.join()
        }
        assertTrue(
            "Temporary PCM must be deleted after cancellation",
            !File(context.cacheDir, "revsic-$cancellationId.pcm").exists(),
        )
    }

    private class TestableLocalAudioAnalysisWorker(
        appContext: Context,
        params: WorkerParameters,
        private val runner: LocalAudioAnalysisRunner,
    ) : LocalAudioAnalysisWorker(appContext, params) {
        override fun createAnalysisRunner(): LocalAudioAnalysisRunner = runner
    }
}
