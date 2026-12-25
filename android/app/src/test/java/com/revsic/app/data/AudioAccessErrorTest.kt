package com.revsic.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioAccessErrorTest {
    @Test
    fun revokedUriPermissionBecomesActionableNonRetryableError() {
        val error = AudioAccessError.permissionRevoked(SecurityException("provider grant revoked"))

        assertTrue(error.message.orEmpty().contains("Select the file again"))
        assertFalse(AnalysisRetryPolicy.shouldRetry(error, 0))
    }
}
