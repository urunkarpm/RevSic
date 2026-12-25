import json
import tempfile
import unittest
from pathlib import Path
from tools.revsic_eval import beat_metrics, evaluate_manifest, tempo_metrics


class TempoMetricsTests(unittest.TestCase):
    def test_exact_tempo(self):
        result = tempo_metrics(120, 120)
        self.assertEqual(0.0, result["absolute_percentage_error"])
        self.assertTrue(result["within_2_percent"])

    def test_octave_error_is_visible_but_separately_reported(self):
        result = tempo_metrics(120, 60)
        self.assertEqual(50.0, result["absolute_percentage_error"])
        self.assertEqual(0.0, result["octave_corrected_percentage_error"])
        self.assertFalse(result["within_2_percent"])

    def test_missing_tempo_is_not_counted_as_success(self):
        result = tempo_metrics(120, None)
        self.assertIsNone(result["absolute_percentage_error"])
        self.assertFalse(result["within_2_percent"])


class BeatMetricsTests(unittest.TestCase):
    def test_one_to_one_matching_and_timing_error(self):
        result = beat_metrics([1.0, 2.0, 3.0], [1.02, 2.04, 4.0], 0.07)
        self.assertEqual(2, result["matched_beats"])
        self.assertEqual(0.6667, result["precision"])
        self.assertEqual(0.6667, result["recall"])
        self.assertEqual(0.6667, result["f1"])
        self.assertEqual(30.0, result["mean_absolute_timing_error_ms"])

    def test_empty_prediction_has_zero_recall(self):
        result = beat_metrics([1.0, 2.0], [])
        self.assertEqual(0.0, result["recall"])
        self.assertEqual(0.0, result["f1"])

    def test_rejects_unsorted_reference(self):
        with self.assertRaises(ValueError):
            beat_metrics([2.0, 1.0], [1.0, 2.0])


class ManifestTests(unittest.TestCase):
    def test_evaluates_exported_analysis_json(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "prediction.json").write_text(json.dumps({
                "tempo_bpm": 100.0, "beat_times_seconds": [0.5, 1.1, 1.7]
            }), encoding="utf-8")
            path = root / "manifest.json"
            path.write_text(json.dumps({"schema_version": 1, "cases": [{
                "id": "test-track", "prediction_file": "prediction.json",
                "reference_bpm": 100.0, "reference_beats_seconds": [0.5, 1.1, 1.7]
            }]}), encoding="utf-8")
            report = evaluate_manifest(path)
            self.assertEqual(1, report["summary"]["track_count"])
            self.assertEqual(1.0, report["tracks"][0]["beats"]["f1"])

    def test_rejects_prediction_path_escape(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            outside = root.parent / "outside-revsic-test.json"
            outside.write_text("{}", encoding="utf-8")
            path = root / "manifest.json"
            path.write_text(json.dumps({"schema_version": 1, "cases": [{
                "id": "bad", "prediction_file": "../outside-revsic-test.json"
            }]}), encoding="utf-8")
            try:
                with self.assertRaises(ValueError):
                    evaluate_manifest(path)
            finally:
                outside.unlink()


if __name__ == "__main__":
    unittest.main()
