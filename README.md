# RevSic

**Understand the architecture of sound.**

RevSic is an offline-first music analysis and learning app for listeners and producers across genres. Select an audio file and analyse it on your Android device without an account, server or internet connection.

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
experiments/   isolated model and inference feasibility experiments
docs/          Architecture and product documentation
AGENTS.md      Persistent project memory and working agreements
```

## On-device analysis

The Android app decodes audio using the device's media codecs, writes temporary PCM into app cache, and passes it to a dependency-free Python DSP module. The module calculates duration, sample rate, channels, RMS loudness, spectral centroid, tempo hypotheses with a normalized correlation score, beat candidates, a sampled-chroma key estimate, a five-second energy timeline, and five-second spectral-balance/rhythmic-activity profiles. The last 100 completed results are stored in app-private JSON. Temporary PCM is deleted after each attempt.

The local DSP path is a first implementation and is not numerically equivalent to the server's librosa analysis. Tempo hypotheses, beats and key are estimates from the mixed master. Ambiguous half-time/double-time cases are reported as competing candidates rather than a definitive BPM. The tempo score is not a probability. Tempo, beats and key are estimates from the mixed master, not a reconstruction of the original DAW session. Actual WAV, MP3, FLAC, M4A and OGG decoding depends on codecs available on the Android device.

WorkManager persists local analysis jobs across activity and process recreation, subject to Android platform limits. Cancellation is cooperative while the embedded Python DSP call is running. The energy timeline reports measured RMS dynamics. Sound profiles compare low-end, body, upper-mid and high-frequency power shares plus short-term envelope activity across five-second passages. They describe broad mix characteristics; they do not isolate instruments, identify vocals, or prove musical sections.

## Experimental DeFormer-S track

RevSic includes an isolated desktop feasibility harness for the official 12-stem DeFormer-S model. It does not change the Android app or replace HTDemucs. See [experiments/deformer/README.md](./experiments/deformer/README.md) for setup, inference, diagnostics, attribution and the mobile-feasibility gate. DeFormer is CC BY-NC 4.0; this experiment is non-commercial and does not bundle upstream code or model weights.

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

## Android validation

Use JDK 17, Android SDK Platform 35, Gradle 8.9 and Python 3.11. The CI workflow runs Android unit tests, local DSP Python unit tests, and backend lint/tests. It does not assemble or package APKs:

```bash
gradle --no-daemon -p android testDebugUnitTest
```

Chaquopy currently packages arm64-v8a phones and x86_64 emulators. Physical-device testing is required because decoder support and performance vary by device.

## Audio source policy

Only analyse files supplied by the user or other authorised sources. A YouTube URL is not permission to download or extract audio. RevSic will not bypass platform protections.
