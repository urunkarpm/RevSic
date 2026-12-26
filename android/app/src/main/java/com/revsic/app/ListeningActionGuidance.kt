package com.revsic.app

/**
 * Converts a measured listening clue into a practical, low-risk next action.
 * Guidance is deliberately investigative: it does not prescribe processing
 * without the user first verifying the audible issue.
 */
internal fun listeningActionFor(category: String): String = when (category) {
    "Dynamics" -> "Replay the marked passage and compare its level with the section before it. If you are mixing, check whether automation or a transition is creating the change before reaching for compression."
    "Tonal balance" -> "Compare the low end against a level-matched reference. Check the kick and bass together, then listen quietly and in mono before making an EQ move."
    "Tonal movement" -> "A/B the opening and closing passages at matched playback level. Listen for a change in low-end weight, then check whether the bass still translates on small speakers."
    "Transient activity" -> "Listen for the moments that create the sharper level changes. If the groove feels uneven, inspect attack and timing before changing overall loudness."
    "Spectral balance" -> "Compare the same passage on headphones and speakers at a comfortable level. If it feels too bright or dull on both, inspect the relevant frequency range rather than boosting broadly."
    "Pulse" -> "Tap along at the estimated tempo, then try half-time and double-time. Choose the grid that follows the main accents, not just every kick or snare."
    else -> "Replay the marked passage and write down one audible change you can verify before adjusting the mix."
}
