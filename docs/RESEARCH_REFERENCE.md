# Technical Research Reference: CamScanner Internals, Open-Source Benchmarks & Android Engineering Architecture (2026)

> **Purpose for AI Coding Agent (Antigravity):** Use this document as factual engineering context when designing, auditing, or extending the offline Android document scanner. Do NOT treat this file as a feature wish list for Phase 1; strictly respect the active phase scope in `GEMINI.md` and the current prompt.

---

## 1. Why CamScanner Feels "Crisp" vs. Why DIY Clones Fail
- **CamScanner (IntSig Information Co., Ltd.):** Shares its B2C imaging/OCR stack with IntSig's enterprise document AI engine (`TextIn / xParse`), backed by ~390M CNY annual R&D spend (2024). It layers multiple specialized neural restoration modules: edge detection + perspective correction, cluttered background removal, finger occlusion restoration, shadow/glare removal, crease/stain smoothing, bleed-through suppression, screen moiré removal, and curved book-page flattening.
- **Why DIY Clones Fail on Real Android Devices (Verified Developer Post-Mortems):**
  1. **Single-frame OpenCV Canny jitter:** Running classical Canny/contour detection per camera frame causes erratic bounding-box jumping and breaks on low-contrast paper, shadows, and cluttered backgrounds. Production custom pipelines require a 4-frame sliding-window average plus lightweight neural corner detectors (heatmap regression such as `DocAligner` / `DocCornerNet` rather than raw keypoint regression).
  2. **Pure-Dart / Naive Global Thresholding:** Applying `adaptiveThreshold` globally destroys colored stamps, ink, and photos. Production pipelines strictly separate **Color / Magic Color**, **Grayscale**, and **B&W** filter paths.
  3. **Native Memory Pressure & CameraX Fragmentation:** Allocating new image buffers (`cv::Mat` / `Bitmap`) per preview frame triggers GC pauses and UI jank. On Android devices at `FULL` or lower hardware levels, combining CameraX Preview + ImageAnalysis + ImageCapture forces stream sharing, raising latency and battery drain.
  4. **Uncompressed PDFs:** Saving raw 300 DPI JPEGs produces ~2.5 MB/page PDFs. Commercial SDKs use Mixed Raster Content (MRC) with **lossless** JBIG2/1-bit text masks + downsampled backgrounds (~150 KB/page; note: never use *lossy* JBIG2 due to glyph/digit substitution risk).

---

## 2. Open-Source Landscape Lessons (GitHub & F-Droid, Late 2026)
- **Active 2026 Shift:** Modern active Android FOSS scanners are moving **away** from legacy OpenCV Canny + Tesseract toward lightweight on-device neural models:
  - **OSS-DocumentScanner** (`Akylas` / `ossappscollective`, 2.8k stars, MIT): NativeScript + C++ + OpenCV 4.12 + Tesseract. Feature-rich, but complex build chain and known issues with multi-image import crashes and large PDF sizes.
  - **FairScan** (`pynicolas/FairScan`, 1.1k stars, GPL-3.0): Kotlin + Jetpack Compose + CameraX + **LiteRT** custom segmentation model + OpenCV + Tesseract. Praised for clean auto-crop and zero tracking.
  - **MakeACopy** (`egdels/makeacopy`, 662 stars, Apache-2.0): Java + CameraX + **NCNN** (`DocQuad`) + **PaddleOCR PP-OCRv5/v6**. Completely dropped OpenCV, Tesseract, and ONNX Runtime in late 2026. Trade-off: bundling offline multi-script OCR models inflates APK size (~110 MB Full / ~42 MB Light `arm64-v8a`).
  - **OpenScan** (`ethereal-developers/OpenScan`, 1.9k stars, BSD-3): Flutter/Dart; improved memory handling (60-page doc peak reduced from 727 MB to 260 MB), but lacks built-in OCR.
  - **Caution on "Flutter CamScanner Clones":** Several GitHub repos labeled as open-source Flutter clones actually wrap the proprietary **Scanbot SDK** (which enforces a 1-minute session timeout without a paid commercial license).

---

## 3. Native OS Scanning APIs (Recommended Primary Layer)
- **Android — Google ML Kit Document Scanner API (`com.google.android.gms:play-services-mlkit-document-scanner`):**
  - Runs **100% on-device** with minimal APK size overhead (models and UI are delivered via Google Play Services).
  - Requires **no `CAMERA` permission** in the host app.
  - Minimum requirements: `minSdkVersion 24`, device RAM ≥ 1.7 GB, Google Play Services present (excludes de-Googled AOSP / Huawei HMS).
  - Modes: `SCANNER_MODE_BASE`, `SCANNER_MODE_BASE_WITH_FILTER`, and **`SCANNER_MODE_FULL`** (adds ML shadow, stain, wrinkle, and finger removal + automatic future improvements via Play Services).
  - Outputs **PDF and JPEG** URIs in temporary cache — **must copy immediately** to app-private persistent storage (`filesDir/scans/`) and share/view via `FileProvider`.
- **iOS — Apple VisionKit (`VNDocumentCameraViewController`):**
  - On-device native scanner (`iOS 13+`), fixed UI (`ICDocCam*`), community-reported hard limit of **24 pages per session**.

---

## 4. Offline Arabic + English OCR Engineering Reality (Critical)
- **Google ML Kit Text Recognition v2 DOES NOT SUPPORT ARABIC.** It supports only 5 scripts: Latin, Chinese, Devanagari, Japanese, and Korean. (Do NOT confuse ML Kit `Language Identification`—which supports `ar`—with `Text Recognition v2`.)
- **Viable Offline Arabic OCR Options for Android (Phase 3+):**
  1. **Tesseract 5 LSTM (`ara.traineddata` + `eng.traineddata`):** Must use **`tessdata_best`** (not quantized `tessdata_fast`, which degrades on cursive Arabic ligatures and diacritics) with explicit Page Segmentation Mode tuning (e.g., `--psm 6`). Download language files on demand into app storage to keep base APK lean.
  2. **PaddleOCR (`PP-OCRv5` multilingual / `arabic_rec_v5` via NCNN or ONNX):** >30% accuracy improvement over PP-OCRv3 with strong Arabic support; proven on-device in `MakeACopy` via NCNN.

---

## 5. Practical Architecture Guardrails for This Repo
1. **Phase 1–2:** Use **Kotlin + Jetpack Compose + ML Kit Document Scanner (`SCANNER_MODE_FULL`) + Room + MediaStore Downloads export**. Zero custom OpenCV/camera capture code.
2. **Phase 3 (Offline Arabic OCR):** Integrate **Tesseract 5 (`tessdata_best`)** or **PaddleOCR PP-OCRv5 (ONNX/NCNN)** with on-demand model download so the base APK stays small.
3. **PDF Optimization:** Keep exported PDFs clean and compact; avoid embedding uncompressed full-sensor Bitmaps when re-encoding pages.
4. **If ever migrating away from Google Play Services:** Replace ML Kit only with **Kotlin + CameraX + lightweight neural corner detector (`DocCornerNet` / `DocAligner` on LiteRT/NCNN)** with 4-frame temporal smoothing and pooled native buffers—never single-frame OpenCV Canny.
