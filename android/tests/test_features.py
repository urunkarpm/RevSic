"""Tests for local, genre-agnostic feature extraction and tempo stress cases."""
import math
import random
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

    @staticmethod
    def groove(bpm=120, seconds=32, phase=17, *, swing=False, missing_every=None, noise=0.0):
        envelope = [0.01] * (seconds * 100)
        randomizer = random.Random(7)
        beat_seconds = 60.0 / bpm
        beat = 0
        cursor = phase / 100.0
        while cursor < seconds:
            if missing_every is None or (beat + 1) % missing_every:
                index = round(cursor * 100)
                if index < len(envelope):
                    amplitude = (0.9, 0.35, 0.75, 0.4)[beat % 4]
                    envelope[index] = amplitude
                    if index + 1 < len(envelope):
                        envelope[index + 1] = amplitude * 0.4
            if swing:
                # A swung off-beat event sits late in the beat subdivision.
                index = round((cursor + beat_seconds * 0.67) * 100)
                if index < len(envelope):
                    envelope[index] = max(envelope[index], 0.32)
            cursor += beat_seconds
            beat += 1
        if noise:
            envelope = [max(0.0, value + randomizer.random() * noise) for value in envelope]
        return envelope

    def test_recovers_regular_120_bpm_as_competing_octave_hypotheses(self):
        estimate = estimate_tempo_candidates(self.pulse_train(120))
        self.assertIsNone(estimate["tempo_bpm"])
        self.assertGreaterEqual(estimate["confidence"], 0.1)
        self.assertTrue(any(abs(item["bpm"] - 120.0) < 2.1 for item in estimate["candidates"]))
        self.assertEqual([], estimate["beat_times_seconds"])

    def test_returns_stable_non_octave_ambiguous_90_bpm_estimate(self):
        estimate = estimate_tempo_candidates(self.pulse_train(90))
        self.assertTrue(estimate["candidates"])
        self.assertLessEqual(len(estimate["candidates"]), 3)
        self.assertTrue(all(0.0 <= item["score"] <= 1.0 for item in estimate["candidates"]))
        self.assertIsNotNone(estimate["tempo_bpm"])
        self.assertAlmostEqual(90.0, estimate["tempo_bpm"], delta=2.1)

    def test_syncopated_swung_groove_does_not_claim_half_time_as_certain(self):
        estimate = estimate_tempo_candidates(self.groove(120, swing=True))
        self.assertIsNone(estimate["tempo_bpm"])
        self.assertEqual([], estimate["beat_times_seconds"])
        self.assertTrue(any(58.0 <= item["bpm"] <= 62.0 for item in estimate["candidates"]))
        self.assertTrue(any(118.0 <= item["bpm"] <= 122.0 for item in estimate["candidates"]))

    def test_sparse_groove_with_missing_beats_keeps_tempo_hypothesis(self):
        estimate = estimate_tempo_candidates(self.groove(100, missing_every=4))
        self.assertTrue(estimate["candidates"])
        self.assertTrue(any(abs(item["bpm"] - 100.0) < 2.1 for item in estimate["candidates"]))

    def test_noisy_swung_groove_reports_octave_ambiguity(self):
        estimate = estimate_tempo_candidates(self.groove(128, swing=True, noise=0.01))
        self.assertIsNone(estimate["tempo_bpm"])
        self.assertEqual([], estimate["beat_times_seconds"])

    def test_tempo_change_does_not_create_a_confident_single_global_tempo(self):
        first = self.pulse_train(100, seconds=16, phase=17)
        second = self.pulse_train(120, seconds=16, phase=0)
        estimate = estimate_tempo_candidates(first + second)
        self.assertIsNone(estimate["tempo_bpm"])
        self.assertEqual([], estimate["beat_times_seconds"])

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
