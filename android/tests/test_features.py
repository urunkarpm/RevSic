"""Tests for the local, genre-agnostic feature extraction helpers."""
import math
import unittest

from revsic_local.features import build_energy_timeline


class EnergyTimelineTests(unittest.TestCase):
    def test_returns_fixed_windows_and_keeps_final_partial_window(self):
        envelope = [0.5] * 500 + [0.25] * 250
        timeline = build_energy_timeline(envelope)

        self.assertEqual(2, len(timeline))
        self.assertEqual(0.0, timeline[0]["start_seconds"])
        self.assertEqual(5.0, timeline[0]["end_seconds"])
        self.assertEqual(5.0, timeline[1]["start_seconds"])
        self.assertEqual(7.5, timeline[1]["end_seconds"])
        self.assertEqual(0.0, timeline[0]["relative_db"])
        self.assertAlmostEqual(-6.02, timeline[1]["relative_db"], places=2)

    def test_reports_absolute_level_in_dbfs(self):
        timeline = build_energy_timeline([0.5] * 500)
        self.assertAlmostEqual(20.0 * math.log10(0.5), timeline[0]["level_dbfs"], places=2)

    def test_silence_is_finite_and_relative_to_silence(self):
        timeline = build_energy_timeline([0.0] * 501)
        self.assertEqual(2, len(timeline))
        for point in timeline:
            self.assertTrue(math.isfinite(point["level_dbfs"]))
            self.assertEqual(0.0, point["relative_db"])

    def test_empty_envelope_returns_no_windows(self):
        self.assertEqual([], build_energy_timeline([]))

    def test_rejects_invalid_window_size(self):
        with self.assertRaises(ValueError):
            build_energy_timeline([0.1], window_seconds=0)

    def test_rejects_non_finite_or_negative_values(self):
        for values in ([-0.1], [float("nan")], [float("inf")]):
            with self.subTest(values=values), self.assertRaises(ValueError):
                build_energy_timeline(values)


if __name__ == "__main__":
    unittest.main()
