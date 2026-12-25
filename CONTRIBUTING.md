# Contributing to RevSic

RevSic is an Android-first product. Keep the approved stack intact:
- Android: Kotlin + Jetpack Compose.
- API: FastAPI.
- Audio analysis and inference: Python.

Do not introduce a second primary client stack or move heavy audio processing onto Android.

## Local verification

### Backend

Use Python 3.11 or newer:

```bash
cd backend
python -m venv .venv
source .venv/bin/activate
python -m pip install --upgrade pip
pip install -e ".[dev]"
ruff check revsic_api tests
pytest -q
```

### Android

Use JDK 17, Android SDK Platform 35, and Gradle 8.9:

```bash
gradle --no-daemon -p android testDebugUnitTest assembleDebug
```

Open the `android/` directory in Android Studio for emulator/device runs. CI verifies analysis ViewModel state-transition tests, response-model parsing tests and debug compilation; it does not replace runtime testing on an emulator and a physical device.

The debug variant defaults to `http://10.0.2.2:8000`. Override it for a physical test device with `-PREVSIC_DEBUG_API_BASE_URL=http://YOUR_LAN_HOST:8000`. Configure release builds with `-PREVSIC_API_BASE_URL=https://YOUR_API_HOST`; do not ship the placeholder endpoint.

## Definition of done

A change is not complete until all applicable items are true:

1. **Behaviour is specified.** Inputs, outputs, edge cases and failure states are understood before implementation.
2. **Contracts stay stable.** API request/response shapes are documented and client-independent. Breaking changes are versioned.
3. **Tests cover behaviour.** Add tests for success, invalid input, boundaries and relevant failures. Audio algorithms need deterministic synthetic fixtures plus a small, rights-cleared evaluation corpus before quality claims.
4. **Quality gates pass.** Backend lint/tests, Android unit tests and Android debug compilation pass in CI. Do not report a check as passing unless its run is green.
5. **Errors are actionable.** User-facing errors are safe and understandable; internal details and uploaded audio contents are never leaked in responses or logs.
6. **Resource use is bounded.** File size, duration, memory/CPU cost, concurrency and timeouts are considered for upload and analysis work.
7. **Security and privacy are reviewed.** Validate untrusted input, avoid secrets in source, use HTTPS outside local development, and define retention/deletion before storing user audio.
8. **Docs and project memory are updated.** Update README, architecture docs and AGENTS.md when behaviour or architectural decisions change.
9. **Regression impact is checked.** Review existing flows and tests before changing shared code; avoid unrelated rewrites.
10. **Limitations are explicit.** Distinguish measured values from estimates and state when results are inconclusive.

## Pull request checklist

- [ ] Scope is focused and acceptance criteria are clear.
- [ ] Tests added or updated for the changed behaviour.
- [ ] Backend lint and tests pass.
- [ ] Android unit tests and debug build pass.
- [ ] Emulator/device runtime verification is recorded for user-facing changes.
- [ ] No secrets, personal audio, generated binaries or local environment files committed.
- [ ] API/docs/project memory updated where needed.
- [ ] Remaining risks and unverified checks are listed in the PR.
