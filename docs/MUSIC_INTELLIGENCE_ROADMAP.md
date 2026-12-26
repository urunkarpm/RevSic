# RevSic music intelligence roadmap

This roadmap is the implementation contract for the four product phases. The local Android path remains offline-first and dependency-free until a measured benchmark justifies a dependency.

## Reliability rules

- A numeric score is not a probability unless calibrated against a representative labelled corpus.
- Every metric must document its signal, time resolution, valid range, failure mode and interpretation limits.
- Missing or invalid measurements are represented as unavailable, never silently converted to zero.
- Analysis must be deterministic for identical PCM and configuration.
- Bound work and memory for the 15-minute input limit; reject malformed PCM metadata and non-finite intermediates.
- New interpretations are not exposed in the UI until synthetic tests, labelled-audio evaluation and Android integration checks pass.
- Keep raw source audio and temporary PCM out of history and exported reports unless the user explicitly chooses otherwise.

## Phase 1 — trustworthy signal foundations

1. Replace the positive-RMS-difference onset proxy with windowed spectral-flux / multi-band onset strength, preserving the existing estimator as a baseline for comparison.
2. Estimate tempo locally as well as globally; retain competing half/double-time hypotheses and only create a beat grid when phase and continuity checks pass.
3. Estimate tuning before chroma quantisation; report ranked tonal-centre candidates and local stability instead of a single unqualified global key.
4. Calibrate confidence using genre- and density-stratified labelled audio. Never label a heuristic score as a probability.
5. Validate against sparse intros, syncopation, swing, tempo changes, detuned material, dense mixes, silence and non-musical audio.

**Acceptance:** tempo/beat and key metrics are reported on a versioned evaluation manifest; regressions are caught by tests; UI copy tells the user what to inspect next when no stable estimate exists.

## Phase 2 — arrangement understanding

1. Build a self-similarity representation from time-local harmonic and spectral features.
2. Detect novelty/change points with minimum-duration and adaptive-threshold safeguards.
3. Match repeated passages while excluding trivial adjacent/overlapping matches.
4. Align boundaries and matches to real timestamps; describe them conservatively as changes, returns and variations.
5. Expose a navigable arrangement timeline only after precision/recall evaluation.

**Acceptance:** labelled section-boundary and repeated-passage tests include precision, recall and F-measure; short/noisy tracks do not produce a wall of false sections.

## Phase 3 — production intelligence

1. Add standards-based K-weighted loudness, integrated LUFS, loudness range and true-peak estimation with documented gating and oversampling.
2. Add time-varying frequency balance, stereo width, left/right balance, correlation and mono-compatibility measurements.
3. Separate measured facts from mix interpretations; use evidence-linked observations and avoid universal "good/bad mix" scores.
4. Cross-check meters against trusted reference implementations and generated test signals.

**Acceptance:** numerical tolerances are specified per metric and validated on reference signals; channel-layout and sample-rate edge cases are covered; no metric is called LUFS/true-peak unless it follows the relevant measurement method.

## Phase 4 — musician workflow

1. Add user-selected reference-track A/B comparison with loudness matching and section alignment.
2. Add timestamped listening tasks and clickable timeline markers.
3. Generate a shareable analysis report with metric definitions, limitations and source-file metadata only.
4. Add export/import versioning so old analysis records remain readable.

**Acceptance:** comparison is level-matched, user-controlled and privacy-preserving; reports are reproducible, accessible and never imply source separation or recovered DAW data.

## Evaluation matrix

Maintain synthetic fixtures plus a rights-cleared, human-annotated corpus spanning electronic, hip-hop, rock, acoustic, classical and jazz; vocal/instrumental; sparse/dense; swung/syncopated; steady/changing tempo; stable/changing key; and varied mastering levels.

Track tempo absolute error and octave-corrected error separately; beat precision/recall/F1 and timing error; key accuracy and calibration; boundary precision/recall/F1; repeated-passage precision; loudness/true-peak tolerance; stereo metric tolerance; and task completion in musician usability sessions.

## Dependency decision

Keep the on-device Python standard-library implementation as the reference baseline. Benchmark Essentia and librosa before any integration. Essentia's AGPLv3/proprietary licensing and Android binary footprint require explicit legal and technical review; no dependency is adopted merely to make the feature list look larger.
