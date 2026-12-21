\# Project Rules \& Architecture — Offline Document Scanner (Android Native)



\## 1. Core Stack (Strict — No Substitutions)

\- \*\*Platform:\*\* Android Native ONLY (Kotlin + Jetpack Compose + Material 3).

\- \*\*Min/Target SDK:\*\* `minSdk = 24`, `compileSdk = 35`, `targetSdk = 35`, JVM target `17`.

\- \*\*Scanning Engine:\*\* Google ML Kit Document Scanner API (`com.google.android.gms:play-services-mlkit-document-scanner`, latest `16.0.0-\*` resolving cleanly in Gradle) configured with `SCANNER\_MODE\_FULL`, `RESULT\_FORMAT\_PDF` and `RESULT\_FORMAT\_JPEG`, `isGalleryImportAllowed = true`.

\- \*\*Persistence:\*\* Room Database for document metadata + app-private internal storage (`filesDir/scans/`) for PDFs and cover thumbnails.

\- \*\*Architecture:\*\* Clean MVVM (`data/`, `domain/`, `ui/`) with Kotlin Coroutines \& StateFlow.



\## 2. Hard Engineering Prohibitions (Zero Tolerance)

\- \*\*NO custom camera/OpenCV/manual edge-detection code\*\* in Phase 1–2. Delegate capture, edge detection, perspective warp, shadow/finger removal, and filters 100% to ML Kit Document Scanner.

\- \*\*NO dead buttons, NO stub screens, NO "Coming Soon" placeholders, NO fake/seeded sample documents.\*\* Every visible button must execute real, tested functionality.

\- \*\*NO cloud upload, NO analytics, NO ads, NO watermarks.\*\* 100% offline-first.

\- \*\*NO hardcoded English-only UI:\*\* Default UI is \*\*Arabic (RTL)\*\* with full `strings.xml` (`values/` and `values-ar/`).



\## 3. Visual \& Dark Mode Standard

\- \*\*Clean Material 3 UI\*\* with generous spacing and zero clutter.

\- \*\*Comfortable Slate Dark Theme (NOT pitch-black `#000000`):\*\*

&#x20; - Background: `#14181F`

&#x20; - Surface / Cards / Bottom Sheets: `#1E242E`

&#x20; - Subtle Borders / Dividers: `#283340`

&#x20; - Primary Text: `#F1F5F9`

&#x20; - Secondary Text: `#94A3B8`

&#x20; - Primary Accent: `#2DD4BF` (Teal)



\## 4. Mandatory Verification Gate (Before Reporting Done)

Every phase MUST pass locally before you conclude:

1\. `./gradlew assembleDebug` exits 0 with zero errors.

2\. `./gradlew testDebugUnitTest` exits 0 with all unit tests passing.

3\. No unreferenced/dead UI controls exist in the audited screens.

