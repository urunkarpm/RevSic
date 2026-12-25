# RevSic architecture

## High-level flow

```text
Kotlin / Jetpack Compose (Android)
              |
       multipart audio upload
              |
       FastAPI POST /v1/analyze
              |
       Python analysis function
              |
      librosa + NumPy features
              |
      JSON feature response
```

The API is the stable boundary. The Android app owns interaction, playback controls, upload UX and visual presentation. The backend owns decoding, feature extraction, model inference and long-running jobs.

## Android client

Use Kotlin and Jetpack Compose. Keep presentation, domain and data layers separate as the app grows. The current thin prototype uses the Android document picker and OkHttp multipart upload. The default API URL `http://10.0.2.2:8000` is for the standard Android emulator only. Physical devices need a reachable host address. Cleartext HTTP is development-only; release builds must use HTTPS and disable cleartext traffic.

## Python service

FastAPI exposes versioned endpoints:
- `GET /health` — service health.
- `POST /v1/analyze` — accepts one multipart `file` upload (50 MB maximum) and returns first-pass audio features.
- Planned: `POST /v1/tracks`, `POST /v1/analyses` and `GET /v1/analyses/{analysis_id}` for persistent asynchronous jobs.

## First analysis pass

The librosa pipeline reports:
- duration, sample rate and channel count;
- tempo estimate and candidate beat timestamps;
- estimated key using mean chroma and rotated major/minor key profiles;
- mean spectral centroid (brightness proxy);
- RMS loudness in dBFS.

The estimates are computed from the mixed master. They do not recover the original MIDI, exact drum samples, synthesizer, plugin chain or DAW session. Confidence is limited, especially for short, noisy or heavily mastered material.

## Next engineering steps

1. Run the backend test suite and Android Gradle build; fix integration issues.
2. Move to asynchronous analysis jobs and progress updates.
3. Extend real decoder regression coverage to MP3, M4A and OGG; FLAC and WAV have generated end-to-end CI fixtures.
4. Improve beat tracking, tempo ambiguity handling, key confidence and meter/groove analysis.
5. Add source separation, then per-stem analysis.
6. Add evidence-linked arrangement and sound-design explanations.

## Data and operations

Use PostgreSQL for users, tracks, analysis jobs and structured results when persistence is introduced. Store large audio/stem objects in object storage, not database rows. Use a queue/worker system for expensive inference. Add authentication, quotas, retention and deletion policies before exposing uploads publicly.

## Source rights

Only process files supplied by the user or sources for which the user has appropriate rights and access. A pasted YouTube URL is not permission to rip or bypass protections.
