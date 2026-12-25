# Contributing to RevSic

RevSic is Android-first and offline-first:
- Android: Kotlin + Jetpack Compose.
- On-device decoding: Android MediaExtractor/MediaCodec.
- On-device DSP: embedded Python via Chaquopy.
- Optional cloud analysis: FastAPI + Python.

Do not make a server, network connection, React or TypeScript a prerequisite for core audio analysis.

## Verification

Backend:
```bash
cd backend
python -m venv .venv
source .venv/bin/activate
pip install -e ".[dev]"
ruff check revsic_api tests
pytest -q
```

Android: use JDK 17, Android SDK Platform 35 and Gradle 8.9:
```bash
gradle --no-daemon -p android testDebugUnitTest assembleDebug
```

Test real media on a physical ARM64 phone. Supported file extensions do not guarantee that every device has a compatible codec.

## Definition of done

1. Specify behaviour, boundaries and failure states.
2. Keep local and cloud result contracts compatible.
3. Test success, invalid input, boundaries, cancellation and process recreation.
4. Backend lint/tests, Android unit tests and debug build pass in CI.
5. Errors are actionable and never leak audio contents or internal paths.
6. Bound decoded PCM storage, CPU, memory, battery and thermal cost.
7. User audio stays app-private; cloud upload requires explicit opt-in.
8. Update README, architecture docs and AGENTS.md for architectural changes.
9. Review regressions and avoid unrelated rewrites.
10. Distinguish measured values from estimates and state inconclusive results honestly.
