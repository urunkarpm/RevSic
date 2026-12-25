# Tempo and beat reference evaluation

RevSic needs measured performance on real music, not only synthetic pulse tests. This
harness compares exported local-analysis JSON against manually verified annotations.
It deliberately ships no copyrighted audio and does not download tracks.

## Prepare a private evaluation set

1. Use audio you own, have permission to evaluate, or can lawfully access.
2. Annotate the intended tactus BPM and beat timestamps in seconds. Record annotation
   provenance and uncertainty in your own private notes.
3. Run RevSic on each track. Open the completed result and choose **Export analysis JSON**.
   Save the `.revsic.json` file into a `predictions/` folder beside your manifest.
4. Add one manifest case per track, pointing `prediction_file` at that exported file.

Example:

```json
{
  "schema_version": 1,
  "cases": [{
    "id": "house-reference-01",
    "prediction_file": "predictions/house-reference-01.json",
    "reference_bpm": 124,
    "reference_beats_seconds": [0.48, 0.964, 1.448, 1.932]
  }]
}
```

The app export includes `tempo_bpm` and the actual `beat_times_seconds` array required
by the evaluator, along with derived audio metadata and other analysis measurements.
It contains no source audio or embedded audio payload. Keep exports private if their
filenames or measurements are sensitive.

Beat arrays must be sorted timestamps in seconds. Reference BPM represents the
annotator's chosen tactus, not merely any mathematically related half/double tempo.
Keep source, annotation method, annotator and confidence in a separate private record;
do not put licensed source metadata in public commits.

## Run

From the repository root:

```bash
python tools/revsic_eval.py /path/to/private-evaluation/manifest.json
python tools/revsic_eval.py /path/to/private-evaluation/manifest.json --tolerance-ms 70 --output report.json
```

Default beat matching tolerance is 70 ms. Matching is one-to-one: a predicted beat
cannot match multiple reference beats. Reports include precision, recall, F1 and mean
absolute timing error for matched beats.

Tempo reports include strict absolute percentage error and octave-corrected percentage
error. The latter is diagnostic only: it reveals a near half/double-time result but
does not count an octave mistake as a correct tactus. A missing BPM is a miss, not a
success; it is excluded from mean numeric error and remains visible per track.

## Evaluation scope and limitations

The current local analyser emits one global tempo and a candidate beat grid. It does
not emit tempo segments, so this harness rejects segment annotations rather than
pretending to score tempo changes. Beat F1 is meaningful only when reference annotations
use a consistent beat definition and cover the same audio interval.

Build a diverse private set: four-on-the-floor electronic, breakbeat, hip-hop, Indian
film/Bollywood arrangements, rock, acoustic/live recordings, sparse percussion and
tracks with tempo changes. Report by style and difficulty; one aggregate score can hide
systematic failures. Keep the set private unless every recording and annotation is
cleared for redistribution.

The Android export is initiated by the user through the system document picker;
RevSic does not upload the result. Beat timestamps are estimates from the mixed master,
not manually verified ground truth.

This evaluation tool does not change Android runtime, audio intake or offline-first
architecture.
