package com.revsic.app.data

import android.app.Application
import android.content.Context
import android.net.Uri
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class LocalAudioAnalysisWorkerTest {
    @Test
    fun missingSourceUriFinishesAsActionableTerminalFailure() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder()
                .setExecutor(SynchronousExecutor())
                .setMinimumLoggingLevel(android.util.Log.ERROR)
                .build(),
        )

        val workManager = WorkManager.getInstance(context)
        val request = OneTimeWorkRequestBuilder<LocalAudioAnalysisWorker>().build()
        workManager.enqueue(request).result.get(10, TimeUnit.SECONDS)

        val completed = workManager.getWorkInfoById(request.id).get(10, TimeUnit.SECONDS)

        assertNotNull(completed)
        assertEquals(WorkInfo.State.FAILED, completed!!.state)
        assertTrue(
            completed.outputData.getString(LocalAudioAnalysisWorker.KEY_ERROR)
                ?.contains("selected audio file", ignoreCase = true) == true,
        )
    }

    @Test
    fun successfulRunnerCompletesWorkAndPublishesJobId() {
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
        val request = OneTimeWorkRequestBuilder<LocalAudioAnalysisWorker>()
            .setInputData(workDataOf(
                LocalAudioAnalysisWorker.KEY_URI to "content://test/audio",
                LocalAudioAnalysisWorker.KEY_FILENAME to "fixture.wav",
                LocalAudioAnalysisWorker.KEY_CREATED_AT to "2026-12-25T00:00:00Z",
            ))
            .build()
        workManager.enqueue(request).result.get(10, TimeUnit.SECONDS)

        val completed = workManager.getWorkInfoById(request.id).get(10, TimeUnit.SECONDS)

        assertNotNull(completed)
        assertEquals(WorkInfo.State.SUCCEEDED, completed!!.state)
        assertEquals(request.id.toString(), completed.outputData.getString(LocalAudioAnalysisWorker.KEY_JOB_ID))
        assertTrue(completed.outputData.getBoolean(LocalAudioAnalysisWorker.KEY_RESULT_READY, false))
    }

    private class TestableLocalAudioAnalysisWorker(
        appContext: Context,
        params: WorkerParameters,
        private val runner: LocalAudioAnalysisRunner,
    ) : LocalAudioAnalysisWorker(appContext, params) {
        override fun createAnalysisRunner(): LocalAudioAnalysisRunner = runner
    }
}
