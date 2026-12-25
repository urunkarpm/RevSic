# RevSic architecture

## High-level flow

```text
Kotlin / Jetpack Compose (Android)
              |
          HTTPS / JSON
              |
       FastAPI application
              |
     Analysis job coordinator
              |
     Python audio pipeline
       |      |       |
    librosa Essentia PyTorch
              |
       Object storage + DB
```

The API is the stable boundary. The Android app owns interaction, playback controls, upload UX and visual presentation. The backend owns decoding, feature extraction, model inference and long-running jobs.

## Android client

Use Kotlin and Jetpack Compose. Keep presentation, domain and data layers separate:
- presentation: Compose screens and ViewModels;
- domain: use cases and client-side models;
- data: API client, upload handling and repositories.

Use a background-friendly upload flow and never block the UI thread during file IO or playback preparation.

## Python service

FastAPI exposes versioned endpoints and validates incoming requests. Long-running analysis must be executed as background jobs rather than held inside a single HTTP request.

Initial API contract direction:
- `GET /health` — service health.
- `POST /v1/tracks` — upload an authorised audio file and create a track resource (planned).
- `POST /v1/analyses` — enqueue analysis for a track (planned).
- `GET /v1/analyses/{analysis_id}` — retrieve job status and available results (planned).

## Analysis pipeline

Build incrementally:
1. Decode and validate audio; record duration, sample rate and channel count.
2. Compute tempo and beat/onset candidates.
3. Estimate key/chroma and loudness/dynamics.
4. Segment broad structural sections.
5. Separate stems when the model is available.
6. Analyse individual stems for rhythmic and tonal features.
7. Generate explanations tied to measurable evidence.

Treat BPM/key/section outputs as estimates. Preserve model/version metadata and confidence where possible. Exact source instruments, plugins and MIDI cannot generally be recovered uniquely from a mixed master.

## Data and operations

Use PostgreSQL for users, tracks, analysis jobs and structured results when persistence is introduced. Store large audio/stem objects in object storage, not database rows. Use a queue/worker system (for example Redis-backed workers) for expensive inference. Add authentication, quotas, retention and deletion policies before exposing uploads publicly.

## Source rights

Only process files supplied by the user or sources for which the user has appropriate rights and access. A pasted YouTube URL is not permission to rip or bypass protections.
