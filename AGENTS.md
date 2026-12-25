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
- A change is not complete until the applicable CI gates pass; see `CONTRIBUTING.md` for the definition of done.
- Cover success, invalid input, boundaries and failure paths with automated tests. Never claim tests/builds passed unless the corresponding run is green.

## Current implementation status
- Kotlin Compose Android client can select a local audio file and upload it to the Python API in the development environment.
- FastAPI exposes `POST /v1/analyze` with a 50 MB limit and supported audio filename extensions.
- The Python pipeline extracts duration, sample rate, channel count, tempo estimate, candidate beat positions, key estimate, spectral centroid and RMS loudness using librosa.
- The API currently analyses in-process via a worker thread. Move expensive analysis to a durable background-job queue before production.
- The Android development URL is `http://10.0.2.2:8000` for the standard emulator. Replace with HTTPS and disable cleartext traffic for release builds.
- The previous React/Vite prototype was an experimental branch only; it is not the approved application foundation.
- GitHub Actions CI now defines backend lint/tests and Android debug compilation gates. The workflow has been added but its first run has not yet been verified.
- Upload tests cover unsupported extensions, empty and oversized files, corrupt audio, the successful response contract, real WAV and FLAC decode pipelines, a FLAC-extension/non-FLAC-payload rejection case and sub-second input. The FLAC fixture is generated in-test with libsndfile, so no copyrighted sample is stored in the repository.
- Full repository tests, the CI workflow and Android Gradle build remain unverified until a green run is observed. Do not claim the path is verified before then.
