import unittest

from revsic_local.insights import build_music_insights


def energy(values):
    return [
        {"start_seconds": index * 5, "end_seconds": (index + 1) * 5,
         "relative_db": value}
        for index, value in enumerate(values)
    ]


def profiles(count, *, bass=0.25, body=0.35, presence=0.25, air=0.15, activity=0.08):
    return [
        {"start_seconds": index * 5, "end_seconds": (index + 1) * 5,
         "bass_share": bass, "body_share": body, "presence_share": presence,
         "air_share": air, "rhythmic_activity": activity}
        for index in range(count)
    ]


class MusicInsightTests(unittest.TestCase):
    def test_detects_sustained_level_rise_only_with_enough_windows(self):
        result = build_music_insights(energy([-8, -8, -7, -3, -2, -1]), [], None, None, 0.0)
        self.assertTrue(any(item["title"] == "The measured level rises toward the end" for item in result))
        short = build_music_insights(energy([-8, -3, -1]), [], None, None, 0.0)
        self.assertFalse(any(item["category"] == "Dynamics" for item in short))

    def test_reports_relative_frequency_balance_without_instrument_claims(self):
        result = build_music_insights([], profiles(8, bass=0.5), None, None, 0.0)
        low = next(item for item in result if item["category"] == "Tonal balance")
        self.assertIn("50%", low["detail"])
        self.assertIn("not proof of a bass guitar", low["detail"].lower())
        self.assertIn("or kick drum", low["detail"].lower())

    def test_detects_a_change_in_low_frequency_share(self):
        timeline = profiles(9, bass=0.2)[:3] + profiles(9, bass=0.5)[3:]
        result = build_music_insights([], timeline, None, None, 0.0)
        self.assertTrue(any(item["category"] == "Tonal movement" for item in result))

    def test_ignores_sparse_invalid_and_non_numeric_measurements(self):
        malformed_energy = [
            {"relative_db": None, "start_seconds": 0, "end_seconds": 5},
            {"relative_db": "loud", "start_seconds": 5, "end_seconds": 10},
            None,
        ]
        malformed_profiles = [
            {"bass_share": float("nan"), "body_share": 0.3, "presence_share": 0.2,
             "air_share": 0.2, "rhythmic_activity": 0.1, "start_seconds": 0, "end_seconds": 5},
            {"bass_share": 0.5, "body_share": None, "presence_share": 0.2,
             "air_share": 0.2, "rhythmic_activity": 0.1, "start_seconds": 0, "end_seconds": 5},
        ]
        self.assertEqual([], build_music_insights(malformed_energy, malformed_profiles, None, None, 0.0))
        self.assertEqual([], build_music_insights([], [], float("nan"), float("inf"), None))

    def test_tempo_observation_requires_valid_range_and_confidence(self):
        valid = build_music_insights([], [], None, 128, 0.8)
        self.assertEqual("The strongest pulse estimate is fast-moving", valid[0]["title"])
        for bpm, confidence in [(0, 0.8), (500, 0.8), (120, float("nan")), (120, 0.1)]:
            self.assertEqual([], build_music_insights([], [], None, bpm, confidence))

    def test_missing_collections_and_boolean_measurements_are_ignored(self):
        self.assertEqual([], build_music_insights(None, None, None, None, None))
        boolean_energy = [
            {"start_seconds": 0, "end_seconds": 5, "relative_db": True}
        ] * 8
        boolean_profiles = [
            {"start_seconds": 0, "end_seconds": 5, "bass_share": True,
             "body_share": 0.2, "presence_share": 0.2, "air_share": 0.2,
             "rhythmic_activity": 0.1}
        ] * 8
        self.assertEqual(
            [],
            build_music_insights(boolean_energy, boolean_profiles, None, None, None),
        )

    def test_confidence_is_bounded_and_output_is_limited(self):
        result = build_music_insights(
            energy([-15, -5, -10, -1, -12, 0, -14, -2, -16]),
            profiles(9, bass=0.48, activity=0.2), 3600, 132, 0.8,
        )
        self.assertLessEqual(len(result), 6)
        self.assertTrue(all(0.0 <= item["confidence"] <= 1.0 for item in result))
        self.assertTrue(all("probability" not in item for item in result))


if __name__ == "__main__":
    unittest.main()
