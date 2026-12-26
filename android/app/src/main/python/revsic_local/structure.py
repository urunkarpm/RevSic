"""Conservative time-local arrangement analysis primitives.

Inputs are feature vectors sampled at a fixed interval. This module deliberately
returns indices, not musical labels: callers must map indices to timestamps and
must not infer verse/chorus/drop semantics without separate validation.
"""
from __future__ import annotations

import math
from collections.abc import Sequence
from statistics import median

MAX_STRUCTURE_FRAMES = 512
MAX_FEATURE_DIMENSIONS = 128
MAX_FEATURE_MAGNITUDE = 1e12


def _validated_vectors(features: Sequence[Sequence[float]]) -> list[list[float]]:
    if isinstance(features, (str, bytes)) or not isinstance(features, Sequence):
        raise ValueError("Features must be a sequence of numeric vectors.")
    if len(features) > MAX_STRUCTURE_FRAMES:
        raise ValueError(f"Structure analysis is limited to {MAX_STRUCTURE_FRAMES} feature frames.")
    vectors: list[list[float]] = []
    width = None
    for vector in features:
        if isinstance(vector, (str, bytes)) or not isinstance(vector, Sequence):
            raise ValueError("Each feature frame must be a numeric sequence.")
        values = list(vector)
        if not values:
            raise ValueError("Feature vectors must not be empty.")
        if len(values) > MAX_FEATURE_DIMENSIONS:
            raise ValueError(f"Feature vectors are limited to {MAX_FEATURE_DIMENSIONS} dimensions.")
        if width is None:
            width = len(values)
        elif len(values) != width:
            raise ValueError("Feature vectors must all have the same width.")
        if any(isinstance(value, bool) or not isinstance(value, (int, float))
               or not math.isfinite(value) or abs(value) > MAX_FEATURE_MAGNITUDE for value in values):
            raise ValueError("Feature values must be finite numbers.")
        vectors.append([float(value) for value in values])
    return vectors


def cosine_similarity(left: Sequence[float], right: Sequence[float]) -> float:
    """Return bounded cosine similarity; zero vectors are treated as dissimilar."""
    if (isinstance(left, (str, bytes)) or isinstance(right, (str, bytes))
            or not isinstance(left, Sequence) or not isinstance(right, Sequence)
            or len(left) != len(right) or not left
            or len(left) > MAX_FEATURE_DIMENSIONS):
        raise ValueError("Vectors must be numeric sequences with the same non-zero width.")
    if any(isinstance(value, bool) or not isinstance(value, (int, float))
           or not math.isfinite(value) or abs(value) > MAX_FEATURE_MAGNITUDE
           for vector in (left, right) for value in vector):
        raise ValueError("Vector values must be finite numbers.")
    numerator = sum(a * b for a, b in zip(left, right))
    left_norm = math.sqrt(sum(value * value for value in left))
    right_norm = math.sqrt(sum(value * value for value in right))
    if left_norm <= 1e-12 or right_norm <= 1e-12:
        return 0.0
    return max(-1.0, min(1.0, numerator / (left_norm * right_norm)))


def build_self_similarity_matrix(
    features: Sequence[Sequence[float]],
) -> list[list[float]]:
    """Build a symmetric cosine self-similarity matrix for a bounded feature set."""
    vectors = _validated_vectors(features)
    count = len(vectors)
    matrix = [[0.0] * count for _ in range(count)]
    for row in range(count):
        matrix[row][row] = 1.0 if any(abs(value) > 1e-12 for value in vectors[row]) else 0.0
        for column in range(row + 1, count):
            similarity = cosine_similarity(vectors[row], vectors[column])
            matrix[row][column] = similarity
            matrix[column][row] = similarity
    return matrix


def detect_novelty_boundaries(
    features: Sequence[Sequence[float]],
    *,
    context_radius: int = 2,
    minimum_distance: int = 2,
    minimum_novelty: float = 0.12,
    mad_multiplier: float = 2.5,
    max_boundaries: int = 24,
) -> list[dict[str, float | int]]:
    """Detect candidate changes by comparing adjacent feature-context means.

    The threshold combines a caller-defined floor with median + MAD scaling.
    A boundary is a candidate feature-frame index, not a semantic section label.
    """
    vectors = _validated_vectors(features)
    integer_bounds = (context_radius, minimum_distance, max_boundaries)
    if any(isinstance(value, bool) or not isinstance(value, int) or value < 1
           for value in integer_bounds):
        raise ValueError("Context radius, minimum distance and result limit must be positive integers.")
    if (isinstance(minimum_novelty, bool) or not isinstance(minimum_novelty, (int, float))
            or not math.isfinite(minimum_novelty) or not 0.0 <= minimum_novelty <= 2.0
            or isinstance(mad_multiplier, bool) or not isinstance(mad_multiplier, (int, float))
            or not math.isfinite(mad_multiplier) or mad_multiplier < 0.0):
        raise ValueError("Invalid novelty threshold configuration.")
    if len(vectors) < context_radius * 2 + 1:
        return []

    scores: list[tuple[int, float]] = []
    for boundary in range(context_radius, len(vectors) - context_radius + 1):
        left = [sum(frame[index] for frame in vectors[boundary-context_radius:boundary])
                / context_radius for index in range(len(vectors[0]))]
        right = [sum(frame[index] for frame in vectors[boundary:boundary+context_radius])
                 / context_radius for index in range(len(vectors[0]))]
        # Silence / empty feature energy is missing evidence, not a
        # maximally novel transition.
        left_energy = sum(value * value for value in left)
        right_energy = sum(value * value for value in right)
        similarity = cosine_similarity(left, right)
        novelty = max(0.0, 1.0 - similarity) if (
            left_energy > 1e-12 and right_energy > 1e-12
        ) else 0.0
        scores.append((boundary, novelty))

    values = [score for _, score in scores]
    center = median(values)
    mad = median([abs(value - center) for value in values])
    threshold = max(minimum_novelty, center + mad_multiplier * mad)
    local_peaks = []
    for index, (frame_index, score) in enumerate(scores):
        before = scores[index - 1][1] if index else float("-inf")
        after = scores[index + 1][1] if index + 1 < len(scores) else float("-inf")
        # Pick one deterministic edge of a plateau rather than emitting a
        # boundary at every frame of a sustained high-novelty region.
        if score >= threshold and score >= before and score > after:
            local_peaks.append((frame_index, score))

    selected: list[tuple[int, float]] = []
    for candidate in sorted(local_peaks, key=lambda item: item[1], reverse=True):
        if all(abs(candidate[0] - kept[0]) >= minimum_distance for kept in selected):
            selected.append(candidate)
        if len(selected) >= max_boundaries:
            break
    return [
        {"frame_index": frame_index, "novelty": round(score, 6)}
        for frame_index, score in sorted(selected)
    ]


def find_repeated_passages(
    features: Sequence[Sequence[float]],
    *,
    min_length: int = 3,
    max_length: int = 8,
    similarity_threshold: float = 0.92,
    minimum_gap: int = 2,
    max_matches: int = 12,
) -> list[dict[str, float | int]]:
    """Find non-overlapping, aligned feature sequences with similar evolution.

    Similarity is the mean cosine similarity across aligned frames. The result
    is a candidate return, not proof of a repeated melody or song section.
    """
    vectors = _validated_vectors(features)
    count = len(vectors)
    integer_bounds = (min_length, max_length, minimum_gap, max_matches)
    if (any(isinstance(value, bool) or not isinstance(value, int) for value in integer_bounds)
            or min_length < 2 or max_length < min_length or minimum_gap < 0 or max_matches < 1):
        raise ValueError("Invalid repeated-passage bounds.")
    if (isinstance(similarity_threshold, bool) or not isinstance(similarity_threshold, (int, float))
            or not math.isfinite(similarity_threshold) or not -1.0 <= similarity_threshold <= 1.0):
        raise ValueError("Similarity threshold must be between -1 and 1.")
    if count < min_length * 2 + minimum_gap:
        return []

    candidates: list[tuple[float, int, int, int]] = []
    upper_length = min(max_length, count // 2)
    for length in range(upper_length, min_length - 1, -1):
        for first in range(0, count - length + 1):
            second_start = first + length + minimum_gap
            for second in range(second_start, count - length + 1):
                scores = [
                    cosine_similarity(vectors[first + offset], vectors[second + offset])
                    for offset in range(length)
                ]
                similarity = sum(scores) / length
                if similarity >= similarity_threshold:
                    candidates.append((similarity, first, second, length))

    selected: list[tuple[float, int, int, int]] = []
    occupied: list[tuple[int, int]] = []
    for candidate in sorted(candidates, reverse=True):
        similarity, first, second, length = candidate
        ranges = ((first, first + length), (second, second + length))
        if any(max(start, used_start) < min(end, used_end)
               for start, end in ranges for used_start, used_end in occupied):
            continue
        selected.append(candidate)
        occupied.extend(ranges)
        if len(selected) >= max_matches:
            break
    return [
        {
            "first_start_frame": first,
            "first_end_frame": first + length,
            "second_start_frame": second,
            "second_end_frame": second + length,
            "similarity": round(similarity, 6),
        }
        for similarity, first, second, length in selected
    ]
