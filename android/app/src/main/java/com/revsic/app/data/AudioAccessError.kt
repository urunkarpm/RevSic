package com.revsic.app.data

import java.io.FileNotFoundException

/**
 * Converts a lost document-provider grant into a permanent, user-actionable
 * input error. Retrying the same URI cannot restore a revoked grant.
 */
internal object AudioAccessError {
    fun <T> fromProviderQuery(block: () -> T): T = try {
        block()
    } catch (error: SecurityException) {
        throw permissionRevoked(error)
    } catch (error: FileNotFoundException) {
        throw fileUnavailable(error)
    }

    fun permissionRevoked(cause: SecurityException): IllegalArgumentException =
        IllegalArgumentException(
            "RevSic no longer has permission to read this audio file. Select the file again to continue.",
            cause,
        )

    fun fileUnavailable(cause: FileNotFoundException): IllegalArgumentException =
        IllegalArgumentException(
            "This audio file is no longer available. Select it again to continue.",
            cause,
        )
}
