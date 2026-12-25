import unittest

from revsic_local.insights import build_music_insights


class MusicInsightTests(unittest.TestCase):
    def test_detects_building_dynamics_from_energy_windows(self):
        energy = [
            {"start_seconds": i * 5, "end_seconds": (i + 1) * 5,
             "relative_db": value}
            for i, value in enumerate([-8, -7, -6, -3, -2, 0])
        ]
        insights = build_music_insights(energy, [], None, None, 0.0)
        self.assertTrue(any(item["title"] == "The track builds as it goes" for item in insights))

    def test_detects_low_end_weight_without_claiming_instrument_identity(self):
        profiles = [
            {"bass_share": 0.5, "body_share": 0.25, "presence_share": 0.15,
             "air_share": 0.1, "rhythmic_activity": 0.08}
            for _ in range(6)
        ]
        insights = build_music_insights([], profiles, None, None, 0.0)
        low_end = next(item for item in insights if item["category"] == "Tonal balance")
        self.assertIn("below 160 Hz", low_end["detail"])
        self.assertNotIn("bass guitar", low_end["detail"].lower())

    def test_rejects_noisy_missing_metrics_without_crashing(self):
        self.assertEqual([], build_music_insights([], [], None, None, 0.0))

    def test_confidence_is_bounded_and_output_is_limited(self):
        energy = [
            {"start_seconds": i * 5, "end_seconds": (i + 1) * 5,
             "relative_db": value}
            for i, value in enumerate([-15, -5, -10, -1, -12, 0, -14, -2, -16])
        ]
        profiles = [
            {"bass_share": 0.48, "body_share": 0.2, "presence_share": 0.2,
             "air_share": 0.12, "rhythmic_activity": 0.2}
            for _ in range(9)
        ]
        insights = build_music_insights(energy, profiles, 3600, 132, 0.8)
        self.assertLessEqual(len(insights), 6)
        self.assertTrue(all(0.0 <= item["confidence"] <= 1.0 for item in insights))


if __name__ == "__main__":
    unittest.main()
