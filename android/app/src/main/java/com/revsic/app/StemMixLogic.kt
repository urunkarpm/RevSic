package com.revsic.app

/**
 * Mix gain rules shared by the UI and tests.
 * A muted stem stays muted even while solo mode is active.
 */
internal object StemMixLogic {
    fun effectiveGain(
        gain: Float,
        muted: Boolean,
        solo: Boolean,
        anySolo: Boolean,
    ): Float = when {
        muted -> 0f
        anySolo && !solo -> 0f
        else -> gain.coerceIn(0f, 1f)
    }
}
