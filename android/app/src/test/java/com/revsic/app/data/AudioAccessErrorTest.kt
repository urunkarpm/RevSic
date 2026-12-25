package com.revsic.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException

class AudioAccessErrorTest {
    @Test
    fun revokedUriPermissionBecomesActionableNonRetryableError() {
        val error = AudioAccessError.permissionRevoked(SecurityException("provider grant revoked"))

        assertTrue(error.message.orEmpty().contains("Select the file again"))
        assertFalse(AnalysisRetryPolicy.shouldRetry(error, 0))
    }

    @Test
    fun providerQueryPermissionRevocationBecomesActionableNonRetryableError() {
        val error = runCatching {
            AudioAccessError.fromProviderQuery<String> { throw SecurityException("provider grant revoked") }
        }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message.orEmpty().contains("Select the file again"))
        assertFalse(AnalysisRetryPolicy.shouldRetry(requireNotNull(error), 0))
    }

    @Test
    fun providerQueryMissingDocumentBecomesActionableNonRetryableError() {
        val error = runCatching {
            AudioAccessError.fromProviderQuery<String> { throw FileNotFoundException("document removed") }
        }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message.orEmpty().contains("Select it again"))
        assertFalse(AnalysisRetryPolicy.shouldRetry(requireNotNull(error), 0))
    }

    @Test
    fun missingProviderDocumentBecomesActionableNonRetryableError() {
        val error = AudioAccessError.fileUnavailable(FileNotFoundException("document removed"))

        assertTrue(error.message.orEmpty().contains("Select it again"))
        assertFalse(AnalysisRetryPolicy.shouldRetry(error, 0))
    }
}
