"""Evaluate exported RevSic analysis JSON against manually verified references."""
from __future__ import annotations
import argparse
import json
import math
from pathlib import Path
from statistics import mean


def _finite_number(value, label):
    if isinstance(value, bool) or not isinstance(value, (int, float)) or not math.isfinite(value):
        raise ValueError(f"{label} must be a finite number")
    return float(value)


def _beats(values, label):
    if not isinstance(values, list):
        raise ValueError(f"{label} must be an array")
    beats = [_finite_number(value, f"{label}[{i}]") for i, value in enumerate(values)]
    if any(value < 0 for value in beats) or beats != sorted(beats):
        raise ValueError(f"{label} must be non-negative and sorted")
    return beats


def beat_metrics(reference, estimated, tolerance_seconds=0.07):
    """Greedy one-to-one beat matching within a fixed timing tolerance."""
    reference = _beats(reference, "reference beats")
    estimated = _beats(estimated, "estimated beats")
    if tolerance_seconds <= 0:
        raise ValueError("tolerance_seconds must be positive")
    i = j = matches = 0
    errors = []
    while i < len(reference) and j < len(estimated):
        delta = estimated[j] - reference[i]
        if abs(delta) <= tolerance_seconds:
            matches += 1
            errors.append(abs(delta))
            i += 1
            j += 1
        elif delta < -tolerance_seconds:
            j += 1
        else:
            i += 1
    precision = matches / len(estimated) if estimated else 0.0
    recall = matches / len(reference) if reference else 0.0
    f1 = 2 * precision * recall / (precision + recall) if precision + recall else 0.0
    return {
        "reference_beats": len(reference), "estimated_beats": len(estimated),
        "matched_beats": matches, "precision": round(precision, 4),
        "recall": round(recall, 4), "f1": round(f1, 4),
        "mean_absolute_timing_error_ms": round(mean(errors) * 1000, 2) if errors else None,
        "tolerance_ms": round(tolerance_seconds * 1000, 1),
    }


def tempo_metrics(reference_bpm, estimated_bpm):
    reference = _finite_number(reference_bpm, "reference BPM")
    if reference <= 0:
        raise ValueError("reference BPM must be positive")
    if estimated_bpm is None:
        return {"estimated_bpm": None, "absolute_percentage_error": None,
                "octave_corrected_percentage_error": None, "within_2_percent": False}
    estimated = _finite_number(estimated_bpm, "estimated BPM")
    if estimated <= 0:
        raise ValueError("estimated BPM must be positive")
    raw = abs(estimated - reference) / reference * 100
    octave = min(abs(estimated * factor - reference) / reference * 100 for factor in (0.5, 1.0, 2.0))
    return {"estimated_bpm": round(estimated, 3),
            "absolute_percentage_error": round(raw, 3),
            "octave_corrected_percentage_error": round(octave, 3),
            "within_2_percent": raw <= 2.0}


def evaluate_case(case, manifest_dir, tolerance_seconds=0.07):
    name = case.get("id")
    if not isinstance(name, str) or not name.strip():
        raise ValueError("Each case requires a non-empty id")
    prediction_path = (manifest_dir / case["prediction_file"]).resolve()
    if manifest_dir.resolve() not in prediction_path.parents:
        raise ValueError(f"{name}: prediction_file must stay inside the manifest directory")
    prediction = json.loads(prediction_path.read_text(encoding="utf-8"))
    output = {"id": name}
    if "reference_bpm" in case:
        output["tempo"] = tempo_metrics(case["reference_bpm"], prediction.get("tempo_bpm"))
    if "reference_beats_seconds" in case:
        output["beats"] = beat_metrics(case["reference_beats_seconds"],
                                       prediction.get("beat_times_seconds", []), tolerance_seconds)
    if "reference_tempo_segments" in case:
        raise ValueError(f"{name}: tempo-segment scoring is not supported by the current global-tempo analyser")
    return output


def evaluate_manifest(manifest_path, tolerance_seconds=0.07):
    path = Path(manifest_path).resolve()
    manifest = json.loads(path.read_text(encoding="utf-8"))
    if manifest.get("schema_version") != 1 or not isinstance(manifest.get("cases"), list):
        raise ValueError("Manifest requires schema_version 1 and a cases array")
    if not manifest["cases"]:
        raise ValueError("Manifest contains no cases")
    results = [evaluate_case(case, path.parent, tolerance_seconds) for case in manifest["cases"]]
    tempo_rows = [row["tempo"] for row in results if "tempo" in row]
    beat_rows = [row["beats"] for row in results if "beats" in row]
    errors = [row["absolute_percentage_error"] for row in tempo_rows
              if row["absolute_percentage_error"] is not None]
    octave_errors = [row["octave_corrected_percentage_error"] for row in tempo_rows
                     if row["octave_corrected_percentage_error"] is not None]
    beat_errors = [row["mean_absolute_timing_error_ms"] for row in beat_rows
                   if row["mean_absolute_timing_error_ms"] is not None]
    summary = {
        "track_count": len(results), "tempo_track_count": len(tempo_rows),
        "tempo_within_2_percent_count": sum(row["within_2_percent"] for row in tempo_rows),
        "mean_tempo_absolute_percentage_error": round(mean(errors), 3) if errors else None,
        "mean_octave_corrected_percentage_error": round(mean(octave_errors), 3) if octave_errors else None,
        "beat_track_count": len(beat_rows),
        "mean_beat_f1": round(mean(row["f1"] for row in beat_rows), 4) if beat_rows else None,
        "mean_beat_timing_error_ms": round(mean(beat_errors), 2) if beat_errors else None,
    }
    return {"summary": summary, "tracks": results}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("manifest", type=Path, help="JSON reference manifest")
    parser.add_argument("--tolerance-ms", type=float, default=70.0)
    parser.add_argument("--output", type=Path, help="Optional JSON report path")
    args = parser.parse_args()
    if args.tolerance_ms <= 0:
        parser.error("--tolerance-ms must be positive")
    report = evaluate_manifest(args.manifest, args.tolerance_ms / 1000)
    rendered = json.dumps(report, indent=2)
    if args.output:
        args.output.write_text(rendered + "\n", encoding="utf-8")
    print(rendered)


if __name__ == "__main__":
    main()
