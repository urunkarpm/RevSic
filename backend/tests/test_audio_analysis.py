import io
import wave

import numpy as np
import soundfile as sf
from fastapi.testclient import TestClient

from revsic_api.main import MAX_UPLOAD_BYTES, app

client = TestClient(app)


def _wav_bytes(seconds: float = 2.0, sample_rate: int = 22050) -> bytes:
    time = np.arange(int(seconds * sample_rate)) / sample_rate
    tone = (0.2 * np.sin(2 * np.pi * 440 * time) * 32767).astype("<i2")
    buffer = io.BytesIO()
    with wave.open(buffer, "wb") as wav:
        wav.setnchannels(1)
        wav.setsampwidth(2)
        wav.setframerate(sample_rate)
        wav.writeframes(tone.tobytes())
    return buffer.getvalue()


def _flac_bytes(seconds: float = 2.0, sample_rate: int = 22050) -> bytes:
    time = np.arange(int(seconds * sample_rate), dtype=np.float32) / sample_rate
    tone = 0.2 * np.sin(2 * np.pi * 440 * time)
    buffer = io.BytesIO()
    sf.write(buffer, tone, sample_rate, format="FLAC", subtype="PCM_16")
    return buffer.getvalue()


def test_analyze_rejects_unsupported_extension() -> None:
    response = client.post("/v1/analyze", files={"file": ("track.txt", b"not audio")})
    assert response.status_code == 415


def test_analyze_rejects_empty_file() -> None:
    response = client.post("/v1/analyze", files={"file": ("track.wav", b"")})
    assert response.status_code == 400


def test_analyze_rejects_oversized_file() -> None:
    response = client.post(
        "/v1/analyze",
        files={"file": ("track.wav", b"x" * (MAX_UPLOAD_BYTES + 1), "audio/wav")},
    )
    assert response.status_code == 413


def test_analyze_rejects_corrupt_audio() -> None:
    response = client.post(
        "/v1/analyze",
        files={"file": ("track.wav", b"not a valid wave file", "audio/wav")},
    )
    assert response.status_code == 422
    assert response.json()["detail"]


def test_analyze_returns_audio_features(monkeypatch) -> None:
    from revsic_api import main

    expected = {
        "filename": "tone.wav",
        "audio": {"duration_seconds": 2.0, "sample_rate_hz": 22050, "channels": 1},
        "tempo_bpm": 120.0,
        "beat_times_seconds": [0.5, 1.0, 1.5],
        "key_estimate": {"label": "A major", "confidence": 0.1},
        "spectral": {"centroid_mean_hz": 440.0},
        "loudness": {"rms_dbfs": -20.0, "rms_mean": 0.1},
        "analysis_notes": [],
    }

    def fake_analysis(data: bytes, filename: str) -> dict:
        assert data.startswith(b"RIFF")
        assert filename == "tone.wav"
        return expected

    monkeypatch.setattr(main, "analyze_audio", fake_analysis)
    response = client.post(
        "/v1/analyze",
        files={"file": ("tone.wav", _wav_bytes(), "audio/wav")},
    )
    assert response.status_code == 200
    assert response.json() == expected


def test_real_audio_pipeline_extracts_features() -> None:
    from revsic_api.audio_analysis import analyze_audio

    result = analyze_audio(_wav_bytes(seconds=4.0), "440hz-tone.wav")

    assert result["audio"]["duration_seconds"] == 4.0
    assert result["audio"]["sample_rate_hz"] == 22050
    assert result["audio"]["channels"] == 1
    assert result["spectral"]["centroid_mean_hz"] > 300
    assert result["loudness"]["rms_dbfs"] < 0
    assert "label" in result["key_estimate"]


def test_analyze_decodes_real_flac_upload() -> None:
    flac_data = _flac_bytes(seconds=4.0)
    assert flac_data.startswith(b"fLaC")

    response = client.post(
        "/v1/analyze",
        files={"file": ("tone.flac", flac_data, "audio/flac")},
    )

    assert response.status_code == 200, response.text
    result = response.json()
    assert result["filename"] == "tone.flac"
    assert result["audio"]["duration_seconds"] == 4.0
    assert result["audio"]["sample_rate_hz"] == 22050
    assert result["audio"]["channels"] == 1
    assert result["spectral"]["centroid_mean_hz"] > 300
    assert result["loudness"]["rms_dbfs"] < 0


def test_analyze_rejects_non_flac_payload_with_flac_extension() -> None:
    response = client.post(
        "/v1/analyze",
        files={"file": ("not-really-flac.flac", b"not a FLAC stream", "audio/flac")},
    )

    assert response.status_code == 422


def test_audio_analysis_rejects_subsecond_audio() -> None:
    from revsic_api.audio_analysis import analyze_audio

    with np.testing.assert_raises_regex(ValueError, "at least one second"):
        analyze_audio(_wav_bytes(seconds=0.5), "short.wav")
