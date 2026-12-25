from __future__ import annotations

from io import BytesIO
from pathlib import Path

import librosa
import numpy as np

MAX_AUDIO_DURATION_SECONDS = 15 * 60

PITCH_NAMES = ("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B")
MAJOR_PROFILE = np.array([6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88])
MINOR_PROFILE = np.array([6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17])


def _estimate_key(chroma: np.ndarray) -> dict:
    profile = np.asarray(chroma, dtype=float).mean(axis=1)
    if np.std(profile) < 1e-8:
        return {"label": "Inconclusive", "confidence": 0.0}

    candidates: list[tuple[float, str]] = []
    for mode, template in (("major", MAJOR_PROFILE), ("minor", MINOR_PROFILE)):
        for shift, pitch in enumerate(PITCH_NAMES):
            rotated = np.roll(template, shift)
            score = float(np.corrcoef(profile, rotated)[0, 1])
            candidates.append((score if np.isfinite(score) else -1.0, f"{pitch} {mode}"))

    candidates.sort(reverse=True)
    best, label = candidates[0]
    second = candidates[1][0]
    confidence = max(0.0, min(1.0, (best - second) / max(abs(best), 1e-6)))
    return {"label": label, "confidence": round(confidence, 3)}


def analyze_audio(audio_bytes: bytes, filename: str) -> dict:
    if not audio_bytes:
        raise ValueError("The uploaded audio file is empty.")

    try:
        samples, sample_rate = librosa.load(
            BytesIO(audio_bytes),
            sr=None,
            mono=False,
            duration=MAX_AUDIO_DURATION_SECONDS + 1,
        )
    except Exception as exc:
        raise ValueError("Unsupported or corrupt audio data.") from exc

    if samples.size == 0:
        raise ValueError("The uploaded audio contains no samples.")

    if samples.ndim == 2:
        channels = int(samples.shape[0])
        mono = librosa.to_mono(samples)
    else:
        channels = 1
        mono = samples

    duration = float(librosa.get_duration(y=mono, sr=sample_rate))
    if duration > MAX_AUDIO_DURATION_SECONDS:
        raise ValueError("Audio must be 15 minutes or shorter for this analysis version.")
    if duration < 1.0:
        raise ValueError("Please upload at least one second of audio.")

    tempo, beat_frames = librosa.beat.beat_track(y=mono, sr=sample_rate, units="frames")
    beat_times = librosa.frames_to_time(beat_frames, sr=sample_rate)
    tempo_value = float(np.asarray(tempo).reshape(-1)[0]) if np.size(tempo) else 0.0

    chroma = librosa.feature.chroma_stft(y=mono, sr=sample_rate)
    centroid = librosa.feature.spectral_centroid(y=mono, sr=sample_rate)[0]
    rms_mean = float(np.sqrt(np.mean(np.square(mono), dtype=np.float64)))

    return {
        "filename": Path(filename).name,
        "audio": {
            "duration_seconds": round(duration, 3),
            "sample_rate_hz": int(sample_rate),
            "channels": channels,
        },
        "tempo_bpm": round(tempo_value, 2) if tempo_value > 0 else None,
        "beat_times_seconds": [round(float(t), 3) for t in beat_times[:1000]],
        "key_estimate": _estimate_key(chroma),
        "spectral": {
            "centroid_mean_hz": round(float(np.mean(centroid)), 2),
        },
        "loudness": {
            "rms_dbfs": round(20.0 * np.log10(max(rms_mean, 1e-9)), 2),
            "rms_mean": round(rms_mean, 6),
        },
        "analysis_notes": [
            "Tempo, beats and key are estimates computed from the mixed audio.",
            "A mastered mix can obscure the original key, beat grid and individual sound sources.",
            "Beat positions are candidate beat locations, not a guaranteed transcription.",
        ],
    }
