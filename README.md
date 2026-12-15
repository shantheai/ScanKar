# ScanKaro

**Version:** `0.1.1`  
**Package:** `in.scankaro.app`

ScanKaro is a 100% offline Android document scanner, Table-to-Excel converter, and Searchable PDF suite built with Kotlin, Jetpack Compose, Material 3, Room, CameraX, PdfBox-Android, and on-device ML Kit.

## Key Capabilities
- **Dual Offline Scanning Stacks:** Google ML Kit Document Scanner (up to 30 pages per session; note that the first scan on some devices may download the ML Kit scanner module via Google Play Services) plus a built-in CameraX Studio with live edge detection, continuous Mega Scan auto-capture, 4-corner perspective homography, shadow flattening, and Sauvola adaptive binarization.
- **Table-to-Excel Studio:** On-device geometric layout analysis turns scanned bills and logs into editable grids with row/column editing, merge, undo/redo, clipboard copy, and genuine multi-sheet `.xlsx` export.
- **Bilingual English & Hindi OCR:** Bundled Latin and Devanagari text recognition with Auto script detection, illumination pre-pass, block-level editing, word count, find-in-document, and full-text local search (Room FTS4, excluding locked document OCR text).
- **Searchable PDF, Lossless PDF Tools & Office Export:** Export Searchable PDFs (invisible per-word OCR text layer with bundled Devanagari font coverage), Word (`.docx`), Excel (`.xlsx`), PowerPoint (`.pptx`), or `.txt`; run lossless vector PDF merge/extract/rotate, AES-256 PDF protection, target-KB government portal compression, and native page-range printing.
- **Vault Security & Encrypted Backups:** 4/6-digit PBKDF2 PIN + Class-3 biometric app lock, per-document lock, screenshot protection (`FLAG_SECURE`), hardware keystore corruption recovery, and streaming AES-GCM `.scankaro` offline backups.
- **Privacy First:** Zero `INTERNET` permission in the manifest, zero cloud uploads, zero watermarks, and zero storage permissions required.
