# Project Rules & Architecture — Offline Document Scanner (Android Native)

## 1. Core Stack (Strict — No Substitutions)
- **Platform:** Android Native ONLY (Kotlin + Jetpack Compose + Material 3).
- **Min/Target SDK:** `minSdk = 24`, `compileSdk = 35`, `targetSdk = 35`, JVM target `17`.
- **Scanning Engine (Phase 2+):** Custom branded **CameraX (`1.4.2`)** + **OpenCV Android SDK (`org.opencv:opencv:4.12.0` from Maven Central, 16 KB page-size aligned)** initialized locally via `OpenCVLoader.initLocal()`, zero Google Play Services dependency.
  - Runtime `CAMERA` permission with clear Arabic rationale and gallery import fallback.
  - `ImageCapture` configured with `CAPTURE_MODE_MAXIMIZE_QUALITY`, tap-to-focus metering, pinch-to-zoom, and flash cycle (Off / Auto / On).
  - Manual capture is the strict default; optional **Auto ("تلقائي")** mode requires 4-frame sliding-window corner stability before triggering capture.
- **PDF Engine:** Pure-Kotlin PDF 1.4 `/DCTDecode` JPEG-embedding writer (`JpegPdfWriter`) with exact ISO-8859-1 byte-count `xref` offsets.
- **Persistence:** Room Database (`exportSchema = true`) for document metadata + app-private internal storage (`filesDir/scans/`) for PDFs and cover thumbnails + disk-backed review session in `cacheDir/session/` (cleaned on save, discard, and app startup).
- **Architecture:** Clean MVVM (`data/`, `domain/`, `ui/`) with Kotlin Coroutines & `StateFlow` and lightweight manual DI (`AppContainer`).

## 2. Hard Engineering Prohibitions (Zero Tolerance)
- **Strict Native Memory Hygiene:** Every OpenCV `Mat` MUST be released in a `finally` block (`Mat.use { ... }`). Always call `imageProxy.close()` inside a `finally` block in CameraX `ImageAnalysis`.
- **NO single-frame jitter:** Live corner detection and Auto capture MUST use the 4-frame sliding-window `QuadStabilityTracker` and explicitly account for `imageProxy.imageInfo.rotationDegrees`.
- **NO global `adaptiveThreshold` on color documents:** Keep 4 strictly separate filter pipelines (`ORIGINAL`, `MAGIC_COLOR`, `SHARP_BW`, `GRAYSCALE`).
- **NO in-memory `Bitmap` lists in `ViewModel`/`StateFlow`:** Store all multi-page session originals and rendered JPEGs on disk inside `cacheDir/session/`.
- **NO dead buttons, NO stub screens, NO "Coming Soon" placeholders, NO fake/seeded sample documents.** Every visible button must execute real, tested functionality.
- **NO cloud upload, NO analytics, NO ads, NO watermarks, NO `INTERNET` permission.** 100% offline-first.
- **NO hardcoded English-only UI:** Default UI is **Arabic (RTL)** with full `strings.xml` parity (`values/` and `values-ar/`), guarded via `AppCompatDelegate.getApplicationLocales().isEmpty`.
- **JVM Unit Tests Decoupled from Native Libs:** Unit tests MUST never call `OpenCVLoader.initLocal()`.

## 3. Visual & Dark Mode Standard — Emerald Slate Brand Identity
- **Clean Material 3 UI** with generous spacing and zero clutter, aligned with `docs/BRAND_MOCKUP.jpg`.
- **Emerald Slate Dark Theme (NOT pitch-black `#000000`):**
  - Background: `#111618`
  - Surface / Cards / Bottom Sheets: `#182024`
  - Subtle Borders / Dividers: `#253036`
  - Primary Text: `#F1F5F9`
  - Secondary Text: `#94A3B8`
  - Primary Accent: `#10B981` (Emerald)
  - On-dark text accent: `#34D399`
- **Emerald Slate Light Theme:**
  - Background: `#F8FAF9`
  - Surface / Cards: `#FFFFFF`
  - Subtle Borders / Dividers: `#E2E8F0`
  - Primary Text: `#0F172A`
  - Secondary Text: `#475569`
  - Primary Accent: `#059669`

## 4. Mandatory Verification Gate (Before Reporting Done)
Every phase MUST pass `./gradlew testDebugUnitTest assembleDebug` cleanly (locally or on GitHub Actions CI when local Android SDK/network is unavailable):
1. `assembleDebug` exits 0 with zero errors (producing `arm64-v8a` and `armeabi-v7a` ABI splits).
2. `testDebugUnitTest` exits 0 with all JVM unit tests passing (zero native OpenCV requirement).
3. Static audit confirms zero dead UI controls, full EN/AR resource parity, `Mat.release()` hygiene, `imageProxy.close()` in `finally`, and exact Emerald Slate colors.
