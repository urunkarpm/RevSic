# RevSic architecture

## High-level flow

```text
Kotlin / Jetpack Compose (Android)
              |
      lifecycle-aware UI state
              |
       AnalysisViewModel
              |
      AudioAnalysisRepository
              |
   bounded streaming multipart upload
              |
       FastAPI POST /v1/analyze
              |
       Python analysis function
              |
      librosa + NumPy features
              |
      validated typed result model
```

The API is the stable boundary. Android owns interaction, local file selection, upload lifecycle and presentation. Python owns decoding and audio feature extraction. Expensive inference must not run on the Android main thread.

## Android client

- **Presentation:** Jetpack Compose renders explicit Idle, Uploading, Success and Failure states. State collection is lifecycle-aware.
- **State holder:** `AnalysisViewModel` owns the analysis operation and exposes immutable StateFlow state. Cancellation cancels the coroutine and its underlying OkHttp call.
- **Data boundary:** `AudioAnalysisRepository` owns content-provider metadata, extension checks, streaming upload, HTTP timeouts and error translation.
- **Memory:** selected audio is streamed from ContentResolver to OkHttp in bounded chunks. The client enforces the 50 MB cap even when a content provider does not report file size.
- **Response validation:** JSON is converted to a typed `AnalysisResult`; missing or invalid required audio metadata is rejected. Unavailable estimates remain null and render as inconclusive/unavailable rather than fabricated zeros.
- **File access:** document-picker URI permission is persisted when the provider supports it; selection is saveable across Activity recreation.
- **Network configuration:** API URL is build-variant configurable with Gradle properties. Debug defaults to `http://10.0.2.2:8000`; cleartext is allowed only in the debug manifest. Release defaults to an HTTPS placeholder and must be configured with `-PREVSIC_API_BASE_URL=https://your-api-host`.
- **Timeouts:** connection, upload-write, response-read and whole-call timeouts are bounded. The user can cancel and retry failed requests.

The current API is synchronous and does not persist analysis jobs. If the app process is killed while the server is analysing, the operation is not resumable yet. Durable jobs and persisted track history are explicit future requirements, not capabilities to imply in the UI.

## Python service

FastAPI exposes versioned endpoints:
- `GET /health` — service health.
- `POST /v1/analyze` — accepts one multipart `file` upload (50 MB maximum) and returns first-pass audio features.
- Planned: persistent track and analysis resources with asynchronous job status/progress.

## First analysis pass

The librosa pipeline reports:
- duration, sample rate and channel count;
- tempo estimate and candidate beat timestamps;
- estimated key using mean chroma and rotated major/minor key profiles;
- mean spectral centroid (brightness proxy);
- RMS loudness in dBFS.

The estimates are computed from the mixed master. They do not recover the original MIDI, exact drum samples, synthesizer, plugin chain or DAW session. Confidence is limited, especially for short, noisy or heavily mastered material.

## Quality gates

- Backend: Ruff lint and pytest, including generated real WAV and FLAC uploads through the actual API.
- Android: JVM unit tests for response parsing, Android debug unit tests and debug APK compilation in GitHub Actions.
- Emulator and physical-device runtime tests are still required before a release. CI compilation alone does not prove device behaviour.

## Next engineering steps

1. Add repository/ViewModel tests for upload success, malformed responses, timeout, retry and cancellation.
2. Add Compose UI tests for picker, loading, error, retry, cancel and results states.
3. Move analysis to durable asynchronous jobs with progress and status recovery.
4. Add a track library and persistent analysis history only after auth, storage, retention and deletion contracts are defined.
5. Extend real decoder regression coverage to MP3, M4A and OGG.
6. Improve beat tracking, tempo ambiguity handling, key confidence and meter/groove analysis.
7. Add source separation, then per-stem analysis and evidence-linked arrangement explanations.

## Data and operations

Use PostgreSQL for users, tracks, analysis jobs and structured results when persistence is introduced. Store large audio/stem objects in object storage, not database rows. Use a queue/worker system for expensive inference. Add authentication, quotas, retention and deletion policies before exposing uploads publicly.

## Source rights

Only process files supplied by the user or sources for which the user has appropriate rights and access. A pasted YouTube URL is not permission to rip or bypass protections.
