# RevSic

**Understand the architecture of sound.**

RevSic is an electronic-music reverse-engineering studio for listeners and producers who want to inspect a track, understand its layers and arrangement, and learn how its rhythmic and sound-design decisions may have been made.

## Product direction

- Track intake through local audio upload and supported/authorised links.
- Audio fundamentals: tempo, meter, key, loudness and structural sections.
- Source separation: drums, bass, vocals, harmonic content and other stems.
- Rhythm lab: kick/snare/hat onset maps, groove analysis and approximate MIDI export.
- Arrangement map: sections, transitions, energy and layer activity.
- Sound design: explain likely synthesis and processing techniques with confidence estimates.
- Learning mode: explain production concepts and compare isolated elements.

## Platform strategy

Build a responsive web studio first, with a shared TypeScript domain/API contract that can later be consumed by an Android client. Keep expensive audio inference in a separate Python service; do not run stem separation or heavy signal processing in the browser.

## Development

\`\`\`bash
npm install
npm run dev
npm run build
\`\`\`

## Current status

The first foundation commit establishes the responsive studio shell, track intake UI and analysis workspace. Waveform and layer visualisations are illustrative placeholders, not claims about an analysed song. Audio processing, persistence, authentication and the inference API are not connected yet.

## Audio rights and source policy

A YouTube URL can identify a track and link to an embedded player, but it does not grant permission to download or extract its audio. Full analysis requires a user-provided file or another authorised audio source. RevSic should not bypass platform protections or rip protected streams.

## Roadmap

1. Define typed analysis results and local audio inspection.
2. Implement tempo/key/onset/section analysis in a Python service.
3. Add source separation and stem playback.
4. Reconstruct approximate drum and bass MIDI patterns.
5. Add arrangement and sound-design explanations with confidence labels.
6. Ship Android client against the same backend contracts.
