# RevSic project memory and working agreements

## Product

RevSic helps electronic-music listeners and producers reverse-engineer how a track may have been made. It should explain evidence in the audio, not invent certainty about the original production session.

## Locked technology decisions

- Android application: Kotlin + Jetpack Compose.
- Audio intelligence backend: Python.
- Backend API: FastAPI.
- Analysis runs server-side; do not attempt heavy ML/stem separation in the Android UI.
- A web client may be added later, consuming the same backend API. Do not make React/TypeScript the primary foundation.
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
- Use durable background jobs for long-running analysis; expose status and completed results through the API.
- Do not fake progress percentages; report real job states/stages.
- Keep uploaded audio private, validate file type/size, and define retention/deletion behaviour before production.
- A YouTube URL does not grant permission to download or extract audio. Do not bypass DRM, access controls or platform protections. Use user uploads or authorised sources.
- Prefer modular, testable code and document architectural changes here.
- A change is not complete until the applicable CI gates pass; see `CONTRIBUTING.md` for the definition of done.
- Cover success, invalid input, boundaries, cancellation and restart recovery with automated tests. Never claim tests/builds passed unless the corresponding run is green.

## Current implementation status

- Kotlin Compose Android client uses the asynchronous `/v1/analyses` API for upload, status polling, cancellation and history.
- Active job ID is saved with `SavedStateHandle`; app entry reloads server-backed history so accepted jobs can be reopened after app closure.
- Android uploads stream from `ContentResolver` in bounded chunks and enforce the 50 MB limit.
- FastAPI retains `POST /v1/analyze` for compatibility and adds a durable local job API under `/v1/analyses`.
- Async backend uploads stream to disk in 1 MiB chunks and enforce the 50 MB limit.
- SQLite persists job metadata and result JSON; local uploaded source files are retained until the user deletes the terminal job.
- A single in-process worker analyses queued jobs. Interrupted running jobs are requeued at application startup.
- Cancellation is cooperative during librosa analysis; an in-progress native/CPU call is not forcibly interrupted and its result is discarded after it returns.
- The job store requires a persistent `REVSIC_DATA_DIR`. The current local SQLite/filesystem worker is single-process only and is not a public multi-user production architecture.
- Android development URL is `http://10.0.2.2:8000` for the standard emulator. Release builds require HTTPS.
- YouTube URL input does not grant permission to download/extract audio; only user-provided or otherwise authorised sources may be processed.
