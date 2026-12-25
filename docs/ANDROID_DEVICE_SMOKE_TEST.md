# RevSic Android device smoke test

This checklist covers the platform path that JVM/Robolectric tests intentionally mock:
Storage Access Framework URI access → MediaExtractor/MediaCodec PCM decode → Chaquopy DSP → persisted analysis history.

## Setup

- Use a physical Android device where the app can be installed and launched.
- Prepare short, known-good audio samples in WAV, MP3, FLAC, M4A, and OGG where supported.
- Keep one sample between 1 second and 15 minutes and below the 50 MB source limit.
- Include one corrupt/renamed audio file and one non-audio document for negative cases.
- Use files opened from both local device storage and a cloud/document provider if available.

## Happy path

- [ ] Select a supported audio file through the system document picker.
- [ ] Confirm analysis starts and progress stages advance without freezing the UI.
- [ ] Confirm the foreground notification appears while analysis is running.
- [ ] Confirm the analysis completes and the result screen opens.
- [ ] Confirm duration, sample rate, channels, tempo, key estimate, energy timeline, and sound-balance data are populated.
- [ ] Navigate away and back; confirm the completed result remains available.
- [ ] Force-stop and relaunch the app; confirm history still restores the result.
- [ ] Confirm temporary `.pcm` files are not left in the app cache after success.

## Failure and recovery

- [ ] Select a corrupt or unsupported audio file; confirm a readable error is shown and the app remains usable.
- [ ] Select a non-audio document; confirm the no-audio-track error is shown.
- [ ] Start analysis from a cloud provider, revoke access or make the source unavailable, then retry; confirm the user is asked to select the file again.
- [ ] Cancel an active analysis; confirm it reaches a cancelled state and does not later appear as completed.
- [ ] Relaunch after cancellation; confirm history shows the correct terminal state.
- [ ] Select a file over the supported size/duration limit; confirm validation prevents an unsafe decode.
- [ ] Confirm temporary `.pcm` files are removed after decode/analysis failure and cancellation.

## Device and lifecycle coverage

- [ ] Repeat one successful analysis with the screen locked.
- [ ] Background the app during analysis, then return; confirm progress/result state reattaches.
- [ ] Repeat on the oldest supported Android API level and a current Android release.
- [ ] Repeat with at least one mono and one stereo source.
- [ ] Confirm no crash, ANR, stuck foreground notification, or duplicate history entry.

## Record the result

Record device model, Android version, app commit SHA, sample format/source, pass/fail for each section, and relevant Logcat errors. Do not mark the real-media pipeline validated until the happy path and failure/recovery cases have been exercised on-device.
