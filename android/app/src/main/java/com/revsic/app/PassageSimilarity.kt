package com.revsic.app

import com.revsic.app.data.EnergyWindow
import com.revsic.app.data.HarmonicFingerprintWindow
import com.revsic.app.data.SoundProfileWindow
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

internal data class PassageMatch(
    val first: HarmonicFingerprintWindow,
    val second: HarmonicFingerprintWindow,
    val similarity: Double,
)

private data class SignalScore(val value: Double, val weight: Double)

internal fun findSimilarPassages(
    harmonic: List<HarmonicFingerprintWindow>,
    sound: List<SoundProfileWindow>,
    energy: List<EnergyWindow>,
): List<PassageMatch> {
    if (harmonic.size < 6) return emptyList()
    val candidates = mutableListOf<PassageMatch>()

    for (leftIndex in harmonic.indices) {
        for (rightIndex in leftIndex + 1 until harmonic.size) {
            val left = harmonic[leftIndex]
            val right = harmonic[rightIndex]
            if (right.startSeconds - left.endSeconds < 20.0) continue

            val harmonicScore = cosineSimilarity(left.chroma, right.chroma)
            if (harmonicScore < 0.88) continue

            val leftSound = closestSoundWindow(sound, left)
            val rightSound = closestSoundWindow(sound, right)
            if (leftSound == null || rightSound == null) continue

            val scores = mutableListOf(
                SignalScore(harmonicScore, 0.45),
                SignalScore(
                    cosineSimilarity(
                        listOf(leftSound.bassShare, leftSound.bodyShare, leftSound.presenceShare, leftSound.airShare),
                        listOf(rightSound.bassShare, rightSound.bodyShare, rightSound.presenceShare, rightSound.airShare),
                    ),
                    0.30,
                ),
                SignalScore(1.0 - abs(leftSound.rhythmicActivity - rightSound.rhythmicActivity), 0.15),
            )

            val leftEnergy = closestEnergyWindow(energy, left)
            val rightEnergy = closestEnergyWindow(energy, right)
            if (leftEnergy != null && rightEnergy != null) {
                scores += SignalScore(exp(-abs(leftEnergy.relativeDb - rightEnergy.relativeDb) / 8.0), 0.10)
            }

            val totalWeight = scores.sumOf { it.weight }
            val combined = scores.sumOf { it.value * it.weight } / totalWeight
            if (combined >= 0.90) candidates += PassageMatch(left, right, combined)
        }
    }

    return candidates.sortedByDescending { it.similarity }
        .fold(mutableListOf<PassageMatch>()) { selected, candidate ->
            val overlaps = selected.any {
                abs(it.first.startSeconds - candidate.first.startSeconds) < 10.0 ||
                    abs(it.second.startSeconds - candidate.second.startSeconds) < 10.0 ||
                    abs(it.first.startSeconds - candidate.second.startSeconds) < 10.0 ||
                    abs(it.second.startSeconds - candidate.first.startSeconds) < 10.0
            }
            if (!overlaps && selected.size < 2) selected += candidate
            selected
        }
}

private fun closestSoundWindow(
    windows: List<SoundProfileWindow>,
    target: HarmonicFingerprintWindow,
): SoundProfileWindow? = windows.minByOrNull {
    abs(windowMidpoint(it.startSeconds, it.endSeconds) - windowMidpoint(target.startSeconds, target.endSeconds))
}?.takeIf {
    abs(windowMidpoint(it.startSeconds, it.endSeconds) - windowMidpoint(target.startSeconds, target.endSeconds)) <= 2.5
}

private fun closestEnergyWindow(
    windows: List<EnergyWindow>,
    target: HarmonicFingerprintWindow,
): EnergyWindow? = windows.minByOrNull {
    abs(windowMidpoint(it.startSeconds, it.endSeconds) - windowMidpoint(target.startSeconds, target.endSeconds))
}?.takeIf {
    abs(windowMidpoint(it.startSeconds, it.endSeconds) - windowMidpoint(target.startSeconds, target.endSeconds)) <= 2.5
}

private fun windowMidpoint(start: Double, end: Double): Double = (start + end) / 2.0

private fun cosineSimilarity(left: List<Double>, right: List<Double>): Double {
    if (left.isEmpty() || left.size != right.size) return 0.0
    val dot = left.zip(right).sumOf { (a, b) -> a * b }
    val leftNorm = sqrt(left.sumOf { it * it })
    val rightNorm = sqrt(right.sumOf { it * it })
    return if (leftNorm > 1e-9 && rightNorm > 1e-9) {
        (dot / (leftNorm * rightNorm)).coerceIn(0.0, 1.0)
    } else {
        0.0
    }
}
