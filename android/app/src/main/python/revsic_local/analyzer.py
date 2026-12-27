"""Dependency-free local DSP for little-endian signed 16-bit PCM."""
from __future__ import annotations
import array
import json
import math
import sys
from pathlib import Path

from .features import build_energy_timeline, estimate_tempo_candidates
from .insights import build_music_insights
from .structure import detect_novelty_boundaries, find_repeated_passages

PITCH_NAMES = ("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B")
FFT_SIZE = 2048
HANN_WINDOW = tuple(0.5 - 0.5 * math.cos(2 * math.pi * i / (FFT_SIZE - 1)) for i in range(FFT_SIZE))
FFT_ROOTS = {length: complex(math.cos(-2 * math.pi / length), math.sin(-2 * math.pi / length)) for length in (2, 4, 8, 16, 32, 64, 128, 256, 512, 1024, 2048)}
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
        root = FFT_ROOTS.get(length) or complex(math.cos(-2 * math.pi / length), math.sin(-2 * math.pi / length))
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


def _mono_window(source, start_frame, sample_rate, channels, size=2048):
    step = max(1, sample_rate // 11025)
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


def _windowed_spectrum(signal):
    return _fft([complex(sample * HANN_WINDOW[index], 0) for index, sample in enumerate(signal)])


def _spectral_features(path, sample_rate, channels, total_frames):
    size = FFT_SIZE
    step = max(1, sample_rate // 11025)
    effective_rate = sample_rate / step
    chroma = [0.0] * 12
    centroids = []
    with path.open("rb") as source:
        for start in range(0, total_frames, sample_rate * 2):
            if len(centroids) >= 120:
                break
            signal = _mono_window(source, start, sample_rate, channels, size)
            spectrum = _windowed_spectrum(signal)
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
    estimate = estimate_tempo_candidates(envelope)
    return estimate["tempo_bpm"], estimate["beat_times_seconds"], estimate



def _sound_profile_timeline(path, sample_rate, channels, total_frames, envelope):
    """Describe broad spectral balance and rhythmic activity in five-second passages.

    Band values are relative shares of sampled spectral power, not source
    separation. They must never be presented as proof of bass, vocals or drums.
    """
    window_frames = sample_rate * 5
    size = FFT_SIZE
    step = max(1, sample_rate // 11025)
    effective_rate = sample_rate / step
    profiles = []
    frames_per_bucket = max(1, sample_rate // 100)
    with path.open("rb") as source:
        for segment_start in range(0, total_frames, window_frames):
            segment_end = min(total_frames, segment_start + window_frames)
            band_power = [0.0, 0.0, 0.0, 0.0]
            for start in range(segment_start, segment_end, sample_rate):
                signal = _mono_window(source, start, sample_rate, channels, size)
                spectrum = _windowed_spectrum(signal)
                for index in range(1, size // 2):
                    frequency = index * effective_rate / size
                    magnitude = abs(spectrum[index])
                    power = magnitude * magnitude
                    if 35 <= frequency < 160: band_power[0] += power
                    elif frequency < 1000: band_power[1] += power
                    elif frequency < 4000: band_power[2] += power
                    elif frequency <= 8000: band_power[3] += power
            total_power = sum(band_power)
            shares = [value / total_power if total_power > 1e-12 else 0.0 for value in band_power]
            first_bucket = segment_start // frames_per_bucket
            last_bucket = min(len(envelope), math.ceil(segment_end / frames_per_bucket))
            local = envelope[first_bucket:last_bucket]
            changes = [max(0.0, local[i] - local[i - 1]) for i in range(1, len(local))]
            baseline = sum(changes) / len(changes) if changes else 0.0
            active_ratio = (sum(1 for value in changes if value > baseline * 2.5 and value > 1e-5) / len(changes) if changes else 0.0)
            profiles.append({
                "start_seconds": round(segment_start / sample_rate, 2),
                "end_seconds": round(segment_end / sample_rate, 2),
                "bass_share": round(shares[0], 4),
                "body_share": round(shares[1], 4),
                "presence_share": round(shares[2], 4),
                "air_share": round(shares[3], 4),
                "rhythmic_activity": round(active_ratio, 4),
            })
    return profiles


def _harmonic_fingerprint_timeline(path, sample_rate, channels, total_frames):
    """Create coarse, normalized chroma fingerprints for five-second passages."""
    window_frames = sample_rate * 5
    size = FFT_SIZE
    step = max(1, sample_rate // 11025)
    effective_rate = sample_rate / step
    timeline = []
    with path.open("rb") as source:
        for segment_start in range(0, total_frames, window_frames):
            segment_end = min(total_frames, segment_start + window_frames)
            chroma = [0.0] * 12
            for start in range(segment_start, segment_end, sample_rate * 2):
                signal = _mono_window(source, start, sample_rate, channels, size)
                spectrum = _windowed_spectrum(signal)
                for index in range(1, size // 2):
                    frequency = index * effective_rate / size
                    if 55 <= frequency <= 2000:
                        midi = round(69 + 12 * math.log2(frequency / 440.0))
                        chroma[midi % 12] += abs(spectrum[index])
            total = sum(chroma)
            normalized = [round(value / total, 5) if total > 1e-12 else 0.0 for value in chroma]
            timeline.append({"start_seconds": round(segment_start / sample_rate, 2),
                             "end_seconds": round(segment_end / sample_rate, 2), "chroma": normalized})
    return timeline


def _cosine_similarity(left, right):
    numerator = sum(a * b for a, b in zip(left, right))
    denominator = math.sqrt(sum(a * a for a in left) * sum(b * b for b in right))
    return numerator / denominator if denominator > 1e-12 else 0.0



def _arrangement_analysis(harmonic_fingerprint, sound_profile):
    """Combine aligned five-second features into conservative arrangement clues."""
    frame_count = min(len(harmonic_fingerprint), len(sound_profile), 512)
    if frame_count < 5:
        return [], []

    vectors = []
    for index in range(frame_count):
        chroma = harmonic_fingerprint[index].get("chroma", [])
        profile = sound_profile[index]
        if len(chroma) != 12:
            return [], []
        vector = list(chroma) + [
            profile.get("bass_share", 0.0),
            profile.get("body_share", 0.0),
            profile.get("presence_share", 0.0),
            profile.get("air_share", 0.0),
            profile.get("rhythmic_activity", 0.0),
        ]
        vectors.append(vector)

    boundaries = detect_novelty_boundaries(
        vectors, context_radius=2, minimum_distance=3,
        minimum_novelty=0.16, max_boundaries=16,
    )
    repetitions = find_repeated_passages(
        vectors, min_length=3, max_length=8,
        similarity_threshold=0.94, minimum_gap=2, max_matches=8,
    )
    boundary_results = []
    for item in boundaries:
        frame = item["frame_index"]
        if 0 < frame < frame_count:
            boundary_results.append({
                "time_seconds": harmonic_fingerprint[frame]["start_seconds"],
                "novelty": item["novelty"],
            })
    repetition_results = []
    for item in repetitions:
        first_start, first_end = item["first_start_frame"], item["first_end_frame"]
        second_start, second_end = item["second_start_frame"], item["second_end_frame"]
        if (0 <= first_start < first_end <= frame_count
                and 0 <= second_start < second_end <= frame_count):
            repetition_results.append({
                "first_start_seconds": harmonic_fingerprint[first_start]["start_seconds"],
                "first_end_seconds": harmonic_fingerprint[first_end - 1]["end_seconds"],
                "second_start_seconds": harmonic_fingerprint[second_start]["start_seconds"],
                "second_end_seconds": harmonic_fingerprint[second_end - 1]["end_seconds"],
                "similarity": item["similarity"],
            })
    return boundary_results, repetition_results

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
    tempo, beats, tempo_analysis = _tempo(envelope)
    centroid, key = _spectral_features(pcm, sample_rate, channels, decoded_frames)
    sound_profile = _sound_profile_timeline(pcm, sample_rate, channels, decoded_frames, envelope)
    harmonic_fingerprint = _harmonic_fingerprint_timeline(pcm, sample_rate, channels, decoded_frames)
    structure_boundaries, repeated_passages = _arrangement_analysis(
        harmonic_fingerprint, sound_profile
    )
    energy_timeline = build_energy_timeline(envelope)
    listening_insights = build_music_insights(
        energy_timeline, sound_profile, centroid, tempo, tempo_analysis["confidence"]
    )
    result = {
        "filename": Path(filename).name,
        "audio": {"duration_seconds": round(duration, 3), "sample_rate_hz": sample_rate, "channels": channels},
        "tempo_bpm": tempo,
        "tempo_confidence": tempo_analysis["confidence"],
        "tempo_candidates": tempo_analysis["candidates"],
        "beat_times_seconds": beats,
        "energy_timeline": energy_timeline,
        "listening_insights": listening_insights,
        "sound_profile_timeline": sound_profile,
        "harmonic_fingerprint_timeline": harmonic_fingerprint,
        "structure_boundaries": structure_boundaries,
        "repeated_passages": repeated_passages,
        "key_estimate": key,
        "spectral": {"centroid_mean_hz": round(centroid, 2) if centroid is not None else None},
        "loudness": {"rms_dbfs": round(20 * math.log10(max(rms, 1e-9)), 2), "rms_mean": round(rms, 6)},
        "analysis_notes": [
            "On-device tempo, beat and key values are signal-based estimates.",
            "Key estimation uses sampled spectral chroma and may be inconclusive for complex mixes.",
            "Analysis is computed from the mixed audio, not the original production session.",
            "The 5-second energy timeline describes measured RMS dynamics; it does not identify sections or instruments.",
            "Spectral band shares and envelope activity describe broad mix characteristics, not isolated instruments or stems.",
            "Harmonic fingerprints compare coarse pitch-class balance; similar fingerprints do not prove a repeated section or melody.",
        ],
    }
    return json.dumps(result, separators=(",", ":"))
