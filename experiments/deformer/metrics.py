"""Small, dependency-light diagnostics for DeFormer separation outputs."""
from __future__ import annotations

import math
from typing import Mapping

import numpy as np


def measure_outputs(mixture: np.ndarray, stems: Mapping[str, np.ndarray], sample_rate: int) -> dict:
    """Return alignment, peak, residual and output diagnostics.

    Arrays must be channels-first mono/stereo float audio at the same sample rate.
    Residual is descriptive only; DeFormer is not required to produce additive stems.
    """
    mix = np.asarray(mixture, dtype=np.float32)
    if mix.ndim != 2 or mix.shape[0] not in (1, 2) or mix.shape[1] == 0:
        raise ValueError("mixture must be non-empty channels-first mono or stereo audio")
    if sample_rate <= 0:
        raise ValueError("sample_rate must be positive")
    if not stems:
        raise ValueError("at least one separated stem is required")
    if not np.isfinite(mix).all():
        raise ValueError("mixture contains NaN or infinite samples")

    peaks: dict[str, float] = {}
    summed = np.zeros_like(mix, dtype=np.float64)
    for name, signal in stems.items():
        audio = np.asarray(signal, dtype=np.float32)
        if audio.shape != mix.shape:
            raise ValueError(f"{name} is not aligned with the input: {audio.shape} != {mix.shape}")
        if not np.isfinite(audio).all():
            raise ValueError(f"{name} contains NaN or infinite samples")
        peaks[name] = float(np.max(np.abs(audio)))
        summed += audio.astype(np.float64)

    mix64 = mix.astype(np.float64)
    residual = float(np.linalg.norm(mix64 - summed) / max(float(np.linalg.norm(mix64)), 1e-12))
    return {
        "sample_rate_hz": int(sample_rate),
        "duration_seconds": round(mix.shape[1] / sample_rate, 6),
        "channels": int(mix.shape[0]),
        "stem_count": len(stems),
        "stem_names": list(stems),
        "stem_peak_linear": peaks,
        "stem_peaks_over_unity": [name for name, peak in peaks.items() if peak > 1.0],
        "mixture_reconstruction_residual_ratio": residual if math.isfinite(residual) else None,
    }
