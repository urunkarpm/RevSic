package com.revsic.app.data

import java.io.IOException
import java.net.SocketTimeoutException

/**
 * Retry only failures that can plausibly recover without user intervention.
 * WorkManager's runAttemptCount starts at zero for the first execution.
 */
internal object AnalysisRetryPolicy {
    const val MAX_ATTEMPTS = 4

    fun shouldRetry(error: Throwable, runAttemptCount: Int): Boolean {
        if (runAttemptCount >= MAX_ATTEMPTS - 1) return false
        if (error is SecurityException || error is IllegalArgumentException) return false
        return error is IOException || error is SocketTimeoutException
    }
}
