# Stem Studio: separation engine integration

## Chosen first engine

RevSic pins jPaauwe/demucs-android as a Git submodule. It is a C++/JNI implementation of Demucs v4 and exposes six outputs: drums, bass, other, vocals, guitar and piano. RevSic's first musician-facing mix should expose the four broad, more defensible groups (vocals, drums, bass and other); guitar/piano remain experimental until listening tests justify surfacing them.

The model is not bundled in the app. The upstream v4.1.0 htdemucs_6s weights are about 55 MB and are MIT-licensed. A future model manager must download them over HTTPS to app-private storage, verify SHA-256 d2a1745f0744721f6b8ca5bf469b67c651ea5ed1b52998cab033b2158609d411, support retry/delete, and show the storage cost before download.

## Important device constraints

- The engine's published Android instructions target NDK r27, CMake 3.22.1, arm64-v8a and Android API 29+.
- The current RevSic app still declares minSdk 26 and builds arm64-v8a plus x86_64. This integration is therefore not considered device-ready until CI confirms both ABIs and the API floor is resolved. Do not silently remove x86_64 or raise minSdk without a compatibility decision.
- Upstream reports roughly 0.6 GB per concurrent inference segment. Start with one segment thread, inspect available memory, and never assume all devices can safely process a long track.
- GPU/Vulkan availability and thermal behavior vary. Keep CPU fallback and cancellation available.
- Separation is offline after model download. No audio is uploaded.

## Product truth

These are AI-estimated stems from a stereo mix, not original studio multitracks. Bleed and separation artifacts are expected. Do not promise an isolated flute, snare, or individual synth in this first pass. The first four controls are vocals, drums, bass and other.

## Playback contract

The next implementation layer must:
1. Decode the selected source to interleaved float32 PCM using the existing Android media decoder.
2. Run prepareInput and separate on a durable background worker, with cancellation and progress.
3. Persist output file paths and model version with the local analysis history; delete temporary PCM and allow users to delete generated stems.
4. Mix stems from one shared transport clock and one Android AudioTrack output. Read bounded PCM blocks from every WAV at the same frame cursor; do not use one independent player per stem.
5. Keep per-stem gain, mute and solo in the shared mixer. Validate PCM format, sample rate, channel count and frame count before playback.
6. Preserve the original mix for A/B. Validate synchronisation with generated impulse fixtures and physical-device listening under load.
7. Add tests for malformed outputs, cancellation, missing model, model checksum failure, file cleanup and playback state transitions.

## Current shared-mixer implementation notes

- All stems are streamed from disk in lockstep into one AudioTrack. Memory use is bounded by fixed PCM block buffers, not the duration of the track.
- The mixer sums matching stereo PCM16 frames and clamps output to PCM16 limits. Mute, solo and gain are applied before each block is written.
- Speed currently changes the AudioTrack playback rate, so speed and pitch move together. Independent pitch shifting is withheld until a proper time-stretch implementation can preserve synchronisation.
- Reverse uses pre-reversed WAV files and the same shared mixer clock.
- Reverb is attached to the shared AudioTrack audio session and remains device-effect dependent.
- This is a playback-synchronisation correction, not validation of Demucs separation fidelity. Real-device playback and blind listening remain mandatory release gates.

No APK is produced by this change.
