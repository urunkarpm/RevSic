# Analysis progress interaction

## Intent

The active analysis card is a persistent status surface, not a full-screen loading screen. It stays in the same place while a WorkManager job moves from queued to running and then to a terminal state.

## Interaction anatomy

- **Trigger:** the user selects an audio document and presses **Analyse track**. WorkManager stage updates drive the active card; the user does not need to keep the app in the foreground.
- **Anchored elements:** the card, track filename, status marker and card width remain stable. Only the status label, milestone indicator and terminal content change.
- **Running:** an indeterminate ring communicates activity without inventing a percentage. Three milestone segments identify preparation/decoding, signal analysis and result saving. The active segment has a restrained breathing pulse.
- **Settled state:** the ring becomes a checkmark in the same 42 dp marker slot. Results appear inside the same card. Failure and cancellation settle in place without a success animation.
- **Cancellation:** a visible button remains available while queued or running. It is a normal Compose button, so it supports touch, keyboard focus and activation.
- **Accessibility:** status and stage text use polite live regions. The indeterminate indicator exposes indeterminate progress semantics. No gesture is required to start, inspect or cancel a job.
- **Reduced motion:** when Android's animator duration scale is zero, the pulse is held still and the results transition is removed. State and content updates remain immediate.

The current DSP worker reports milestone changes rather than a measurable fraction of total work. The UI therefore deliberately avoids a numeric percentage or a determinate progress bar.

## Reference patterns

1. [CRED Button Loading to Tick · reference 1064151540](https://github.com/21ar/open-ui/blob/main/guides/references/1064151540/DESIGN.md)
   - The documented transition replaces button content while retaining the button's outer shape. RevSic adapts the persistent-anchor principle to the analysis marker: spinner to checkmark, with no card replacement.
2. [Apple Music Replay 2025 Loading Text Pulse · reference 1650698619](https://github.com/21ar/open-ui/blob/main/guides/references/1650698619/DESIGN.md)
   - The documented loading state uses a gentle opacity pulse to keep a waiting screen alive. RevSic applies a much quieter pulse only to the active milestone, not to the whole surface.

The Open UI reference pages include recording links and sampled frame observations. The implementation uses their documented interaction anatomy and adapts it to RevSic's actual WorkManager stages and Material 3 color scheme; it does not copy their brand styling.

## Validation checklist

- [x] Stage mapping unit tests cover queued, decode, analysis, save, completed and unknown stages.
- [x] Touch path uses visible Material buttons; no gesture-only controls.
- [x] Keyboard path uses native focusable Compose buttons with standard activation.
- [x] Reduced-motion path disables the pulse and content expansion/fade.
- [ ] Run Android unit tests in CI.
- [ ] Verify on a physical Android device with touch, hardware keyboard, and Android's Remove animations setting.
- [ ] Review the linked reference recordings when they are accessible.

## Build policy

CI runs Android unit tests and backend checks only. APK assembly and artifact generation are intentionally excluded from automated workflows. Build an APK only when the user explicitly requests one.
