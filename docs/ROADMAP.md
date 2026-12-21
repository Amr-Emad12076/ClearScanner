# ClearScanner Roadmap

> Strictly follow [GEMINI.md](../GEMINI.md) and [RESEARCH_REFERENCE.md](RESEARCH_REFERENCE.md). Keep every phase verified and offline-first (zero cloud upload, zero analytics, zero ads, zero watermarks).

---

## Phase 1 — Core Offline Scanner (Completed)
- Native Android project (Kotlin, Jetpack Compose, Material 3, Room + KSP, Coil, ML Kit Document Scanner `16.0.0`).
- `SCANNER_MODE_FULL`, `RESULT_FORMAT_PDF` + `RESULT_FORMAT_JPEG`, `isGalleryImportAllowed = true`, `pageLimit = 50`.
- Atomic persistence to app-private `filesDir/scans/<uuid>/` with safe timestamped PDF filenames (`ClearScanner_YYYY-MM-DD_HH-mm.pdf`) and rollback cleanup on DB failure.
- Arabic RTL default (`AppCompatDelegate.setApplicationLocales` guarded with `isEmpty`) + English/Arabic resource parity + Slate Dark/Light theme.
- Android 15 edge-to-edge `WindowInsets.safeDrawing` support.
- Home screen: clean `TopAppBar`, Arabic empty state, `LazyColumn` cards with A4-proportioned Coil thumbnails, tap-to-open PDF via `FileProvider` (`ACTION_VIEW`), Share PDF (`ACTION_SEND`), and Delete with confirmation dialog.
- Hardening completed: dedicated `DeleteFailed` event/Snackbar, Room `exportSchema = true` (`app/schemas/`), Release-ready R8/ProGuard rules, LF-normalized Gradle `8.11.1` wrapper, and GitHub Actions CI workflow (`.github/workflows/build_apk.yml`).

---

## Phase 2 — Document Management & In-App Preview (Planned)
- **Rename** saved documents (updating Room title and optional export filename).
- **Local search & sort** (by newest, oldest, name, largest size).
- **Export to `Downloads`** via Android `MediaStore` (with optional PDF compression/quality presets).
- **In-app multi-page preview** using Android's built-in `PdfRenderer` (no external PDF viewer required).
- **Page management:** rotate, delete, reorder, and merge pages across documents.
- **Room migrations & schema tests** built on the exported JSON schemas from `app/schemas/`.

---

## Phase 3 — Offline Arabic + English OCR (Planned)
- Do **NOT** use ML Kit Text Recognition v2 (it does not support Arabic).
- Integrate **PaddleOCR `PP-OCRv5`** (multilingual / Arabic via NCNN or ONNX) **or** **Tesseract 5 LSTM** (`tessdata_best` `ara.traineddata` + `eng.traineddata`, NOT quantized `tessdata_fast`).
- Download language models on demand into app storage to keep the base APK small.
- Local full-text search across extracted Arabic/English document text and searchable PDF export.

---

## Phase 4 — Privacy Hardening & Signed Release (Planned)
- Optional **app lock via `BiometricPrompt`** (fingerprint / face / device credential).
- Optional **`FLAG_SECURE`** to hide document previews from Android Recents and screenshots.
- Enable **R8 (`isMinifyEnabled = true`)** and **`shrinkResources = true`** using the prepared rules in `app/proguard-rules.pro`.
- Signed Release APK / AAB build pipeline and final APK size audit.
