# RevSic UI/UX Standard — Hallmark adapted for native Android

Status: adopted for future RevSic UI work.
Reference: [Nutlope/Hallmark](https://github.com/Nutlope/hallmark) (MIT).
Scope: native Kotlin + Jetpack Compose screens and components. Hallmark's web-only CSS rules and `sloplint` are not treated as Android validation tools.

## Non-negotiable foundation

RevSic's existing **Carbon Pulse** design system remains canonical. Hallmark improves design decisions and quality checks; it does not replace the product identity, palette, typography already approved, or established navigation without explicit approval.

Carbon Pulse tokens:
- Carbon `#20251A`; Deep Carbon `#171B13`
- Elevated Surface `#2B3223`; Soft Surface `#343D2B`
- Neon Chartreuse `#B6D957`; Electric Coral `#F08A55`
- Liquid Cyan `#55CFC5`; Sonic Blue `#72A7E8`
- Warm Ivory `#F4F0E8`; Muted Sage `#B5BBAA`; Subtle Sage `#879078`; Border `#56604A`

Use the existing token definitions and Material 3 roles. Do not introduce raw one-off colours. Chartreuse is a restrained signal for primary actions, selected states and focus; coral, cyan and blue retain their established analytical meanings. Warm Ivory remains the preferred content surface. Maintain readable contrast in both themes.

## Hallmark principles translated to Compose

1. **Task before decoration.** Each screen should make its primary user task obvious. The app is an instrument, not a marketing landing page.
2. **Distinctive through product truth.** Use RevSic's real analysis, waveform, passage playback and stem mixer as the visual signature. Do not invent statistics, confidence, instrument labels, testimonials or processing claims.
3. **One containment layer.** Avoid cards inside cards and repeated equal-weight tiles. Use spacing, section headings, dividers and tonal surfaces before adding another container.
4. **Restrained colour.** Accent colour marks the action, selection, focus or a meaningful data series. Do not use the entire palette as decoration.
5. **Readable hierarchy.** Avoid tracked uppercase micro-labels. Prefer sentence case, clear names and short descriptions. Reserve uppercase for the wordmark or genuinely necessary technical notation.
6. **Useful density.** Prioritize the content people inspect and manipulate. Prefer meaningful timelines, rows and direct controls over decorative metric cards.
7. **Motion communicates state.** Keep transitions short and purposeful; never animate for spectacle. Respect Android animator duration scale and reduced-motion preferences. No layout-jumping animation.
8. **Interaction states are designed.** Every control must have default, pressed, focused, disabled, loading, error and success/selected states where applicable. Focus and TalkBack semantics are required, not optional.
9. **Data regions have four states.** Loading, empty, error/retry and populated states must each be intentional. A spinner alone is not a complete loading design.
10. **Honest feedback.** Confirm visible success in place; use messages for failures or invisible outcomes. Always provide recovery for retryable failures.
11. **Touch-first.** Aim for 48dp minimum touch targets, clear pressed/focus indication, predictable back behaviour and no hover-only affordances.
12. **Accessibility.** Verify TalkBack labels/order, scalable text, contrast, non-colour status cues, keyboard/D-pad navigation where relevant, and reduced motion.
13. **Consistency without sameness.** Shared components should share behaviour and tokens, but screens should be composed around their actual job rather than forcing every section into the same card template.
14. **Performance is visual quality.** Avoid expensive blur/glow, continuous decorative animation, unnecessary recomposition and unbounded nested scrolling. Target smooth 120Hz interaction on capable devices without degrading lower-refresh devices.

## Screen review checklist

For each changed screen, record:
- User's primary task and the one most important object/control.
- Existing Carbon Pulse tokens and components preserved.
- Content hierarchy and whether repeated cards/labels can be removed.
- Loading, empty, error/retry and populated states.
- Touch targets, TalkBack semantics, text scaling and contrast.
- Motion purpose, duration and reduced-motion behaviour.
- Evidence that no facts, metrics, instruments or capabilities were invented.
- Performance implications and test coverage.

## RevSic-specific product honesty

- Analysis of a stereo mix produces estimates and listening clues, not guaranteed instrument identification or original multitracks.
- AI-separated stems must be labelled as estimates from the stereo mix and must not imply perfect isolation.
- Do not use a generic confidence badge as decoration. Explain what evidence supports a listening clue.
- Playback, pitch, speed, reverse and reverb controls must reflect the actual applied state and expose unsupported device capabilities.
- The UI must not label a task complete until the underlying work and output validation have completed.

## Validation

Hallmark's `sloplint` is built for web HTML/CSS and is not a valid native Compose test. Use Android-native checks instead:
- Compose UI tests for screen states and control behaviour.
- Accessibility Scanner and TalkBack walkthroughs.
- Screenshot review at compact and expanded widths, light/dark themes and large font scales.
- Unit tests for state transitions and playback controls.
- Macrobenchmark / frame timing for scroll, animation and stem mixer interactions.
- Real-device verification before claiming codec, audio-effect, accessibility or performance support.

## Initial audit notes

The current analysis UI already has a useful task-first entry point and a real waveform/analysis surface. The next visual pass should review:
- Small uppercase labels such as `START WITH A TRACK`, `ON-DEVICE`, `READY` and uppercase insight categories; replace with sentence case unless the text is a brand mark.
- Repeated card containment in the analysis dashboard; flatten sections where a heading and divider communicate hierarchy more clearly.
- The balance between the track's actual timeline and secondary metric tiles.
- The empty, failed and retry states for analysis and Stem Studio.
- Playback and stem controls for accessible touch targets, focus, TalkBack and reduced-motion behaviour.

This is a design standard, not authorization to change the approved Carbon Pulse identity or remove existing product functionality.
