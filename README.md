# DataMatrix Fixer (Android)

Android app for reading **DataMatrix, QR and barcodes**, with an optional mode that tries to
**repair damaged, unreadable DataMatrix codes**. Based on the Python prototype in
[`tools/datamatrixFixer_reference.py`](tools/datamatrixFixer_reference.py).

## Status

| Phase | Content | State |
|---|---|---|
| 1 | Camera scanning of QR / barcodes / DataMatrix (CameraX + ML Kit), result history, copy | written, **not yet built on a device** |
| 2 | `core`: ECC 200 decoder/encoder, Reed-Solomon with erasures, placement, data decoding | done, **23 unit tests pass** |
| 3 | `vision`: perspective correction, channel selection, module sampling (OpenCV) | planned |
| 4 | Template fit against a candidate list for small / blurry / damaged codes | planned |
| 5 | Manual module-grid editor with live Reed-Solomon feedback | planned |
| 6 | Settings, CSV export, release build | planned |

QR codes and barcodes are read only; repairing them is out of scope for now.

## Modules

```
core/   Pure Kotlin/JVM. GF(256), Reed-Solomon (errors + erasures), ECC 200 placement,
        encoder (ASCII), data decoder (ASCII/C40/Text/X12/EDIFACT/Base256). No Android deps.
app/    Android app (Jetpack Compose, CameraX, ML Kit Barcode Scanning).
tools/  Python reference implementation used to generate and cross-check test vectors.
```

`core` is verified against:
- a real photographed 20x20 code (`PCBA;200043-C;DAR;2635;0001`): decoded, and re-encoded bit for bit,
- the Python reference encoder for 14 symbol sizes (square, rectangular, multi-region, multi-block),
- simulated damage: random module errors, uncertain modules (erasures), blanked blocks, pure noise.

## Building

Requirements: **Android Studio** (current stable), JDK 17+, Android SDK 36.

The Gradle wrapper is included in the repo (`gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar`),
so no local Gradle installation is needed — the wrapper downloads Gradle 9.6.0 automatically on first run.

1. Open this folder in Android Studio, or use the wrapper from the command line.
2. Core tests (no device needed):
   - Windows (PowerShell/cmd): `.\gradlew.bat :core:test`
   - macOS/Linux: `./gradlew :core:test`
3. App: `.\gradlew.bat :app:assembleDebug` (Windows) / `./gradlew :app:assembleDebug` (macOS/Linux),
   or run from Android Studio on a phone.

Versions are pinned in [`gradle/libs.versions.toml`](gradle/libs.versions.toml)
(AGP 9.5.3, Kotlin 2.4.21, CameraX 1.7.0, ML Kit barcode-scanning 17.3.0, Compose Material3 1.5.0).
AGP 9 has built-in Kotlin support, so the app module does not apply `org.jetbrains.kotlin.android`.

## Git / GitHub

```bash
git init -b main
git add .
git commit -m "Initial commit: core library and scanner skeleton"
git remote add origin https://github.com/<you>/datamatrix-android.git
git push -u origin main
```

A GitHub Actions workflow (`.github/workflows/build.yml`) runs the core tests and builds a debug APK on every push.

## Tips for reading difficult codes

The code should be as large as possible in the frame: aim for at least 5-6 pixels per module
(a 3 mm code needs a close-up or macro shot). Good, even lighting matters more than software.
