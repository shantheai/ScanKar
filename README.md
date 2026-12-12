# ScanKar

**ScanKar** (`v0.0.1`, package `com.scankar.com`) is a 100% offline Android document scanner designed for India first with full English and Hindi localization.

## Features
- **On-Device Document Scanning**: Powered by Google ML Kit Document Scanner (`FULL` mode, gallery import, configurable page limit) with automatic Google Play services availability checks.
- **Offline Bilingual OCR**: Bundled ML Kit Text Recognition v2 for both **Latin (English)** and **Devanagari (Hindi)** scripts, including an **Auto** mode that runs Latin first and retries with Devanagari when Hindi script is detected.
- **Instant Full-Text Search**: Room + SQLite FTS4 indexes document titles, tags, and extracted OCR text locally.
- **Folders, Tags & Multi-Select**: Pre-seeded Indian-context folders (*IDs, Bills, Notes, Receipts*) plus custom folders, tags, and long-press multi-select Move/Delete.
- **Page Editing & Watermark-Free PDF Export**: Rotate 90°, delete pages, and drag-and-drop reorder pages. Any page edit automatically invalidates the scanner PDF and regenerates a clean multi-page PDF locally via `android.graphics.pdf.PdfDocument`. Exports directly to `Downloads/ScanKar` without requiring storage permissions, and shares via `FileProvider`.
- **Zero Cloud / Zero Login**: All JPEGs, downsampled thumbnails (`inSampleSize`), and PDFs remain strictly inside app-private storage (`getExternalFilesDir`).

## Requirements
- **JDK**: 17+ (compileOptions targets Java 11 bytecode)
- **Android SDK**: `compileSdk 36`, `targetSdk 36`, `minSdk 23`
- **Device**: Android 6.0+ with Google Play services (minimum 1.7 GB RAM for ML Kit Document Scanner)

## Build & Test Steps

1. **Assemble Debug APK**:
   ```bash
   ./gradlew :app:assembleDebug
   ```
   Output APK: `app/build/outputs/apk/debug/app-debug.apk`

2. **Run Unit & Robolectric Tests**:
   ```bash
   ./gradlew :app:testDebugUnitTest
   ```
   Runs `OcrEngineTest`, `DocumentRepositoryTest` (in-memory Room + FTS4), and `ExampleRobolectricTest`.

3. **Assemble Release APK / App Bundle**:
   ```bash
   ./gradlew :app:assembleRelease
   # or
   ./gradlew :app:bundleRelease
   ```

## Deliberate Stubs
- `AdManager` / `NoOpAdManager`: Hooked into post-PDF export and post-scan flows with zero ad SDK dependencies.
- **ScanKar Pro**: Locked row in Settings displaying a "Coming soon" dialog with zero billing dependencies.
