# RevSic project memory and working agreements

## Product
RevSic helps electronic-music listeners and producers reverse-engineer how a track may have been made. It should explain evidence in the audio, not invent certainty about the original production session.

## Locked technology decisions
- Android application: Kotlin + Jetpack Compose.
- Audio intelligence backend: Python.
- Backend API: FastAPI.
- Analysis runs server-side; do not attempt heavy ML/stem separation in the Android UI.
- A web client may be added later, consuming the same backend API. Do not make a React/TypeScript web app the primary foundation.
- Keep API contracts client-independent so Android and any future web client share the same analysis model.

## Product capabilities (direction)
- Audio intake from user-provided files and authorised sources.
- Tempo, beat/onset, meter, key, loudness and section analysis.
- Stem separation (drums, bass, vocals, other).
- Rhythm and groove analysis, with approximate MIDI/pattern export.
- Arrangement and energy timeline.
- Sound-design explanations with evidence and confidence estimates.
- Learning-oriented explanations of production techniques.

## Engineering principles
- Clearly distinguish measured results, model estimates and illustrative UI.
- Include confidence/provenance for inferred results; never claim exact plugin, synth, MIDI or production chain from audio alone.
- Use background jobs for long-running analysis; expose job status/progress through the API.
- Keep uploaded audio private, validate file type/size, and define retention/deletion behaviour before production.
- A YouTube URL does not grant permission to download or extract audio. Do not bypass DRM, access controls or platform protections. Use user uploads or authorised sources.
- Prefer modular, testable code and document architectural changes here.

## Current implementation status
- A previous branch contains an experimental React/Vite UI prototype. It is not the approved application foundation and must not drive future architecture.
- This branch establishes the Kotlin Android + Python/FastAPI direction. Do not describe analysis as functional until real processing is implemented and tested.
