# ClearScanner Roadmap

> Strictly follow [GEMINI.md](../GEMINI.md) and [RESEARCH_REFERENCE.md](RESEARCH_REFERENCE.md). Keep every phase verified and offline-first (zero cloud upload, zero analytics, zero ads, zero watermarks).

---

## Phase 1 — Core Offline Scanner Foundation (Completed)
- Native Android project (Kotlin, Jetpack Compose, Material 3, Room + KSP with `exportSchema = true`, Coil).
- Atomic persistence to app-private `filesDir/scans/<uuid>/` with safe timestamped PDF filenames (`ClearScanner_YYYY-MM-DD_HH-mm.pdf`) and rollback cleanup on DB failure.
- Arabic RTL default (`AppCompatDelegate.setApplicationLocales` guarded with `isEmpty`) + EN/AR resource parity + Android 15 edge-to-edge `WindowInsets.safeDrawing`.
- Home screen with document list, tap-to-open PDF via `FileProvider` (`ACTION_VIEW`), Share PDF (`ACTION_SEND`), Delete with confirmation dialog, dedicated `DeleteFailed` event, and GitHub Actions CI workflow (`.github/workflows/build_apk.yml`).

---

## Phase 2 — Branded Custom CameraX + OpenCV Scanner & Emerald Identity (Completed)
- **Emerald Slate Brand Identity:** New Dark (`#111618` / `#182024` / `#253036` / `#10B981` / `#34D399`) and Light (`#F8FAF9` / `#FFFFFF` / `#E2E8F0` / `#059669`) themes + Emerald gradient adaptive & legacy launcher icons matching `docs/BRAND_MOCKUP.jpg`.
- **Custom Branded CameraX Screen (`1.4.2`):** Manual shutter default, top-corner **"تلقائي" (Auto)** toggle (OFF by default) using 4-frame sliding-window corner stability, `CAPTURE_MODE_MAXIMIZE_QUALITY`, tap-to-focus metering, pinch-to-zoom, flash cycle (Off/Auto/On), live emerald quad overlay (rotation-aware `FillCenterCoordinateMapper`), batch multi-page capture with **0.5-second confirmation preview**, and runtime `CAMERA` permission with Arabic rationale.
- **OpenCV (`org.opencv:opencv:4.12.0`, 16 KB aligned) Pipeline:** Zero Play Services / ML Kit dependency. Strict `Mat.release()` hygiene, adaptive Canny + Otsu + CLAHE + HSV-Saturation low-contrast edge detection, and automatic perspective warp on camera captures and gallery imports (`PickMultipleVisualMedia`).
- **4 Separate Filter Pipelines + Cached Warped Intermediate:** الأصلي (Original), ألوان سحرية (Magic Color — LAB illumination normalization, default), نص حاد (Sharp B&W — illumination normalization + CLAHE + adaptive threshold), رمادي (Grayscale — balanced contrast). Cached `warped_raw` JPEGs inside `cacheDir/session/` make filter switching instant (<150ms) without re-warping.
- **Disk-Backed Review, Page Reorder & Adjust Corners:** Multi-page session stored strictly in `cacheDir/session/` (cleaned on save, discard, and startup), tap-to-edit document title, per-page filter + "تطبيق على الكل", **page reordering**, rotate 90°, delete page, add page, and `AdjustCornersScreen` with exact `ContentScale.Fit` 1:1 corner handles + circular loupe magnifier.
- **In-App `PdfRenderer` Viewer & `MediaStore` Downloads Export:** Tap any saved document to view directly inside the app (zoom/pan, Mutex-safe `PdfRenderer`), export to `Downloads/ClearScanner` via `MediaStore` (SAF fallback on API 24–28), share via `FileProvider` (`ACTION_SEND`), or open externally (`ACTION_VIEW`).
- **Pure-Kotlin PDF 1.4 `/DCTDecode` Writer:** Compact JPEG-embedding multi-page PDFs with exact ISO-8859-1 byte-count `xref` offsets.
- **Home Screen Polish & APK Splits:** Emerald brand header, 1-tap Gallery Import, live local search bar (`بحث في المستندات...`), and `arm64-v8a` / `armeabi-v7a` ABI splits.

---

## Phase 3 — Advanced Management (Planned)
- **Rename saved documents** directly from Home overflow menu.
- **Sort options** (newest, oldest, name, largest size).
- **Cross-document PDF merge** + Room migration tests using exported JSON schemas in `app/schemas/`.

---

## Phase 4 — Offline Arabic + English OCR (Planned)
- Do **NOT** use ML Kit Text Recognition v2 (it does not support Arabic).
- Integrate **PaddleOCR `PP-OCRv5`** (multilingual / Arabic via NCNN or ONNX) **or** **Tesseract 5 LSTM** (`tessdata_best` `ara.traineddata` + `eng.traineddata`, NOT quantized `tessdata_fast`).
- Download language models on demand into app storage to keep the base APK small.
- Local full-text search across extracted Arabic/English document text and searchable PDF export.

---

## Phase 5 — Privacy Hardening & Signed Release (Planned)
- Optional **app lock via `BiometricPrompt`** and **`FLAG_SECURE`**.
- Enable **R8 (`isMinifyEnabled = true`)** and **`shrinkResources = true`** using `app/proguard-rules.pro`.
- Signed Release APK / AAB pipeline and final APK size audit.
