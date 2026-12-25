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

The API health endpoint is `GET /health`. The first real analysis endpoint is `POST /v1/analyze` and accepts a multipart field named `file`. Files up to 50 MB are accepted in WAV, MP3, FLAC, M4A or OGG formats. CI generates real WAV and FLAC streams and exercises them through the upload-to-analysis endpoint. MP3, M4A and OGG decoding can still depend on codec availability in the runtime.

### Android

Open `android/` in Android Studio. Use JDK 17 and Android SDK Platform 35. The debug API URL defaults to `http://10.0.2.2:8000` for the standard emulator. For a physical device, configure `-PREVSIC_DEBUG_API_BASE_URL=http://YOUR_LAN_HOST:8000`. Configure release builds with `-PREVSIC_API_BASE_URL=https://YOUR_API_HOST`; do not ship the placeholder endpoint.

Run JVM tests and compile the debug APK:

```bash
gradle --no-daemon -p android testDebugUnitTest assembleDebug
```

The Android client streams selected files instead of reading the entire upload into memory, enforces the 50 MB limit, applies network timeouts, supports cancellation/retry and validates the response into typed models. Cleartext HTTP is allowed only in the debug manifest.

## First analysis pass

The API extracts duration, sample rate, channel count, tempo estimate, candidate beat timestamps, estimated key, mean spectral centroid and RMS loudness. These are estimates/features from the mixed audio, not a reconstruction of the original DAW session.

## Roadmap

1. Durable asynchronous analysis jobs with status recovery and progress.
2. Compose UI tests and repository/ViewModel failure-path tests.
3. Track library and persistent analysis history with auth, retention and deletion.
4. Improve beat tracking, meter and groove estimation.
5. Add source separation and stem playback.
6. Reconstruct approximate drum/bass patterns and MIDI.
7. Add arrangement segmentation and evidence-backed sound-design explanations.
8. Improve model quality with evaluation tracks and regression tests.

## Audio source policy

A YouTube URL can identify a track or link to an authorised player, but it does not grant permission to download or extract its audio. Full analysis requires a user-provided file or another authorised source. RevSic will not bypass platform protections.

## Status

The first upload-to-analysis path is implemented in the backend and connected to the Android client. GitHub Actions runs backend lint/tests and Android JVM tests plus debug compilation on pull requests and feature branches. A green run must be observed before a commit is considered verified. Emulator and physical-device runtime testing remains a separate release requirement.
