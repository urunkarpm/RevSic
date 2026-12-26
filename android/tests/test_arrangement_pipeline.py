import unittest

from revsic_local.analyzer import _arrangement_analysis


def frames(chroma_sequence):
    harmonic = []
    sound = []
    for index, chroma in enumerate(chroma_sequence):
        start = float(index * 5)
        harmonic.append({
            "start_seconds": start,
            "end_seconds": start + 5.0,
            "chroma": chroma,
        })
        sound.append({
            "start_seconds": start,
            "end_seconds": start + 5.0,
            "bass_share": 0.25,
            "body_share": 0.35,
            "presence_share": 0.25,
            "air_share": 0.15,
            "rhythmic_activity": 0.08,
        })
    return harmonic, sound


class ArrangementPipelineTests(unittest.TestCase):
    def test_finds_a_large_feature_transition_as_a_timed_candidate(self):
        first = [1.0] + [0.0] * 11
        second = [0.0, 0.0, 0.0, 0.0, 1.0] + [0.0] * 7
        harmonic, sound = frames([first] * 8 + [second] * 8)
        boundaries, _ = _arrangement_analysis(harmonic, sound)
        self.assertTrue(boundaries)
        self.assertTrue(any(35.0 <= item["time_seconds"] <= 45.0 for item in boundaries))
        self.assertTrue(all(0.0 <= item["novelty"] <= 1.0 for item in boundaries))

    def test_returns_are_mapped_to_valid_non_overlapping_timestamps(self):
        phrase = [
            [1.0, 0.0] + [0.0] * 10,
            [0.8, 0.2] + [0.0] * 10,
            [0.2, 0.8] + [0.0] * 10,
        ]
        filler = [0.0, 0.0, 0.0, 0.0, 1.0] + [0.0] * 7
        sequence = [phrase[0], phrase[1], phrase[2], filler, filler] + phrase
        harmonic, sound = frames(sequence)
        _, repetitions = _arrangement_analysis(harmonic, sound)
        self.assertTrue(repetitions)
        match = repetitions[0]
        self.assertLess(match["first_start_seconds"], match["first_end_seconds"])
        self.assertLess(match["second_start_seconds"], match["second_end_seconds"])
        self.assertGreaterEqual(match["second_start_seconds"], match["first_end_seconds"])
        self.assertTrue(0.0 <= match["similarity"] <= 1.0)

    def test_short_or_missing_inputs_return_no_structure_claims(self):
        self.assertEqual(([], []), _arrangement_analysis([], []))
        harmonic, sound = frames([[1.0] + [0.0] * 11] * 4)
        self.assertEqual(([], []), _arrangement_analysis(harmonic, sound))


if __name__ == "__main__":
    unittest.main()
