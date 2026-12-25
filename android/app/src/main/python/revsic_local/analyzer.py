"""Dependency-free local DSP for little-endian signed 16-bit PCM."""
from __future__ import annotations
import array
import json
import math
import sys
from pathlib import Path

from .features import build_energy_timeline

PITCH_NAMES = ("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B")
MAJOR = (6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
MINOR = (6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)


def _fft(values):
    size = len(values)
    j = 0
    for i in range(1, size):
        bit = size >> 1
        while j & bit:
            j ^= bit
            bit >>= 1
        j ^= bit
        if i < j:
            values[i], values[j] = values[j], values[i]
    length = 2
    while length <= size:
        root = complex(math.cos(-2 * math.pi / length), math.sin(-2 * math.pi / length))
        half = length // 2
        for start in range(0, size, length):
            factor = 1.0 + 0.0j
            for offset in range(half):
                even = values[start + offset]
                odd = values[start + offset + half] * factor
                values[start + offset] = even + odd
                values[start + offset + half] = even - odd
                factor *= root
        length <<= 1
    return values


def _correlation(left, right):
    lm, rm = sum(left) / len(left), sum(right) / len(right)
    numerator = sum((a - lm) * (b - rm) for a, b in zip(left, right))
    denominator = math.sqrt(
        sum((a - lm) ** 2 for a in left) * sum((b - rm) ** 2 for b in right)
    )
    return numerator / denominator if denominator > 1e-12 else -1.0


def _estimate_key(chroma):
    if max(chroma, default=0.0) - min(chroma, default=0.0) < 1e-9:
        return {"label": "Inconclusive", "confidence": 0.0}
    candidates = []
    for mode, template in (("major", MAJOR), ("minor", MINOR)):
        for shift, pitch in enumerate(PITCH_NAMES):
            rotated = tuple(template[(i - shift) % 12] for i in range(12))
            candidates.append((_correlation(chroma, rotated), f"{pitch} {mode}"))
    candidates.sort(reverse=True)
    best, label = candidates[0]
    second = candidates[1][0]
    confidence = max(0.0, min(1.0, (best - second) / max(abs(best), 1e-6)))
    if best < 0.15 or confidence < 0.015:
        return {"label": "Inconclusive", "confidence": round(confidence, 3)}
    return {"label": label, "confidence": round(confidence, 3)}


def _mono_window(path, start_frame, sample_rate, channels, size=2048):
    step = max(1, sample_rate // 11025)
    with path.open("rb") as source:
        source.seek(start_frame * channels * 2)
        raw = source.read(size * step * channels * 2)
    samples = array.array("h")
    samples.frombytes(raw[:len(raw) - len(raw) % (channels * 2)])
    if sys.byteorder != "little":
        samples.byteswap()
    values = []
    frames = len(samples) // channels
    for frame in range(0, frames, step):
        offset = frame * channels
        values.append(sum(samples[offset:offset + channels]) / (channels * 32768.0))
        if len(values) == size:
            break
    values.extend([0.0] * (size - len(values)))
    return values


def _spectral_features(path, sample_rate, channels, total_frames):
    size = 2048
    step = max(1, sample_rate // 11025)
    effective_rate = sample_rate / step
    chroma = [0.0] * 12
    centroids = []
    for start in range(0, total_frames, sample_rate * 2):
        if len(centroids) >= 120:
            break
        signal = _mono_window(path, start, sample_rate, channels, size)
        values = [
            complex(x * (0.5 - 0.5 * math.cos(2 * math.pi * i / (size - 1))), 0)
            for i, x in enumerate(signal)
        ]
        spectrum = _fft(values)
        weighted = magnitude_sum = 0.0
        for index in range(1, size // 2):
            magnitude = abs(spectrum[index])
            frequency = index * effective_rate / size
            weighted += frequency * magnitude
            magnitude_sum += magnitude
            if 55 <= frequency <= 2000:
                midi = round(69 + 12 * math.log2(frequency / 440))
                chroma[midi % 12] += magnitude
        if magnitude_sum > 1e-12:
            centroids.append(weighted / magnitude_sum)
    centroid = sum(centroids) / len(centroids) if centroids else None
    return centroid, _estimate_key(chroma)


def _envelope_and_rms(path, sample_rate, channels):
    frames_per_bucket = max(1, sample_rate // 100)
    envelope = []
    frame_index = total_energy = total_samples = 0
    with path.open("rb") as source:
        while True:
            raw = source.read(1024 * 1024)
            if not raw:
                break
            raw = raw[:len(raw) - len(raw) % (channels * 2)]
            samples = array.array("h")
            samples.frombytes(raw)
            if sys.byteorder != "little":
                samples.byteswap()
            frames = len(samples) // channels
            for frame in range(0, frames, 4):
                offset = frame * channels
                sample = sum(samples[offset:offset + channels]) / (channels * 32768.0)
                energy = sample * sample
                bucket = (frame_index + frame) // frames_per_bucket
                while len(envelope) <= bucket:
                    envelope.append(0.0)
                envelope[bucket] += energy
                total_energy += energy
                total_samples += 1
            frame_index += frames
    for index, energy in enumerate(envelope):
        count = max(1, math.ceil(min(frames_per_bucket, frame_index - index * frames_per_bucket) / 4))
        envelope[index] = math.sqrt(energy / count)
    return envelope, math.sqrt(total_energy / max(1, total_samples)), frame_index


def _tempo(envelope):
    if len(envelope) < 300:
        return None, []
    onset = [max(0.0, envelope[i] - envelope[i - 1]) for i in range(1, len(envelope))]
    mean = sum(onset) / len(onset)
    onset = [value - mean for value in onset]
    scores = []
    for lag in range(30, 101):
        overlap = len(onset) - lag
        if overlap > 0:
            scores.append((sum(onset[i] * onset[i + lag] for i in range(overlap)) / overlap, lag))
    scores.sort(reverse=True)
    if not scores or scores[0][0] <= 1e-7:
        return None, []
    best, lag = scores[0]
    second = scores[1][0] if len(scores) > 1 else 0.0
    if (best - second) / max(abs(best), 1e-9) < 0.015:
        return None, []
    bpm = 6000.0 / lag
    if not 60 <= bpm <= 200:
        return None, []
    cursor = max(range(min(lag, len(envelope))), key=lambda i: envelope[i])
    beats = []
    while cursor < len(envelope) and len(beats) < 1000:
        beats.append(round(cursor / 100.0, 3))
        cursor += lag
    return round(bpm, 2), beats


def analyze_pcm(path, sample_rate, channels, filename):
    pcm = Path(path)
    if sample_rate <= 0 or channels <= 0 or not pcm.exists() or pcm.stat().st_size == 0:
        raise ValueError("Decoded audio is empty or has invalid metadata.")
    total_frames = pcm.stat().st_size // (channels * 2)
    duration = total_frames / sample_rate
    if not 1 <= duration <= 900:
        raise ValueError("Choose an audio track between 1 second and 15 minutes long.")
    envelope, rms, decoded_frames = _envelope_and_rms(pcm, sample_rate, channels)
    duration = decoded_frames / sample_rate
    tempo, beats = _tempo(envelope)
    centroid, key = _spectral_features(pcm, sample_rate, channels, decoded_frames)
    result = {
        "filename": Path(filename).name,
        "audio": {"duration_seconds": round(duration, 3), "sample_rate_hz": sample_rate, "channels": channels},
        "tempo_bpm": tempo,
        "beat_times_seconds": beats,
        "energy_timeline": build_energy_timeline(envelope),
        "key_estimate": key,
        "spectral": {"centroid_mean_hz": round(centroid, 2) if centroid is not None else None},
        "loudness": {"rms_dbfs": round(20 * math.log10(max(rms, 1e-9)), 2), "rms_mean": round(rms, 6)},
        "analysis_notes": [
            "On-device tempo, beat and key values are signal-based estimates.",
            "Key estimation uses sampled spectral chroma and may be inconclusive for complex mixes.",
            "Analysis is computed from the mixed audio, not the original production session.",
            "The 5-second energy timeline describes measured RMS dynamics; it does not identify sections or instruments.",
        ],
    }
    return json.dumps(result, separators=(",", ":"))
