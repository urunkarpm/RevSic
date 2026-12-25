# RevSic

**Understand the architecture of sound.**

RevSic is an electronic-music analysis and learning app. Give it an authorised audio source and it works to reveal the rhythm, layers, arrangement and sound-design techniques that may be present in the track.

## Approved architecture

- **Android app:** Kotlin + Jetpack Compose.
- **Audio intelligence:** Python.
- **API:** FastAPI.
- **Future web client:** optional; it must use the same backend API and analysis contracts. Android is the first-class client.

See [AGENTS.md](./AGENTS.md) for persistent product and engineering decisions, [CONTRIBUTING.md](./CONTRIBUTING.md) for the definition of done and local quality gates, and [docs/ARCHITECTURE.md](./docs/ARCHITECTURE.md) for the system design.

## Repository layout

```text
android/       Kotlin + Jetpack Compose application
backend/       Python + FastAPI audio-analysis service
docs/          Architecture and product documentation
AGENTS.md      Persistent project memory and working agreements
```

## Local development

### Backend

```bash
cd backend
python -m venv .venv
source .venv/bin/activate
pip install -e ".[dev]"
uvicorn revsic_api.main:app --reload
```

The API stores job metadata in SQLite and uploaded files beneath `REVSIC_DATA_DIR` (default: `./data`). Mount that directory on persistent storage; an ephemeral filesystem loses queued jobs and source audio.

### Analysis API

- `POST /v1/analyses` — multipart `file` upload; returns HTTP 202 and a job record.
- `GET /v1/analyses/{id}` — retrieve queued/running/completed/failed/cancelled state and completed results.
- `GET /v1/analyses?limit=50` — list recent jobs (maximum 100).
- `POST /v1/analyses/{id}/cancel` — cancel queued work or request cancellation during analysis.
- `DELETE /v1/analyses/{id}` — delete a terminal job and its uploaded source file.
- `POST /v1/analyze` — synchronous compatibility endpoint; new clients should use the job API.

Uploads are streamed to disk in 1 MiB chunks and capped at 50 MB. Supported filename extensions are WAV, MP3, FLAC, M4A and OGG. Decoded audio is limited to 15 minutes. Decoder support for compressed formats depends on runtime codec availability.

The initial worker is deliberately single-process and SQLite/local-disk based. Run one Uvicorn worker against a persistent local volume. It recovers jobs left in the running state after a process restart. This is a dependable development milestone, not a horizontally scalable production queue. Before public deployment, add authentication/ownership checks, quotas, retention policy, managed database/object storage and a multi-worker queue.

### Android

Open the `android/` directory in Android Studio and run the app on an emulator. The development client points to `http://10.0.2.2:8000`, which routes the Android emulator to the host machine. For a physical device, change `API_BASE_URL` to the host computer's LAN address. Cleartext HTTP is for local development only; use HTTPS and disable cleartext traffic for deployed builds.

## First analysis pass

The API extracts duration, sample rate, channel count, tempo estimate, candidate beat positions, estimated key, mean spectral centroid and RMS loudness. These are estimates/features from the mixed audio, not a reconstruction of the original DAW session.

## Roadmap

1. Connect Android to the asynchronous job API and persist/reopen analysis history.
2. Add authentication, per-user ownership, retention/deletion controls and production storage/queue infrastructure.
3. Improve beat tracking, meter and groove estimation.
4. Add source separation and stem playback.
5. Reconstruct approximate drum/bass patterns and MIDI.
6. Add arrangement segmentation and evidence-backed sound-design explanations.
7. Improve model quality with evaluation tracks and regression tests.

## Audio source policy

A YouTube URL can identify a track or link to an authorised player, but it does not grant permission to download or extract its audio. Full analysis requires a user-provided file or another authorised source. RevSic will not bypass platform protections.

## Status

The backend has a synchronous first-pass analysis path and a durable local asynchronous job API. Android still uses the synchronous endpoint; client integration and runtime device verification are outstanding.
