# Stem separation quality gate

## Product objective

RevSic must produce stems that are useful to listen to and work with, not merely files with different instrument labels. The current complaint (muffled bass and musical material leaking into the bass stem) is a release-blocking quality defect. Do not expand the visible stem list or call a stem "isolated" until it passes the gates below.

## Current baseline

- Engine: jPaauwe/demucs-android, HTDemucs v4, six outputs: drums, bass, other, vocals, guitar and piano.
- Treat bass, drums, vocals and residual/other as the stable baseline groups. Guitar and piano remain experimental.
- Preserve the original source and the exact current model output for A/B comparisons. Never overwrite baseline stems during refinement.
- Do not add EQ, gating, denoising or spectral subtraction as a cosmetic fix for model leakage. Such processing can make a stem sound thinner while hiding source material or damaging transients.

## Candidate research and licensing gate

### DeFormer (12 instrument-family stems)

Official repository: https://github.com/facebookresearch/DeFormer

- Produces drums, bass, vocals, piano, acoustic guitar, electric guitar, wind, pitched percussion, keys, sitar, SFX and strings.
- Official release reports cSDR on both a held-out internal set and MoisesDB. The public MoisesDB results show useful broad-stem bass scores, but weaker and variable scores for several fine-grained instrument classes. Published numbers are research results, not guarantees for RevSic tracks.
- Checkpoint sizes are 46.0M parameters (S), 152.5M (M), and 155.8M (paper variants).
- The official project states CC-BY-NC 4.0. This is not cleared for a commercial product. Do not bundle, distribute, or integrate its code or weights in RevSic unless a suitable commercial licence is obtained and reviewed.
- The released evaluation environment uses Python 3.12, PyTorch 2.15 and an NVIDIA H100 80GB GPU. This is not evidence of Android/on-device viability.

### BS-RoFormer SW ONNX

Model card: https://huggingface.co/koidn/bs-roformer-sw-onnx

- Six outputs: bass, drums, other, vocals, guitar and piano.
- The published ONNX graph is about 709 MB, float32, 174.7M parameters; its reported CPU example is much slower than real time and can have high memory use.
- The model card marks the licence as unknown and documents uncertain original checkpoint provenance. Do not ship or distribute these weights until provenance and commercial redistribution rights are resolved.
- ONNX export parity only establishes parity with its source implementation; it does not prove clean separation or Android performance.

### Query-based / specialist extraction

- Banquet demonstrates query-conditioned extraction for narrower instrument classes, including reeds and organs, but the published inference instructions use CUDA and a high-memory GPU. It is a research candidate, not a drop-in Android engine.
- A multi-model cascade can compound artifacts and leakage. Do not run a second model on every stem by default. First prove that the target-specific pass improves the target without damaging the residual or recombined mix.
- A presence classifier may suggest which instruments are likely present; classification is not separation and must never create a fader for a source that has not actually been extracted.

## Benchmark protocol

Build a reproducible, rights-cleared evaluation set with paired mixture and reference stems. Keep train/validation/test artists disjoint. Include electronic, hip-hop, rock, acoustic, orchestral/classical and jazz; dense and sparse arrangements; live-like recordings; distorted bass; sub-bass and synth bass; kick/bass overlap; sustained bass notes; syncopated lines; vocals and instrumental tracks. Include cases where a target instrument is absent.

For every candidate, use identical source files, sample rate, channel layout, loudness and inference settings. Pin model/checkpoint hashes, source commit, runtime version and preprocessing configuration. Record failures and missing outputs; never silently skip a failed track.

### Objective metrics

Report per stem and per genre, not just one aggregate:

- cSDR / SDR using a pinned, documented implementation.
- SI-SDR and SI-SIR where valid, to distinguish target distortion from interference.
- Target-to-interference ratio and residual/reconstruction error.
- Bass-specific low-frequency target preservation, harmonic preservation and transient preservation, measured against the reference stem.
- Stem loudness and spectral balance only as diagnostics, not as separation-quality scores.
- Original-mixture reconstruction error when summing stems, with explicit accounting for model scaling and alignment.

Metrics must be computed on aligned, sample-rate-matched signals. Report median, quartiles and failure counts. Do not compare scores from different datasets or metric implementations as if they were directly interchangeable.

### Listening protocol

- Blind, loudness-matched A/B between baseline and candidate.
- At minimum listen to bass-only, drums-only, bass + drums, other-only, full recombination and the original.
- Rate bass clarity, unrelated musical leakage, missing bass notes, warbling, pumping, pre-echo, transient smearing and musical usefulness.
- Include expert listeners and ordinary musicians; randomise candidate order. Keep the original available throughout.
- A visually attractive spectrogram or a high classifier confidence is not a substitute for listening.

## Promotion gates

A candidate may replace the baseline only when all are true:

1. Commercial licence, checkpoint provenance, redistribution rights and dependency licences are cleared.
2. On the held-out corpus, bass cSDR improves by at least 1.0 dB median over the current baseline, with no material regression in drums/vocals or the recombined mix. Report per-genre results so an improvement on one genre cannot hide regressions elsewhere.
3. In blind, loudness-matched listening, the candidate is preferred for bass isolation on at least 70% of valid comparisons, with no increase in severe artifacts. Publish the sample count and confidence interval.
4. No missing, clipped, NaN, silent or malformed stem outputs; deterministic preprocessing and reproducible model hashes.
5. Android validation passes on the supported device matrix: low-memory and mid-range devices, supported ABIs, cold/warm runs, long tracks, cancellation, backgrounding, thermal soak, storage exhaustion and interrupted model download.
6. The app can fall back safely to the known-good engine and clearly identifies which engine/model generated each stem.

If no candidate passes, retain the existing engine as a labelled baseline and explain its limitations. Do not market the output as clean separation.

## Android engineering gates

- Keep inference offline after an explicitly disclosed model download.
- Verify every model with SHA-256 and pin immutable versions; show download size and storage requirements.
- Check available memory and storage before inference; use bounded chunking/overlap, one inference job at a time, cancellation and cleanup.
- Do not force GPU execution. Probe device capabilities and test CPU fallback; never silently crash or return partial files.
- Persist model ID, version, hash, preprocessing, sample rate, channel layout, engine version and per-stem status in the manifest.
- Write outputs to a temporary directory, validate all stems, then atomically promote the completed directory. On failure/cancel, clean temporary files and retain the original track.
- Do not expose an instrument fader unless the selected model produced that stem successfully.

## Delivery sequence

1. Freeze and capture the current HTDemucs output as the baseline.
2. Create the rights-cleared benchmark manifest and metric runner; run baseline before evaluating candidates.
3. Resolve licensing/provenance for candidate models before downloading or integrating their weights.
4. Benchmark candidate inference on a workstation first; only candidates that pass quality and licensing gates proceed to Android profiling.
5. Add a model adapter and model-selection metadata without changing the default engine.
6. Run the Android device matrix and blind listening review.
7. Promote a new default only after all gates pass. Keep the prior model available for rollback.

## Research references

- DeFormer official release and evaluation: https://github.com/facebookresearch/DeFormer
- DeFormer project page: https://facebookresearch.github.io/DeFormer/
- BS-RoFormer SW ONNX model card and provenance notes: https://huggingface.co/koidn/bs-roformer-sw-onnx
- Banquet query-conditioned separation: https://github.com/kwatcharasupat/query-bandit
- MVSep model and benchmark overview: https://mvsep.com/algorithms
