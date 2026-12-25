"""Tests for the local, genre-agnostic feature extraction helpers."""
import math
import unittest

from revsic_local.features import build_energy_timeline, estimate_tempo_candidates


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


class TempoEstimateTests(unittest.TestCase):
    @staticmethod
    def pulse_train(bpm, seconds=30, phase=17):
        envelope = [0.02] * (seconds * 100)
        interval = round(60 * 100 / bpm)
        for index in range(phase, len(envelope), interval):
            envelope[index] = 0.9
            if index + 1 < len(envelope):
                envelope[index + 1] = 0.35
        return envelope

    def test_recovers_regular_120_bpm_pulse(self):
        estimate = estimate_tempo_candidates(self.pulse_train(120))
        self.assertIsNone(estimate["tempo_bpm"])
        self.assertGreaterEqual(estimate["confidence"], 0.1)
        self.assertTrue(any(abs(item["bpm"] - 120.0) < 2.1 for item in estimate["candidates"]))
        self.assertEqual([], estimate["beat_times_seconds"])

    def test_returns_competing_hypotheses(self):
        estimate = estimate_tempo_candidates(self.pulse_train(90))
        self.assertTrue(estimate["candidates"])
        self.assertLessEqual(len(estimate["candidates"]), 3)
        self.assertTrue(all(0.0 <= item["score"] <= 1.0 for item in estimate["candidates"]))

    def test_silence_has_no_tempo_or_beats(self):
        estimate = estimate_tempo_candidates([0.0] * 5000)
        self.assertIsNone(estimate["tempo_bpm"])
        self.assertEqual([], estimate["beat_times_seconds"])

    def test_short_audio_is_inconclusive(self):
        estimate = estimate_tempo_candidates([0.1] * 200)
        self.assertIsNone(estimate["tempo_bpm"])
        self.assertEqual([], estimate["candidates"])

    def test_rejects_invalid_envelope(self):
        with self.assertRaises(ValueError):
            estimate_tempo_candidates([0.1, float("nan")])


if __name__ == "__main__":
    unittest.main()
