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
