from __future__ import annotations
import array
import json
import math
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "android/app/src/main/python"))
from revsic_local.analyzer import analyze_pcm, _estimate_key  # noqa: E402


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
    assert result["spectral"]["centroid_mean_hz"] is not None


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
