from __future__ import annotations

import array
import json
import math

from revsic_local.analyzer import (
    _estimate_key,
    _harmonic_fingerprint_timeline,
    _sound_profile_timeline,
    analyze_pcm,
)


def _write_tone(path, frequency=440.0, sample_rate=22050, duration=3.0, channels=1):
    samples = array.array("h")
    for index in range(int(sample_rate * duration)):
        value = int(12000 * math.sin(2 * math.pi * frequency * index / sample_rate))
        for _ in range(channels):
            samples.append(value)
    path.write_bytes(samples.tobytes())


def test_analyzes_pcm_metadata_and_loudness(tmp_path):
    pcm = tmp_path / "tone.pcm"
    _write_tone(pcm, channels=2)
    result = json.loads(analyze_pcm(str(pcm), 22050, 2, "tone.wav"))
    assert result["audio"]["duration_seconds"] == 3.0
    assert result["audio"]["channels"] == 2
    assert -12.0 < result["loudness"]["rms_dbfs"] < -8.0
    assert 400.0 < result["spectral"]["centroid_mean_hz"] < 480.0


def test_silence_has_inconclusive_key():
    assert _estimate_key([0.0] * 12)["label"] == "Inconclusive"


def test_rejects_empty_pcm(tmp_path):
    pcm = tmp_path / "empty.pcm"
    pcm.write_bytes(b"")
    try:
        analyze_pcm(str(pcm), 44100, 2, "empty.wav")
    except ValueError as error:
        assert "empty" in str(error).lower()
    else:
        raise AssertionError("Expected empty PCM to be rejected")


def test_rejects_audio_shorter_than_one_second(tmp_path):
    pcm = tmp_path / "short.pcm"
    pcm.write_bytes(array.array("h", [1, 2, 3, 4]).tobytes())
    try:
        analyze_pcm(str(pcm), 44100, 2, "short.wav")
    except ValueError as error:
        assert "between 1 second" in str(error)
    else:
        raise AssertionError("Expected short audio to be rejected")


def test_sound_profile_reports_time_local_spectral_balance(tmp_path):
    sample_rate = 22050
    pcm = tmp_path / "changing-tone.pcm"
    samples = array.array("h")
    for index in range(sample_rate * 6):
        frequency = 90.0 if index < sample_rate * 5 else 5000.0
        value = int(12000 * math.sin(2 * math.pi * frequency * index / sample_rate))
        samples.append(value)
    pcm.write_bytes(samples.tobytes())
    envelope = [0.2] * 600
    profile = _sound_profile_timeline(pcm, sample_rate, 1, sample_rate * 6, envelope)
    assert len(profile) == 2
    assert profile[0]["bass_share"] > profile[1]["bass_share"]
    assert profile[1]["air_share"] > profile[0]["air_share"]
    assert all(0.0 <= item[key] <= 1.0 for item in profile for key in (
        "bass_share", "body_share", "presence_share", "air_share", "rhythmic_activity"
    ))


def test_analysis_exports_sound_profile_timeline(tmp_path):
    pcm = tmp_path / "profile.pcm"
    _write_tone(pcm, frequency=110.0, duration=6.0)
    result = json.loads(analyze_pcm(str(pcm), 22050, 1, "profile.wav"))
    assert len(result["sound_profile_timeline"]) == 2
    assert result["sound_profile_timeline"][0]["bass_share"] > 0.0



def test_harmonic_fingerprints_find_matching_pitch_class_passages(tmp_path):
    sample_rate = 22050
    pcm = tmp_path / "repeated-passages.pcm"
    samples = array.array("h")
    for index in range(sample_rate * 11):
        segment = index // (sample_rate * 5)
        frequency = 440.0 if segment < 2 else 660.0
        value = int(12000 * math.sin(2 * math.pi * frequency * index / sample_rate))
        samples.append(value)
    pcm.write_bytes(samples.tobytes())

    timeline = _harmonic_fingerprint_timeline(pcm, sample_rate, 1, sample_rate * 11)
    assert len(timeline) == 3
    first, repeated, contrasting = [item["chroma"] for item in timeline]
    def similarity(left, right):
        return (
            sum(a * b for a, b in zip(left, right)) /
            math.sqrt(sum(a * a for a in left) * sum(b * b for b in right))
        )
    assert similarity(first, repeated) > 0.98
    assert similarity(first, contrasting) < 0.8
    assert all(len(item["chroma"]) == 12 for item in timeline)
