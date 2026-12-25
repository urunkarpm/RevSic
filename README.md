# RevSic

**Understand the architecture of sound.**

RevSic is an offline-first electronic-music analysis and learning app. Select an audio file and analyse it on your Android device without an account, server or internet connection.

## Approved architecture

- **Android app:** Kotlin + Jetpack Compose.
- **On-device decoding:** Android MediaExtractor / MediaCodec.
- **On-device analysis:** embedded Python via Chaquopy; local DSP uses only the Python standard library.
- **Optional cloud analysis:** Python + FastAPI + librosa remains available for future opt-in heavier processing.
- **Future web client:** optional and backed by the cloud API; Android remains the first-class client.

See [AGENTS.md](./AGENTS.md), [CONTRIBUTING.md](./CONTRIBUTING.md), and [docs/ARCHITECTURE.md](./docs/ARCHITECTURE.md).

## Repository layout

```text
android/       Kotlin + Compose app and embedded Python DSP
backend/       Python + FastAPI optional cloud analysis service
docs/          Architecture and product documentation
AGENTS.md      Persistent project memory and working agreements
```

## On-device analysis

The Android app decodes audio using the device's media codecs, writes temporary PCM into app cache, and passes it to a dependency-free Python DSP module. The module calculates duration, sample rate, channels, RMS loudness, spectral centroid, tempo candidates, beat candidates and a sampled-chroma key estimate. The last 100 completed results are stored in app-private JSON. Temporary PCM is deleted after each attempt.

The local DSP path is a first implementation and is not numerically equivalent to the server's librosa analysis. Tempo, beats and key are estimates from the mixed master, not a reconstruction of the original DAW session. Actual WAV, MP3, FLAC, M4A and OGG decoding depends on codecs available on the Android device.

Local analysis is scheduled as a unique WorkManager job and runs in a foreground worker with an ongoing notification, so users can leave the app while it processes. Job state and stages are persisted in app-private history; WorkManager is responsible for rescheduling work after process death or reboot. Cancellation stops the unique work and marks the job cancelled. The UI reconnects to queued/running jobs when reopened. Progress is stage-based (queued, decoding, analysing, complete), not a fabricated percentage. Physical-device validation is still required, including behaviour when a document provider does not grant persistable URI access.

## Optional cloud backend

The FastAPI service remains in `backend/` for future opt-in cloud processing. For local backend development:

```bash
cd backend
python -m venv .venv
source .venv/bin/activate
pip install -e ".[dev]"
uvicorn revsic_api.main:app --reload
```

The API retains `GET /health`, `POST /v1/analyze`, and the asynchronous `/v1/analyses` job API. It uses SQLite and local file storage for development; it is not a public multi-user production service.

## Android build

Use JDK 17, Android SDK Platform 35, Gradle 8.9 and Python 3.11:

```bash
gradle --no-daemon -p android testDebugUnitTest assembleDebug
```

Chaquopy currently packages arm64-v8a phones and x86_64 emulators. Physical-device testing is required because decoder support and performance vary by device.

## Audio source policy

Only analyse files supplied by the user or other authorised sources. A YouTube URL is not permission to download or extract audio. RevSic will not bypass platform protections.
