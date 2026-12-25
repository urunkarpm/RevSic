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

The Python module has no third-party runtime dependencies. It calculates RMS and a 10 ms energy envelope, estimates tempo from onset-envelope autocorrelation, and samples windowed FFT spectra for spectral centroid and chroma-based key estimation. It samples at most 120 spectral windows. This is a first-pass local DSP implementation, not feature-equivalent to the cloud librosa pipeline.

Chaquopy bundles Python 3.11 for arm64-v8a phones and x86_64 emulators. The embedded interpreter increases APK size.

## Local persistence and lifecycle

The latest 100 jobs are stored in app-private JSON, including queued/running/terminal status and stage. WorkManager schedules each analysis as unique work and runs it as a foreground worker with an ongoing notification. Android WorkManager persists its scheduling state and can reschedule interrupted work after process death or reboot. The UI reloads job history and reconnects to the first queued/running job on launch. Cancellation cancels the unique work and persists a cancelled state.

The UI reports actual coarse stages (queued, decoding, analysing, completed); it deliberately does not show a percentage because the current decoder and DSP do not expose reliable fractional progress. Temporary PCM is removed in a finally block, with a 24-hour stale-file cleanup as a safety net. History is removed when app data is cleared or the app is uninstalled. Physical-device testing is still required for URI grant persistence, OEM background restrictions and long-running foreground-worker behaviour.

## Optional cloud path

FastAPI + Python remains available for future opt-in cloud processing and heavier models. The app does not call it by default. Cloud mode must require explicit user choice, HTTPS, authentication, quotas and defined retention/deletion.

## Analysis contract and limitations

Results include duration, sample rate, channels, tempo estimate, candidate beat timestamps, estimated key/confidence, mean spectral centroid and RMS loudness. Local and cloud algorithms differ and should not be assumed numerically identical. These are estimates from the mixed master, not recovered MIDI, samples, plugins or DAW sessions.

## Audio formats and rights

The picker accepts WAV, MP3, FLAC, M4A and OGG. Actual decoding depends on device codec availability. Only process user-supplied or otherwise authorised sources. A YouTube URL is not permission to rip or bypass protections.
