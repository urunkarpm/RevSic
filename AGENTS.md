# RevSic project memory and working agreements

## Product

RevSic helps listeners and producers across genres investigate how a track may have been made. It should explain evidence in the audio, not invent certainty about the original production session.

## Locked technology decisions

- Android application: Kotlin + Jetpack Compose.
- Default analysis mode: offline-first, running on the Android device without a network connection.
- On-device decoding: Android MediaExtractor/MediaCodec.
- On-device analysis: embedded Python via Chaquopy, using a dependency-free DSP module for Android compatibility.
- Optional cloud analysis: Python + FastAPI + librosa remains a future opt-in path for heavier features.
- Keep local and cloud result models compatible. Do not make React/TypeScript the primary foundation.

## Product capabilities

- Audio intake from user-provided files and authorised sources.
- Tempo, beat/onset, meter, key, loudness, energy timeline and section analysis.
- Stem separation, rhythm/groove analysis, approximate MIDI/pattern export, arrangement/energy timeline, and evidence-based sound-design explanations.
- Never claim exact plugins, synths, MIDI or production chain from a mixed recording.

## Engineering principles

- Clearly distinguish measured results from estimates and illustrative UI.
- Use durable local background execution for long-running work; do not fabricate progress.
- Keep audio private, validate file type/size/duration, and define deletion behaviour.
- A YouTube URL does not grant permission to download or extract audio. Never bypass DRM, access controls or platform protections.
- Prefer modular, testable code and document architectural changes.
- Cover success, invalid input, boundaries, cancellation and restart recovery. Never claim checks passed unless CI is green.

## Current implementation status

- Android uses Kotlin + Jetpack Compose and defaults to local analysis; it no longer requires a server to analyse audio.
- Android MediaExtractor/MediaCodec decodes user-selected media into temporary PCM.
- Chaquopy embeds Python 3.11 for arm64-v8a devices and x86_64 emulators. The local DSP module uses only Python's standard library.
- Local analysis calculates duration, sample rate, channels, RMS loudness, spectral centroid, tempo candidates, beat candidates, a sampled-chroma key estimate, a 5-second RMS energy timeline and 5-second spectral-balance/rhythmic-activity profiles. Profiles compare broad frequency-band power shares and short-term envelope activity relative to the track; they are not source separation, vocal detection, or automatic section recognition.
- The last 100 completed results are stored in app-private JSON. Temporary PCM is deleted after each attempt.
- WorkManager owns local analysis requests, including persisted input URI, queued/running state, progress and cancellation. Jobs survive activity and process recreation, subject to Android platform limits. Python DSP cancellation remains cooperative because the analysis call is synchronous.
- Accepted extensions: WAV, MP3, FLAC, M4A and OGG, subject to device codec support.
- The existing FastAPI/librosa backend and HTTP repository remain for a future opt-in cloud mode. Its local SQLite/filesystem worker is single-process only and is not a public multi-user service.
