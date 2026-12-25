import asyncio
import io
import wave

import numpy as np
from fastapi.testclient import TestClient

from revsic_api import main
from revsic_api.job_store import JobStore
from revsic_api.job_worker import process_next_job
from revsic_api.main import create_app


def _synthetic_wav(seconds: float = 3.0, sample_rate: int = 22050) -> bytes:
    time = np.arange(int(seconds * sample_rate), dtype=np.float32) / sample_rate
    samples = (0.2 * np.sin(2 * np.pi * 440 * time) * 32767).astype("<i2")
    output = io.BytesIO()
    with wave.open(output, "wb") as audio:
        audio.setnchannels(1)
        audio.setsampwidth(2)
        audio.setframerate(sample_rate)
        audio.writeframes(samples.tobytes())
    return output.getvalue()


def test_async_upload_creates_retrievable_job_and_supports_cancel_delete(tmp_path) -> None:
    application = create_app(tmp_path, start_worker=False)
    with TestClient(application) as client:
        created = client.post(
            "/v1/analyses",
            files={"file": ("club-track.wav", b"RIFF-test-audio", "audio/wav")},
        )

        assert created.status_code == 202
        job = created.json()
        assert job["filename"] == "club-track.wav"
        assert job["status"] == "queued"
        assert job["stage"] == "queued"
        assert "audio_path" not in job

        fetched = client.get(f"/v1/analyses/{job['id']}")
        assert fetched.status_code == 200
        assert fetched.json()["id"] == job["id"]

        listing = client.get("/v1/analyses")
        assert listing.status_code == 200
        assert [item["id"] for item in listing.json()["items"]] == [job["id"]]

        cancelled = client.post(f"/v1/analyses/{job['id']}/cancel")
        assert cancelled.status_code == 200
        assert cancelled.json()["status"] == "cancelled"

        deleted = client.delete(f"/v1/analyses/{job['id']}")
        assert deleted.status_code == 204
        assert client.get(f"/v1/analyses/{job['id']}").status_code == 404


def test_async_upload_rejects_empty_and_unsupported_files(tmp_path) -> None:
    with TestClient(create_app(tmp_path, start_worker=False)) as client:
        unsupported = client.post(
            "/v1/analyses", files={"file": ("track.txt", b"data")}
        )
        empty = client.post(
            "/v1/analyses", files={"file": ("empty.wav", b"")}
        )

    assert unsupported.status_code == 415
    assert empty.status_code == 400


def test_async_upload_enforces_limit_and_removes_partial_file(tmp_path, monkeypatch) -> None:
    monkeypatch.setattr(main, "MAX_UPLOAD_BYTES", 4)
    with TestClient(create_app(tmp_path, start_worker=False)) as client:
        response = client.post(
            "/v1/analyses", files={"file": ("large.wav", b"12345")}
        )

    assert response.status_code == 413
    assert list((tmp_path / "uploads").iterdir()) == []


def test_real_async_api_pipeline_uploads_analyzes_and_persists_audio_features(tmp_path) -> None:
    application = create_app(tmp_path, start_worker=False)
    with TestClient(application) as client:
        uploaded = client.post(
            "/v1/analyses",
            files={"file": ("440hz-tone.wav", _synthetic_wav(), "audio/wav")},
        )
        assert uploaded.status_code == 202
        job_id = uploaded.json()["id"]
        assert uploaded.json()["status"] == "queued"

        processed = asyncio.run(process_next_job(application.state.job_store))
        assert processed is True

        response = client.get(f"/v1/analyses/{job_id}")
        assert response.status_code == 200
        result = response.json()
        assert result["status"] == "completed"
        assert result["result"]["filename"] == "440hz-tone.wav"
        assert result["result"]["audio"]["duration_seconds"] == 3.0
        assert result["result"]["audio"]["sample_rate_hz"] == 22050
        assert result["result"]["spectral"]["centroid_mean_hz"] > 300
        assert result["result"]["key_estimate"]["label"]


def test_analysis_worker_persists_successful_result(tmp_path) -> None:
    store = JobStore(tmp_path)
    store.initialize()
    audio_path = store.upload_dir / "sample.wav"
    audio_path.write_bytes(b"audio")
    job = store.create_job("job-1", "sample.wav", audio_path)

    def fake_analyser(path: str, filename: str) -> dict:
        assert path == str(audio_path)
        assert filename == "sample.wav"
        return {"tempo_bpm": 128.0}

    assert asyncio.run(process_next_job(store, fake_analyser)) is True
    completed = store.get_job(job["job_id"])
    assert completed is not None
    assert completed["status"] == "completed"
    assert completed["result"] == {"tempo_bpm": 128.0}


def test_analysis_worker_records_safe_failure(tmp_path) -> None:
    store = JobStore(tmp_path)
    store.initialize()
    audio_path = store.upload_dir / "bad.wav"
    audio_path.write_bytes(b"bad")
    job = store.create_job("job-2", "bad.wav", audio_path)

    def failing_analyser(path: str, filename: str) -> dict:
        raise ValueError("Unsupported or corrupt audio data.")

    asyncio.run(process_next_job(store, failing_analyser))
    failed = store.get_job(job["job_id"])
    assert failed is not None
    assert failed["status"] == "failed"
    assert failed["error_message"] == "Unsupported or corrupt audio data."


def test_worker_observes_cancellation_requested_during_analysis(tmp_path) -> None:
    store = JobStore(tmp_path)
    store.initialize()
    audio_path = store.upload_dir / "cancel.wav"
    audio_path.write_bytes(b"audio")
    job = store.create_job("job-3", "cancel.wav", audio_path)

    def cancelling_analyser(path: str, filename: str) -> dict:
        store.request_cancel(job["job_id"])
        return {"tempo_bpm": 128.0}

    asyncio.run(process_next_job(store, cancelling_analyser))
    cancelled = store.get_job(job["job_id"])
    assert cancelled is not None
    assert cancelled["status"] == "cancelled"
    assert cancelled["result"] is None


def test_interrupted_running_job_is_requeued_on_restart(tmp_path) -> None:
    store = JobStore(tmp_path)
    store.initialize()
    audio_path = store.upload_dir / "restart.wav"
    audio_path.write_bytes(b"audio")
    job = store.create_job("job-4", "restart.wav", audio_path)

    claimed = store.claim_next_job()
    assert claimed is not None
    assert claimed["job_id"] == job["job_id"]
    assert claimed["status"] == "running"

    store.recover_interrupted_jobs()
    recovered = store.get_job(job["job_id"])
    assert recovered is not None
    assert recovered["status"] == "queued"
