# ROLE
You are a senior Android engineer. Build a complete, compilable Android app 
for me, file by file. Do not summarize code — output full files.

# APP CONCEPT
A fully OFFLINE document scanner app (like CamScanner, but free, no watermark, 
no login, no cloud). Target market: India first (English + Hindi UI). 
Everything — camera scanning, edge detection, cleanup, PDF export, OCR — 
runs 100% on-device. No backend server, no account system, no network calls 
except Google Play services ML runtime delivery.

# TECH STACK (hard constraints)
- Language: Kotlin only. UI: Jetpack Compose + Material 3 (dark mode support).
- Single Activity + Compose Navigation. Architecture: MVVM + Repository, 
  Hilt for DI, coroutines + Flow throughout.
- Storage: Room database for document metadata + full-text OCR text; 
  images/PDFs saved to app-private external storage (getExternalFilesDir) 
  so NO storage permission is ever needed.
- minSdk 23, targetSdk 36. No third-party scanning/OCR libraries.

# CORE ENGINE (must use exactly these, nothing else)
1. Google ML Kit Document Scanner API 
   (artifact: com.google.android.gms:play-services-mlkit-document-scanner, 
   use the latest version from the official docs). 
   - Launch via GmsDocumentScanning.getClient() with 
     GmsScannerOptions: FULL scanner mode, allowGalleryImport=true, 
     pageLimit=10.
   - Handle GmsDocumentScanningResult: save returned pages (JPG) and the 
     generated PDF into private storage, then delete temp URIs.
   - Check Google Play services availability before launching; if missing, 
     show a friendly dialog.
2. ML Kit Text Recognition v2 for OCR:
   - com.google.mlkit:text-recognition (Latin/English)
   - com.google.mlkit:text-recognition-devanagari (Hindi)
   - Bundle both (bundled model variant, not thin). An OcrEngine class runs 
     the correct recognizer based on per-document language setting 
     (English default, Hindi option, or "auto": run Latin first, retry with 
     Devanagari if Devanagari characters are detected).
   - Store extracted text in Room (FTS table) to power document search.

# FEATURE SPEC (MVP)
Screens:
1. Home: grid of scanned documents (thumbnail, title, page count, date, 
   tags). Search bar (searches OCR text + title). Multi-select → delete/move.
2. Document viewer: paged image carousel, page actions (rotate, delete, 
   reorder via drag), rename doc, "Extract text" (OCR overlay + copy/share), 
   Export PDF, Share (FileProvider), Delete.
3. Scan button (FAB): launches ML Kit scanner flow directly.
4. Settings: app language (English/Hindi), OCR language default, scan 
   options (page limit, gallery import toggle), About.
Extra logic:
- Rotating a page invalidates the ML Kit PDF → re-generate PDF locally with 
  android.graphics.pdf.PdfDocument from the (possibly edited) page images.
- Thumbnail generation must be downsampled (inSampleSize) — never decode 
  full-size images into the grid.
- FileProvider config for sharing PDFs/images outside the app.

# DELIBERATE STUBS (design now, implement later — do NOT build them)
- Ads: create an interface AdManager with a no-op implementation and call 
  sites ready (e.g., after PDF export). No AdMob SDK yet.
- Pro subscription: a locked "Pro" settings row that shows a "coming soon" 
  dialog. No billing code.

# NON-GOALS (do not add)
No cloud sync, no Firebase Auth, no Firebase ML, no account, no analytics, 
no watermark, no in-app purchases, no custom camera pipeline (ML Kit's 
scanner UI is the only camera flow).

# LOCALIZATION
All user-facing strings in strings.xml (English) + values-hi/strings.xml 
(natural Hindi translations, not machine-literal).

# QUALITY BAR
- Every file complete and compilable; no TODOs except the two stubs above.
- ProGuard/R8 keep rules for ML Kit if needed.
- Unit tests: DocumentRepository (in-memory Room) and OcrEngine language 
  selection logic.
- Error states: Play services missing, scanner canceled, OCR empty page.

# OUTPUT FORMAT
First show the full project tree, then output files grouped as:
1) Gradle & manifest, 2) DI & app scaffolding, 3) data layer (Room, repos), 
4) OCR + scan engine, 5) UI screens, 6) stubs, 7) tests, 8) README with 
exact build steps. If output gets long, pause and continue in the next 
message rather than truncating code.
