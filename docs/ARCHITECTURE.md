# RevSic architecture

## High-level flow

```text
Kotlin / Jetpack Compose (Android)
              |
     bounded multipart upload
              |
       FastAPI POST /v1/analyses
              |
      streamed upload to disk
              |
      SQLite durable job record
              |
       single background worker
              |
      librosa + NumPy features
              |
       persisted JSON result
              |
       GET job status / result
              |
       Android polling + history
```

The API is the stable boundary. Android owns file selection, upload, job status, cancellation and history. The backend owns decoding, feature extraction, inference and job lifecycle. The synchronous endpoint remains available for compatibility.

## Android client

Use Kotlin and Jetpack Compose. The repository streams the selected content URI to `POST /v1/analyses`; it does not load the complete file into memory. The ViewModel polls status, handles transient network failures with bounded backoff, and persists the active job ID through `SavedStateHandle`. On app entry, the client reloads the server-backed history so a job accepted before the app closed can be reopened. Upload cancellation before the API returns a job ID means no server job exists and the upload must be retried.

The UI displays queued/running/terminal states and the server's coarse stage. It deliberately does not fabricate a percentage because the current librosa pipeline does not report reliable intra-analysis progress. The default API URL `http://10.0.2.2:8000` is for the standard Android emulator only. Physical devices need a reachable host address. Cleartext HTTP is permitted only in debug; release builds must use HTTPS.

## Python service

FastAPI exposes:

- `GET /health` — service health.
- `POST /v1/analyze` — synchronous compatibility endpoint.
- `POST /v1/analyses` — stream an upload (50 MB maximum) to local storage, persist a job and return HTTP 202.
- `GET /v1/analyses/{id}` — retrieve status, stage, error or completed analysis result.
- `GET /v1/analyses?limit=N` — list recent analyses, up to 100.
- `POST /v1/analyses/{id}/cancel` — cancel queued work or request cancellation while analysis is running.
- `DELETE /v1/analyses/{id}` — remove a terminal job and its source audio.

Job states are `queued`, `running`, `completed`, `failed` and `cancelled`. The API does not invent a percentage while librosa runs: `stage` reports the actual coarse state. Cancellation during a non-interruptible librosa call is cooperative; the result is discarded when the call returns. A running job left by process termination is requeued at next startup.

## Persistence and operational boundaries

The first durable implementation uses SQLite for metadata and a local uploads directory for source files. Configure `REVSIC_DATA_DIR` to a persistent volume. It intentionally runs one worker loop in one API process; do not run multiple Uvicorn workers against this local queue. The database and files must be backed up and protected as user audio.

This is not yet a public multi-user production service. Before public exposure, add authentication and per-user ownership checks, quotas, rate limits, a defined retention policy, managed database/object storage and a multi-worker queue (for example PostgreSQL plus a dedicated queue/worker system). A job UUID is not an authorization mechanism.

## First analysis pass

The librosa pipeline reports:

- duration, sample rate and channel count;
- tempo estimate and candidate beat timestamps;
- estimated key using mean chroma and rotated major/minor key profiles;
- mean spectral centroid (brightness proxy);
- RMS loudness in dBFS.

The estimates are computed from the mixed master. They do not recover the original MIDI, exact drum samples, synthesizer, plugin chain or DAW session. Confidence is limited, especially for short, noisy or heavily mastered material.

## Source rights

Only process files supplied by the user or sources for which the user has appropriate rights and access. A pasted YouTube URL is not permission to rip or bypass protections.
