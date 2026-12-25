package com.revsic.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

class AnalysisRetryPolicyTest {
    @Test
    fun retriesTransientIoFailuresBeforeAttemptLimit() {
        assertTrue(AnalysisRetryPolicy.shouldRetry(IOException("temporary read"), 0))
        assertTrue(AnalysisRetryPolicy.shouldRetry(SocketTimeoutException("timeout"), 2))
    }

    @Test
    fun stopsRetryingAtAttemptLimit() {
        assertFalse(AnalysisRetryPolicy.shouldRetry(IOException("still failing"), 3))
    }

    @Test
    fun doesNotRetryPermanentInputOrPermissionFailures() {
        assertFalse(AnalysisRetryPolicy.shouldRetry(IllegalArgumentException("unsupported format"), 0))
        assertFalse(AnalysisRetryPolicy.shouldRetry(SecurityException("permission revoked"), 0))
    }

    @Test
    fun doesNotRetryUnclassifiedProgrammingFailures() {
        assertFalse(AnalysisRetryPolicy.shouldRetry(IllegalStateException("invalid state"), 0))
    }
}
