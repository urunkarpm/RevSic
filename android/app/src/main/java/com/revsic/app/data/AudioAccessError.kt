package com.revsic.app.data

/**
 * Converts a lost document-provider grant into a permanent, user-actionable
 * input error. Retrying the same URI cannot restore a revoked grant.
 */
internal object AudioAccessError {
    fun permissionRevoked(cause: SecurityException): IllegalArgumentException =
        IllegalArgumentException(
            "RevSic no longer has permission to read this audio file. Select the file again to continue.",
            cause,
        )
}
