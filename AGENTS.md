# RevSic project memory and working agreements

## Product
RevSic helps electronic-music listeners and producers reverse-engineer how a track may have been made. It should explain evidence in the audio, not invent certainty about the original production session.

## Locked technology decisions
- Android application: Kotlin + Jetpack Compose.
- Audio intelligence backend: Python.
- Backend API: FastAPI.
- Analysis runs server-side; do not attempt heavy ML/stem separation in the Android UI.
- A web client may be added later, consuming the same API. Do not make React/TypeScript the primary foundation.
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
- Functionality and correctness take priority over visual polish.
- Never ship a UI control that is decorative, mocked or disconnected from a real capability.
- Clearly distinguish measured results, model estimates and illustrative UI.
- Include confidence/provenance for inferred results; never claim exact plugin, synth, MIDI or production chain from audio alone.
- Use durable background jobs for long-running analysis before introducing expensive ML.
- Keep uploaded audio private, validate file type/size, and define retention/deletion before production.
- A YouTube URL does not grant permission to download/extract audio. Do not bypass DRM, access controls or platform protections. Use user uploads or authorised sources.
- Prefer modular, testable code and document architectural changes here.
- A change is not complete until applicable CI gates pass; see `CONTRIBUTING.md`.
- Cover success, invalid input, boundaries, cancellation and failure paths with automated tests.
- Never claim tests/builds passed unless the corresponding run is green.

## Current implementation status
- Android uses Kotlin + Jetpack Compose.
- Android analysis UI is split into a Compose screen, lifecycle-aware ViewModel and repository.
- Uploads stream from ContentResolver to OkHttp in bounded chunks; the client enforces the 50 MB cap even when provider metadata is missing.
- OkHttp connect/write/read/call timeouts are configured. Cancellation propagates from the ViewModel to the HTTP call; failed requests can be retried.
- Server JSON is parsed into a typed result model; invalid required metadata is rejected and unavailable estimates remain null.
- The document picker URI permission is persisted when supported, and selection is saveable across Activity recreation.
- API URL is build-configurable. Debug defaults to the standard emulator host and cleartext traffic is permitted only by the debug manifest. Release defaults to an HTTPS placeholder that must be configured.
- FastAPI exposes `POST /v1/analyze` with a 50 MB limit and WAV, MP3, FLAC, M4A and OGG extensions.
- The Python pipeline extracts duration, sample rate, channel count, tempo estimate, candidate beat positions, key estimate, spectral centroid and RMS loudness using librosa.
- Generated WAV and FLAC regression fixtures exercise the real upload-to-analysis endpoint. A renamed non-FLAC payload is rejected.
- The API currently analyses in-process via a worker thread. It does not provide durable jobs, resumable processing, authentication, storage or production deployment.
- CI runs backend lint/tests and Android JVM unit tests plus debug compilation. A green run must be observed for the current commit before claiming validation.
- Emulator and physical-device runtime tests remain required before release.
