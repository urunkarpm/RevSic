"""Conservative listening observations derived from mixed-audio measurements.

No instrument, genre, section or production-technique recognition is claimed.
"""
from __future__ import annotations

import math
from statistics import mean


def _number(value):
    # bool is an int subclass in Python, but it is never a valid DSP measure.
    return not isinstance(value, bool) and isinstance(value, (int, float)) and math.isfinite(value)


def _insight(category, title, detail, evidence, start=None, end=None):
    item = {
        "category": category,
        "title": title,
        "detail": detail,
        # A heuristic evidence-strength indicator, not a calibrated probability.
        "confidence": round(max(0.0, min(1.0, evidence)), 2),
    }
    if _number(start) and _number(end) and 0.0 <= start < end:
        item["start_seconds"] = round(start, 2)
        item["end_seconds"] = round(end, 2)
    return item


def build_music_insights(energy_timeline, sound_profile_timeline, centroid_hz,
                         tempo_bpm, tempo_confidence):
    """Translate robust, measured features into a small set of listening clues."""
    insights = []
    # Keep the interpreter resilient when upstream metrics are absent or malformed.
    energy_timeline = energy_timeline if isinstance(energy_timeline, (list, tuple)) else ()
    sound_profile_timeline = (
        sound_profile_timeline if isinstance(sound_profile_timeline, (list, tuple)) else ()
    )
    energy = [
        point for point in energy_timeline
        if isinstance(point, dict) and _number(point.get("relative_db"))
        and _number(point.get("start_seconds")) and _number(point.get("end_seconds"))
        and 0.0 <= point["start_seconds"] < point["end_seconds"]
    ]
    profiles = [
        point for point in sound_profile_timeline
        if isinstance(point, dict)
        and all(_number(point.get(key)) and 0.0 <= point[key] <= 1.0 for key in
                ("bass_share", "body_share", "presence_share", "air_share",
                 "rhythmic_activity"))
        and _number(point.get("start_seconds")) and _number(point.get("end_seconds"))
        and 0.0 <= point["start_seconds"] < point["end_seconds"]
    ]

    # A whole-track direction needs enough windows to avoid over-reading a
    # short intro/outro or a single loud event as an arrangement-wide build.
    if len(energy) >= 6:
        third = max(2, len(energy) // 3)
        early_points, late_points = energy[:third], energy[-third:]
        early = mean(point["relative_db"] for point in early_points)
        late = mean(point["relative_db"] for point in late_points)
        change = late - early
        if change >= 3.0:
            insights.append(_insight(
                "Dynamics", "The measured level rises toward the end",
                f"The closing third averages {change:.1f} dB above the opening third. This describes level change in the mix; it cannot tell whether new instruments or layers enter.",
                min(0.82, 0.52 + change / 35),
                late_points[0]["start_seconds"], late_points[-1]["end_seconds"]))
        elif change <= -3.0:
            insights.append(_insight(
                "Dynamics", "The measured level falls toward the end",
                f"The closing third averages {abs(change):.1f} dB below the opening third. This describes level change in the mix; it does not identify an outro or breakdown.",
                min(0.82, 0.52 + abs(change) / 35),
                late_points[0]["start_seconds"], late_points[-1]["end_seconds"]))

        levels = sorted(point["relative_db"] for point in energy)
        if len(levels) >= 6:
            low = levels[int(0.1 * (len(levels) - 1))]
            high = levels[int(0.9 * (len(levels) - 1))]
            spread = high - low
            if spread >= 7.0:
                insights.append(_insight(
                    "Dynamics", "The track has a wide loud-to-quiet range",
                    f"Typical loud windows are about {spread:.1f} dB above quieter windows. That measured contrast can make changes in intensity more noticeable.",
                    min(0.84, 0.52 + spread / 35)))

    if profiles:
        bass = mean(point["bass_share"] for point in profiles)
        body = mean(point["body_share"] for point in profiles)
        upper = mean(point["presence_share"] + point["air_share"] for point in profiles)
        activity = mean(point["rhythmic_activity"] for point in profiles)
        if bass >= 0.42:
            insights.append(_insight(
                "Tonal balance", "A lot of the mix's energy sits in the low end",
                f"About {bass * 100:.0f}% of sampled spectral power is below 160 Hz. This is a frequency balance observation, not proof of a bass guitar or kick drum.",
                min(0.82, 0.52 + (bass - 0.42) * 1.2)))
        elif upper >= 0.48:
            insights.append(_insight(
                "Tonal balance", "The mix has more energy in its upper bands",
                f"About {upper * 100:.0f}% of sampled spectral power is between 1–8 kHz. This can indicate a detailed or bright-leaning spectrum, but is not a subjective mix-quality score.",
                min(0.8, 0.52 + (upper - 0.48) * 1.1)))
        elif body >= 0.42:
            insights.append(_insight(
                "Tonal balance", "The midrange carries much of the mix",
                f"About {body * 100:.0f}% of sampled spectral power is between 160 Hz and 1 kHz. This describes frequency balance, not vocal or instrument presence.",
                min(0.8, 0.52 + (body - 0.42) * 1.1)))

        if activity >= 0.16:
            insights.append(_insight(
                "Transient activity", "The level has frequent sharp upward changes",
                f"About {activity * 100:.0f}% of sampled short-time envelope rises cross the local activity threshold. Percussion may contribute, but the mixed signal cannot isolate its source.",
                min(0.78, 0.5 + activity)))
        elif activity <= 0.035:
            insights.append(_insight(
                "Transient activity", "The measured level changes are comparatively smooth",
                f"Only about {activity * 100:.1f}% of sampled rises cross the local activity threshold. Sustained sounds may dominate these windows; this is not a rhythm-density measurement.",
                0.58))

        if len(profiles) >= 6:
            third = max(2, len(profiles) // 3)
            first, last = profiles[:third], profiles[-third:]
            first_bass = mean(point["bass_share"] for point in first)
            last_bass = mean(point["bass_share"] for point in last)
            delta = last_bass - first_bass
            if abs(delta) >= 0.12:
                direction = "increases" if delta > 0 else "decreases"
                insights.append(_insight(
                    "Tonal movement", f"The low-frequency share {direction} over the track",
                    f"The closing third differs from the opening third by {abs(delta) * 100:.0f} percentage points in low-frequency share. Listen for a change in weight; the measurement cannot identify which source caused it.",
                    min(0.78, 0.52 + abs(delta) * 0.8),
                    last[0]["start_seconds"], last[-1]["end_seconds"]))

    if _number(centroid_hz) and centroid_hz >= 3200:
        insights.append(_insight(
            "Spectral balance", "The average spectral centroid is relatively high",
            f"The measured average is {centroid_hz:.0f} Hz. This is a spectral brightness proxy, not a direct judgement of how bright the recording sounds.",
            0.58))
    elif _number(centroid_hz) and centroid_hz <= 1300:
        insights.append(_insight(
            "Spectral balance", "The average spectral centroid is relatively low",
            f"The measured average is {centroid_hz:.0f} Hz. This indicates lower spectral weighting, not a definitive warm or dark mix judgement.",
            0.58))

    if (_number(tempo_bpm) and 30.0 <= tempo_bpm <= 300.0
            and _number(tempo_confidence) and tempo_confidence >= 0.25):
        feel = "fast-moving" if tempo_bpm >= 125 else "unhurried" if tempo_bpm < 90 else "mid-tempo"
        insights.append(_insight(
            "Pulse", f"The strongest pulse estimate is {feel}",
            f"RevSic estimates {tempo_bpm:.0f} BPM. Half-time and double-time readings can both fit the same groove, so compare the alternatives before treating this as the definitive beat.",
            min(0.78, 0.5 + tempo_confidence * 0.25)))

    return insights[:6]
