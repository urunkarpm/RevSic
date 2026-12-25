package com.revsic.app.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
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
}
