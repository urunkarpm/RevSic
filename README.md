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

The API health endpoint is `GET /health`. The first real analysis endpoint is `POST /v1/analyze` and accepts a multipart field named `file`. Files up to 50 MB are accepted in WAV, MP3, FLAC, M4A or OGG formats. CI generates a real FLAC stream and exercises it through the upload-to-analysis endpoint; MP3, M4A and OGG decoding can still depend on codec availability in the runtime.

### Android

Open the `android/` directory in Android Studio and run the app on an emulator. The development client points to `http://10.0.2.2:8000`, which routes the Android emulator to the host machine. For a physical device, change `API_BASE_URL` to the host computer's LAN address. Cleartext HTTP is for local development only; use HTTPS and disable cleartext traffic for deployed builds.

## First analysis pass

The API extracts duration, sample rate, channel count, tempo estimate, candidate beat positions, estimated key, mean spectral centroid and RMS loudness. These are estimates/features from the mixed audio, not a reconstruction of the original DAW session.

## Roadmap

1. Add asynchronous jobs and persistent track/analysis resources.
2. Improve beat tracking, meter and groove estimation.
3. Add source separation and stem playback.
4. Reconstruct approximate drum/bass patterns and MIDI.
5. Add arrangement segmentation and evidence-backed sound-design explanations.
6. Improve model quality with evaluation tracks and regression tests.

## Audio source policy

A YouTube URL can identify a track or link to an authorised player, but it does not grant permission to download or extract its audio. Full analysis requires a user-provided file or another authorised source. RevSic will not bypass platform protections.

## Status

The first upload-to-analysis path is implemented in the backend and connected to the Android development UI. GitHub Actions now runs backend lint/tests and an Android debug build on pull requests and pushes to development branches. The first workflow run must pass before this foundation is considered verified. Emulator/device runtime testing remains a separate check.
