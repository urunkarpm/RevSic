import unittest

import numpy as np

from experiments.deformer.metrics import measure_outputs


class MeasureOutputsTests(unittest.TestCase):
    def test_exact_additive_stems_have_zero_residual(self):
        mixture = np.array([[0.2, -0.1, 0.3, 0.0]], dtype=np.float32)
        stems = {
            "a": np.array([[0.1, -0.05, 0.1, 0.0]], dtype=np.float32),
            "b": np.array([[0.1, -0.05, 0.2, 0.0]], dtype=np.float32),
        }
        report = measure_outputs(mixture, stems, 44100)
        self.assertAlmostEqual(report["mixture_reconstruction_residual_ratio"], 0.0)
        self.assertEqual(report["stem_count"], 2)
        self.assertEqual(report["duration_seconds"], round(4 / 44100, 6))

    def test_rejects_misaligned_output(self):
        mixture = np.zeros((2, 8), dtype=np.float32)
        with self.assertRaisesRegex(ValueError, "not aligned"):
            measure_outputs(mixture, {"piano": np.zeros((2, 7))}, 44100)

    def test_rejects_non_finite_stem(self):
        mixture = np.zeros((2, 8), dtype=np.float32)
        stem = np.zeros((2, 8), dtype=np.float32)
        stem[0, 0] = np.nan
        with self.assertRaisesRegex(ValueError, "NaN"):
            measure_outputs(mixture, {"vocals": stem}, 44100)

    def test_rejects_empty_stem_set(self):
        with self.assertRaisesRegex(ValueError, "at least one"):
            measure_outputs(np.zeros((2, 8)), {}, 44100)


if __name__ == "__main__":
    unittest.main()
