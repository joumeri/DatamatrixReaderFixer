# DataMatrix Fixer (Android)

Android app for reading **DataMatrix, QR and barcodes**, with an optional mode that tries to
**repair damaged, unreadable DataMatrix codes**.

Related repositories:
- [DatamatrixFixer](https://github.com/joumeri/DatamatrixFixer) — the original Python prototype.
  A copy is kept here as [`tools/datamatrixFixer_reference.py`](tools/datamatrixFixer_reference.py)
  and used to generate and cross-check test vectors.
- [DatamatrixReaderFixer](https://github.com/joumeri/DatamatrixReaderFixer) — this repo: the Android
  version with added functionality (live camera scanning, result history, repair UI).

## Status

| Phase | Content | State |
|---|---|---|
| 1 | Camera scanning of QR / barcodes / DataMatrix (CameraX + ML Kit), result history, copy | done, **tested on a device** (Sony Xperia) |
| 2 | `core`: ECC 200 decoder/encoder, Reed-Solomon with erasures, placement, data decoding | done, **23 unit tests pass** |
| 3 | `vision`: quad location, perspective correction, module sampling, multi-frame evidence (OpenCV) | done, **11 JVM + 9 device tests pass**; repair mode in the app |
| 4 | Candidate search: prefix + length + charset → rank against accumulated evidence | done, **4 JVM tests pass**; "Ehdokkaat" in repair mode (direct-image template fit not ported) |
| 5 | Manual module-grid editor with live Reed-Solomon feedback | done, **5 new JVM tests pass**; "Muokkaa käsin" in repair mode |
| 6 | CSV export (done), release build (done); settings deliberately skipped as unnecessary | done, **signed release 40.5 MB (arm64)**, R8 + resource shrink + ABI splits |

QR codes and barcodes are read only; repairing them is out of scope for now.

## Modules

```
core/   Pure Kotlin/JVM. GF(256), Reed-Solomon (errors + erasures), ECC 200 placement,
        encoder (ASCII), data decoder (ASCII/C40/Text/X12/EDIFACT/Base256). No Android deps.
vision/ Android library (OpenCV 5.1.0). Quad location, perspective warp, module sampling
        with confidence, symbol-size detection, multi-frame evidence accumulation -> core.
        Pure math is OpenCV-free and JVM-tested; the camera pipeline is device-tested.
app/    Android app (Jetpack Compose, CameraX, ML Kit Barcode Scanning + repair mode).
tools/  Python reference implementation used to generate and cross-check test vectors.
```

**Usage flow:** "Näytä" mode + "Kuva" captures the frame at the press moment and annotates
all readable codes on it. If nothing can be read within 3 s, the frame freezes and a
**"Korjaa DataMatrix"** button appears — it opens the manual editor with that exact frame:
pinch-zoom/pan the image, drag the four corners onto the code, pick the symbol size, tap
modules to cycle auto → dark → light → unknown with live RS feedback. **"Ehdokkaat"** searches
content candidates (known prefix + length + charset, up to 1 000 000 streamed with progress
and cancel), ranks them by confidence-weighted similarity against the *current edited*
evidence, and tapping a result opens an enlarged green/red overlap comparison (tap toggles
the raw evidence view). "Hyväksy" accepts a decoded result into history.

Note: OpenCV's native libraries grow the debug APK to ~158 MB
(3 ABIs incl. x86_64 for emulators); release size will be handled with ABI splits /
App Bundle in Phase 6 (~35 MB per device). RGB channel selection is deliberately deferred;
the pipeline uses the camera's luma plane.

`core` is verified against:
- a real photographed 20x20 code (`PCBA;200043-C;DAR;2635;0001`): decoded, and re-encoded bit for bit,
- the Python reference encoder for 14 symbol sizes (square, rectangular, multi-region, multi-block),
- simulated damage: random module errors, uncertain modules (erasures), blanked blocks, pure noise.

## Building

Requirements: **Android Studio** (current stable), JDK 17+, Android SDK 37.1
(compileSdk 37.1 is required by Compose Material3 1.5 / Compose UI 1.13; AGP downloads it
automatically if SDK licenses are accepted, or install it via Tools > SDK Manager).

The Gradle wrapper is included in the repo (`gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar`),
so no local Gradle installation is needed — the wrapper downloads Gradle 9.6.0 automatically on first run.

1. Open this folder in Android Studio, or use the wrapper from the command line.
2. Core tests (no device needed):
   - Windows (PowerShell/cmd): `.\gradlew.bat :core:test`
   - macOS/Linux: `./gradlew :core:test`
3. App: `.\gradlew.bat :app:assembleDebug` (Windows) / `./gradlew :app:assembleDebug` (macOS/Linux),
   or run from Android Studio on a phone.
4. Vision pipeline tests (phone connected): `.\gradlew.bat :vision:connectedDebugAndroidTest`
   — synthetic codes rendered with the core encoder, distorted with OpenCV
   (perspective, blur, noise, damage, inversion), decoded through the full pipeline.
5. Release (signed, R8 minified, per-ABI APKs): `.\gradlew.bat :app:assembleRelease`
   → `app/build/outputs/apk/release/app-arm64-v8a-release.apk` (~40 MB).
   Play bundle: `.\gradlew.bat :app:bundleRelease -PnoSplits` (AAB can't use ABI splits).

> **Signing:** the release keystore lives OUTSIDE the repo
> (`../dmfixer-release.jks`) with credentials in `keystore.properties` (gitignored).
> **Back up both** — losing the keystore means no more updates to the installed app.
> Without `keystore.properties` the release build falls back to unsigned.

Versions are pinned in [`gradle/libs.versions.toml`](gradle/libs.versions.toml)
(AGP 9.5.3, Kotlin 2.4.21, CameraX 1.7.0, ML Kit barcode-scanning 17.3.0, Compose Material3 1.5.0).
AGP 9 has built-in Kotlin support, so the app module does not apply `org.jetbrains.kotlin.android`.

## Git / GitHub

This repo is hosted at <https://github.com/joumeri/DatamatrixReaderFixer> (remote `origin`, branch `main`).

```powershell
git add -A
git commit -m "Describe the change"
git push
```

A GitHub Actions workflow (`.github/workflows/build.yml`) runs the core tests and builds a debug APK
on every push; the APK is attached to the workflow run as the `app-debug` artifact.

## Tips for reading difficult codes

The code should be as large as possible in the frame: aim for at least 5-6 pixels per module
(a 3 mm code needs a close-up or macro shot). Good, even lighting matters more than software.
