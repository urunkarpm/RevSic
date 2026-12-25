"""Human-readable listening clues derived from measured audio features.

These are conservative rule-based interpretations of the mixed signal, not
instrument recognition or genre classification.
"""
from __future__ import annotations

import math
from statistics import mean


def _insight(category, title, detail, confidence, start=None, end=None):
    item = {
        "category": category,
        "title": title,
        "detail": detail,
        "confidence": round(max(0.0, min(1.0, confidence)), 2),
    }
    if start is not None:
        item["start_seconds"] = round(start, 2)
    if end is not None:
        item["end_seconds"] = round(end, 2)
    return item


def build_music_insights(energy_timeline, sound_profile_timeline, centroid_hz,
                         tempo_bpm, tempo_confidence):
    """Turn measured dynamics and spectral balance into concise listening clues."""
    insights = []
    energy = [point for point in energy_timeline
              if math.isfinite(point.get("relative_db", float("nan")))]
    profiles = [point for point in sound_profile_timeline
                if all(math.isfinite(point.get(key, float("nan"))) for key in
                       ("bass_share", "body_share", "presence_share", "air_share",
                        "rhythmic_activity"))]

    if len(energy) >= 3:
        third = max(1, len(energy) // 3)
        early = mean(point["relative_db"] for point in energy[:third])
        late = mean(point["relative_db"] for point in energy[-third:])
        change = late - early
        if change >= 3.0:
            insights.append(_insight(
                "Dynamics", "The track builds as it goes",
                f"The final stretch averages {change:.1f} dB higher than the opening. Listen for layers or intensity accumulating.",
                min(0.95, 0.58 + change / 20),
                energy[-third]["start_seconds"], energy[-1]["end_seconds"]))
        elif change <= -3.0:
            insights.append(_insight(
                "Dynamics", "The track eases off toward the end",
                f"The final stretch averages {abs(change):.1f} dB lower than the opening. The arrangement may be pulling back rather than pushing to a louder finish.",
                min(0.95, 0.58 + abs(change) / 20),
                energy[-third]["start_seconds"], energy[-1]["end_seconds"]))

        levels = sorted(point["relative_db"] for point in energy)
        spread = levels[min(len(levels) - 1, int(0.9 * (len(levels) - 1)))] - levels[int(0.1 * (len(levels) - 1))]
        if spread >= 7.0:
            peak = max(energy, key=lambda point: point["relative_db"])
            trough = min(energy, key=lambda point: point["relative_db"])
            insights.append(_insight(
                "Dynamics", "There is a strong contrast in intensity",
                f"The loudest passages sit about {spread:.1f} dB above quieter passages. That contrast can make transitions and returns feel more dramatic.",
                min(0.94, 0.55 + spread / 25),
                trough["start_seconds"], peak["end_seconds"]))

    if profiles:
        bass = mean(point["bass_share"] for point in profiles)
        body = mean(point["body_share"] for point in profiles)
        upper = mean(point["presence_share"] + point["air_share"] for point in profiles)
        activity = mean(point["rhythmic_activity"] for point in profiles)
        if bass >= 0.42:
            insights.append(_insight(
                "Tonal balance", "The low end carries much of the mix",
                "A large share of measured spectral power sits below 160 Hz. This suggests a weighty foundation, but does not prove a separate bass or kick source.",
                min(0.92, 0.55 + (bass - 0.42) * 1.5)))
        elif upper >= 0.48:
            insights.append(_insight(
                "Tonal balance", "The mix leans toward upper detail",
                "Presence and air bands account for a large share of measured spectral power, giving the mix a more upper-frequency-weighted profile.",
                min(0.9, 0.55 + (upper - 0.48) * 1.2)))
        elif body >= 0.42:
            insights.append(_insight(
                "Tonal balance", "The midrange is the centre of gravity",
                "The 160 Hz–1 kHz region carries a large share of the measured energy, so the body of the mix is especially prominent.",
                min(0.9, 0.55 + (body - 0.42) * 1.3)))

        if activity >= 0.16:
            insights.append(_insight(
                "Rhythmic activity", "Frequent energy attacks keep the track active",
                "The short-time level contains frequent sharp rises. This often corresponds to busy rhythmic or percussive activity, though the mix is not separated into drum stems.",
                min(0.88, 0.52 + activity)))
        elif activity <= 0.035:
            insights.append(_insight(
                "Rhythmic activity", "The measured surface is relatively smooth",
                "There are few strong short-time energy rises. The track may feel more sustained or spacious than a densely accented arrangement.",
                0.62))

        if len(profiles) >= 4:
            first = profiles[:max(1, len(profiles) // 3)]
            last = profiles[-max(1, len(profiles) // 3):]
            first_bass = mean(point["bass_share"] for point in first)
            last_bass = mean(point["bass_share"] for point in last)
            delta = last_bass - first_bass
            if abs(delta) >= 0.12:
                direction = "more low-end-heavy" if delta > 0 else "less low-end-heavy"
                insights.append(_insight(
                    "Arrangement", f"The tonal balance shifts {direction}",
                    "The low-frequency share changes noticeably between the opening and closing thirds. Listen for a change in bass weight or the way the arrangement fills out.",
                    min(0.88, 0.55 + abs(delta)),
                    last[0]["start_seconds"], last[-1]["end_seconds"]))

    if centroid_hz is not None and math.isfinite(centroid_hz):
        if centroid_hz >= 3200:
            insights.append(_insight(
                "Brightness", "The overall spectral centre is bright",
                f"The average spectral centroid is about {centroid_hz:.0f} Hz. This indicates relatively strong high-frequency content, not necessarily a bright mix in every listening context.",
                0.62))
        elif centroid_hz <= 1300:
            insights.append(_insight(
                "Brightness", "The overall spectral centre is dark or warm",
                f"The average spectral centroid is about {centroid_hz:.0f} Hz, indicating that more spectral weight sits lower rather than in the high frequencies.",
                0.62))

    if tempo_bpm is not None and (tempo_confidence or 0.0) >= 0.25:
        feel = "fast-moving" if tempo_bpm >= 125 else "unhurried" if tempo_bpm < 90 else "mid-tempo"
        insights.append(_insight(
            "Pulse", f"The measured pulse is {feel}",
            f"RevSic found a {tempo_bpm:.0f} BPM pulse with a confidence score of {tempo_confidence:.2f}. Half-time or double-time interpretations may still be musically valid.",
            min(0.9, 0.5 + (tempo_confidence or 0.0) * 0.4)))

    return insights[:6]
