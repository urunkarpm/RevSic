"""Genre-agnostic, time-local features derived from the RMS envelope."""
from __future__ import annotations

import math
from collections.abc import Sequence

ENVELOPE_HZ = 100
DEFAULT_WINDOW_SECONDS = 5


def build_energy_timeline(
    rms_envelope: Sequence[float],
    *,
    window_seconds: int = DEFAULT_WINDOW_SECONDS,
) -> list[dict[str, float]]:
    """Summarise short-time RMS energy without assigning genre or instrument labels.

    Each point describes one non-overlapping window. level_dbfs is the
    absolute RMS level; relative_db is relative to the loudest window.
    A final partial window is retained.
    """
    if window_seconds <= 0:
        raise ValueError("window_seconds must be positive.")
    if any(not math.isfinite(value) or value < 0.0 for value in rms_envelope):
        raise ValueError("RMS envelope values must be finite and non-negative.")
    if not rms_envelope:
        return []

    frames_per_window = window_seconds * ENVELOPE_HZ
    windows: list[tuple[int, int, float]] = []
    for offset in range(0, len(rms_envelope), frames_per_window):
        values = rms_envelope[offset:offset + frames_per_window]
        mean_square = sum(value * value for value in values) / len(values)
        rms = math.sqrt(mean_square)
        start = offset / ENVELOPE_HZ
        end = (offset + len(values)) / ENVELOPE_HZ
        windows.append((round(start * 1000), round(end * 1000), rms))

    peak = max(item[2] for item in windows)
    timeline = []
    for start_ms, end_ms, rms in windows:
        level_dbfs = 20.0 * math.log10(max(rms, 1e-9))
        relative_db = 20.0 * math.log10(max(rms, 1e-9) / max(peak, 1e-9))
        timeline.append({
            "start_seconds": round(start_ms / 1000.0, 3),
            "end_seconds": round(end_ms / 1000.0, 3),
            "level_dbfs": round(level_dbfs, 2),
            "relative_db": round(relative_db, 2),
        })
    return timeline



def estimate_tempo_candidates(
    rms_envelope: Sequence[float],
    *,
    envelope_hz: int = ENVELOPE_HZ,
    min_bpm: int = 60,
    max_bpm: int = 200,
    max_candidates: int = 3,
) -> dict[str, object]:
    """Estimate tempo hypotheses from positive RMS changes.

    Candidate scores are normalized autocorrelation values, not calibrated
    probabilities. Half/double-time interpretations may remain ambiguous.
    """
    if envelope_hz <= 0 or min_bpm <= 0 or max_bpm <= min_bpm:
        raise ValueError("Invalid tempo-analysis bounds.")
    if max_candidates <= 0:
        raise ValueError("max_candidates must be positive.")
    if any(not math.isfinite(value) or value < 0.0 for value in rms_envelope):
        raise ValueError("RMS envelope values must be finite and non-negative.")
    if len(rms_envelope) < envelope_hz * 3:
        return {"tempo_bpm": None, "confidence": 0.0, "candidates": [], "beat_times_seconds": []}

    onset = [max(0.0, rms_envelope[i] - rms_envelope[i - 1]) for i in range(1, len(rms_envelope))]
    mean = sum(onset) / len(onset)
    onset = [value - mean for value in onset]
    minimum_lag = max(1, round(envelope_hz * 60 / max_bpm))
    maximum_lag = min(len(onset) - 2, round(envelope_hz * 60 / min_bpm))
    if maximum_lag < minimum_lag:
        return {"tempo_bpm": None, "confidence": 0.0, "candidates": [], "beat_times_seconds": []}

    scores = []
    for lag in range(minimum_lag, maximum_lag + 1):
        left, right = onset[:-lag], onset[lag:]
        numerator = sum(a * b for a, b in zip(left, right))
        denominator = math.sqrt(sum(v * v for v in left) * sum(v * v for v in right))
        score = numerator / denominator if denominator > 1e-12 else 0.0
        scores.append((score, lag))

    peaks = []
    for index, (score, _) in enumerate(scores):
        before = scores[index - 1][0] if index else float("-inf")
        after = scores[index + 1][0] if index + 1 < len(scores) else float("-inf")
        if score > 0.0 and score >= before and score >= after:
            peaks.append((score, scores[index][1]))
    peaks.sort(reverse=True)
    if not peaks:
        return {"tempo_bpm": None, "confidence": 0.0, "candidates": [], "beat_times_seconds": []}

    selected = peaks[:max_candidates]
    candidates = [{"bpm": round(60.0 * envelope_hz / lag, 2), "score": round(score, 4)}
                  for score, lag in selected]
    best_score, best_lag = selected[0]
    # A strong octave-related peak can represent the same groove at half or
    # double time even when one interpretation scores noticeably higher.
    # Treat scores within 25% of the strongest peak as competing hypotheses;
    # this is deliberately conservative and is not a probability threshold.
    octave_ambiguous = any(
        score >= best_score * 0.75 and
        abs(max(lag, best_lag) / min(lag, best_lag) - 2.0) <= 0.04
        for score, lag in selected[1:]
    )
    if best_score < 0.1 or octave_ambiguous:
        return {"tempo_bpm": None, "confidence": round(best_score, 4),
                "candidates": candidates, "beat_times_seconds": []}

    phase_scores = [sum(onset[phase::best_lag]) for phase in range(min(best_lag, len(onset)))]
    phase = max(range(len(phase_scores)), key=phase_scores.__getitem__)
    beats = []
    cursor = phase
    while cursor < len(rms_envelope) and len(beats) < 1000:
        beats.append(round(cursor / envelope_hz, 3))
        cursor += best_lag
    return {"tempo_bpm": round(60.0 * envelope_hz / best_lag, 2),
            "confidence": round(best_score, 4), "candidates": candidates,
            "beat_times_seconds": beats}
