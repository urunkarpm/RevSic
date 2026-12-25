# RevSic architecture

## Product mode

RevSic is offline-first. Selecting and analysing audio does not require a server, account or internet connection. Cloud analysis is an optional future capability.

## Local Android flow

```text
Kotlin / Jetpack Compose
          |
       Content URI
          |
 Android MediaExtractor / MediaCodec
          |
      temporary PCM
          |
 Chaquopy embedded Python runtime
          |
 standard-library DSP analysis
          |
   local result contract
          |
 app-private analysis history
```

The app decodes user-selected audio through Android platform codecs. PCM is written to a temporary app-cache file, analysed by the embedded Python module, and deleted in a finally block. History stores results only, not source audio.

The Python module has no third-party runtime dependencies. It calculates RMS and a 10 ms energy envelope, estimates tempo hypotheses from normalized onset-envelope autocorrelation, and samples windowed FFT spectra for spectral centroid and chroma-based key estimation. It samples at most 120 spectral windows. A shared feature helper also converts the RMS envelope into non-overlapping 5-second energy windows with absolute dBFS and relative-to-track-peak levels, retaining the final partial window. These are measured dynamics, not inferred musical sections or instrument identities. This is a first-pass local DSP implementation, not feature-equivalent to the cloud librosa pipeline.

Chaquopy bundles Python 3.11 for arm64-v8a phones and x86_64 emulators. The embedded interpreter increases APK size.

## Local persistence and lifecycle

The latest 100 terminal analysis records (completed, failed or cancelled) are stored in app-private JSON. WorkManager owns each local analysis request, including its persisted input URI, queued/running state, progress and cancellation. Terminal states are copied into the app's history before WorkManager retention can prune them; per-job metadata is removed or pruned when no longer needed. The worker runs as a foreground data-sync task with a low-priority notification, and exposes decoding, signal-analysis and save stages. Jobs survive activity and process recreation; Android may still stop work under force-stop, device shutdown, storage pressure or platform restrictions. The user must grant persistable read access to the selected document.

Decoded PCM is temporary and deleted in a finally block. Startup cleanup removes only PCM files older than 24 hours so it cannot delete another active worker's buffer. Results survive process restarts but are removed when app data is cleared or the app is uninstalled. Cancellation is cooperative during decoding; the embedded Python DSP call is synchronous and may not stop until that call returns.

## Optional cloud path

FastAPI + Python remains available for future opt-in cloud processing and heavier models. The app does not call it by default. Cloud mode must require explicit user choice, HTTPS, authentication, quotas and defined retention/deletion.

## Analysis contract and limitations

Tempo estimation reports up to three normalized-autocorrelation hypotheses. Its score is not a calibrated probability; when strong half-time/double-time candidates are too close, the primary BPM and beat grid are withheld rather than presenting false precision. The energy timeline is genre-agnostic: it reports changes in measured signal level without classifying sections, instruments or production techniques. Downstream genre-aware interpretation must be layered on top of these shared measurements and clearly distinguish evidence from inference.

Results include duration, sample rate, channels, tempo estimate and competing tempo hypotheses with a normalized correlation score, candidate beat timestamps, estimated key/confidence, mean spectral centroid, RMS loudness and a 5-second RMS energy timeline. Local and cloud algorithms differ and should not be assumed numerically identical. These are estimates from the mixed master, not recovered MIDI, samples, plugins or DAW sessions.

## Audio formats and rights

The picker accepts WAV, MP3, FLAC, M4A and OGG. Actual decoding depends on device codec availability. Only process user-supplied or otherwise authorised sources. A YouTube URL is not permission to rip or bypass protections.
