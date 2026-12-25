# RevSic

**Understand the architecture of sound.**

RevSic is an electronic-music analysis and learning app. Give it an authorised audio source and it works to reveal the rhythm, layers, arrangement and sound-design techniques that may be present in the track.

## Approved architecture

- **Android app:** Kotlin + Jetpack Compose.
- **Audio intelligence:** Python.
- **API:** FastAPI.
- **Future web client:** optional; it must use the same backend API and analysis contracts. Android is the first-class client.

See [AGENTS.md](./AGENTS.md) for persistent product and engineering decisions, and [docs/ARCHITECTURE.md](./docs/ARCHITECTURE.md) for the system design.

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

The API health endpoint is `GET /health`. Audio analysis endpoints will be added as the processing pipeline is implemented.

### Android

Open the `android/` directory in Android Studio and run the app on an emulator or device. A compatible Android SDK and JDK are required.

## Analysis roadmap

1. Establish secure audio upload and asynchronous analysis jobs.
2. Implement signal-level analysis: duration, sample rate, tempo, beats/onsets, key and loudness.
3. Add source separation and stem playback.
4. Reconstruct approximate drum/bass patterns and MIDI.
5. Add arrangement segmentation and evidence-backed sound-design explanations.
6. Improve model quality with evaluation tracks and regression tests.

## Audio source policy

A YouTube URL can identify a track or link to an authorised player, but it does not grant permission to download or extract its audio. Full analysis requires a user-provided file or another authorised source. RevSic will not bypass platform protections.

## Status

This branch establishes the Kotlin/Python project foundation and API health check. It does not yet perform real music analysis.
