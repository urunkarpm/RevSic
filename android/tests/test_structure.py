import unittest

from revsic_local.structure import (
    build_self_similarity_matrix,
    cosine_similarity,
    detect_novelty_boundaries,
    find_repeated_passages,
)


class SimilarityTests(unittest.TestCase):
    def test_cosine_similarity_handles_zero_and_rejects_invalid(self):
        self.assertEqual(0.0, cosine_similarity([0.0, 0.0], [1.0, 0.0]))
        self.assertAlmostEqual(1.0, cosine_similarity([1.0, 2.0], [2.0, 4.0]))
        with self.assertRaises(ValueError):
            cosine_similarity([1.0], [1.0, 2.0])
        with self.assertRaises(ValueError):
            cosine_similarity([True], [1.0])
        with self.assertRaises(ValueError):
            cosine_similarity("x", "x")

    def test_matrix_is_symmetric_and_bounded(self):
        matrix = build_self_similarity_matrix([[1, 0], [0, 1], [0, 0]])
        self.assertEqual(3, len(matrix))
        self.assertEqual(matrix[0][1], matrix[1][0])
        self.assertEqual(0.0, matrix[2][2])
        self.assertTrue(all(-1.0 <= value <= 1.0 for row in matrix for value in row))

    def test_rejects_oversized_feature_sets(self):
        with self.assertRaises(ValueError):
            build_self_similarity_matrix([[1.0]] * 513)

    def test_rejects_ragged_and_non_finite_features(self):
        for features in ([[1, 2], [1]], [[1, float("nan")]], [[True, 0]]):
            with self.subTest(features=features), self.assertRaises(ValueError):
                build_self_similarity_matrix(features)


class NoveltyTests(unittest.TestCase):
    def test_detects_a_clear_feature_transition(self):
        features = [[1.0, 0.0]] * 8 + [[0.0, 1.0]] * 8
        boundaries = detect_novelty_boundaries(
            features, context_radius=2, minimum_novelty=0.05
        )
        self.assertTrue(boundaries)
        self.assertTrue(any(7 <= item["frame_index"] <= 9 for item in boundaries))

    def test_constant_material_has_no_false_boundaries(self):
        features = [[0.7, 0.3]] * 20
        self.assertEqual([], detect_novelty_boundaries(features))

    def test_silence_does_not_look_like_maximum_novelty(self):
        self.assertEqual([], detect_novelty_boundaries([[0.0, 0.0]] * 20))

    def test_short_inputs_return_no_boundaries(self):
        self.assertEqual([], detect_novelty_boundaries([[1.0, 0.0]] * 4, context_radius=2))

    def test_bounds_are_validated(self):
        with self.assertRaises(ValueError):
            detect_novelty_boundaries([[1.0, 0.0]] * 8, context_radius=0)


class RepetitionTests(unittest.TestCase):
    def test_finds_repeated_sequence_and_ignores_adjacent_overlap(self):
        phrase = [[1.0, 0.0], [0.8, 0.2], [0.2, 0.8]]
        features = [[0.0, 1.0]] + phrase + [[0.0, 0.0], [0.0, 0.0]] + phrase
        matches = find_repeated_passages(
            features, min_length=3, max_length=3, similarity_threshold=0.99
        )
        self.assertTrue(matches)
        best = matches[0]
        self.assertEqual((1, 4), (best["first_start_frame"], best["first_end_frame"]))
        self.assertEqual((6, 9), (best["second_start_frame"], best["second_end_frame"]))

    def test_rejects_invalid_similarity_threshold(self):
        with self.assertRaises(ValueError):
            find_repeated_passages([[1.0], [1.0], [1.0], [1.0]], similarity_threshold=2.0)


if __name__ == "__main__":
    unittest.main()
