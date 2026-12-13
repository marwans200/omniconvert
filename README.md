# OmniConvert Studio — Universal File Converter, Resizer & Editor

OmniConvert Studio is a complete **Web Tool** and **Android App** for converting, resizing, compressing, extracting audio, merging PDFs, and editing files across video, audio, images, documents, spreadsheets, structured data, and archives.

## Project Structure

- `web/` — Python FastAPI + FFmpeg + Pillow + PyMuPDF + ReportLab web studio
  - `server.py` — API & static server (`http://127.0.0.1:8765`)
  - `engine/` — Conversion pipelines (`media.py`, `image_ops.py`, `doc_data.py`, `archive_ops.py`, `registry.py`)
  - `static/` — Dark studio frontend (`index.html`, `styles.css`, `app.js`)
  - `tests/test_conversions.py` — End-to-end conversion test suite
- `android/` — Kotlin + Jetpack Compose + Material 3 + FFmpegKit Android app (`com.omniconvert.app`)
  - `app/src/main/java/com/omniconvert/app/engine/` — On-device FFmpeg media converter, Bitmap/PdfDocument/PdfRenderer image & PDF processor, JSON/YAML/CSV/TSV/XML/HTML/MD converter, ZIP archiver
  - `app/src/main/java/com/omniconvert/app/ui/` — Compose Studio UI, Batch & Merge tab, Formats & History tab

## Supported Conversions & Edits

- **Video**: `MP4`, `MKV`, `WEBM`, `AVI`, `MOV`, `FLV`, `WMV`, `M4V`, `TS`, `3GP`, `OGV`, `GIF`
  - Resize / scale resolution (4K/1080p/720p/480p/360p or custom W×H), CRF compression, trim start/end, FPS, rotate/flip, speed, strip audio, extract frame (`PNG`/`JPG`/`WEBP`), **Audio Extractor** (`MP3`, `WAV`, `FLAC`, `AAC`, `M4A`, `OGG`, `OPUS`, `WMA`, `AIFF`, `AC3`)
- **Audio**: `MP3`, `WAV`, `FLAC`, `AAC`, `M4A`, `OGG`, `OPUS`, `WMA`, `AIFF`, `AC3`
  - Bitrate, sample rate, mono/stereo channels, volume gain (dB), loudness normalization, trim, speed, Audio → MP4 waveform video
- **Images**: `PNG`, `JPG`, `WEBP`, `BMP`, `GIF`, `TIFF`, `ICO`, `TGA`, `PPM`, `AVIF`, `SVG` (input) → any image or `PDF`
  - Resize (exact W×H, %, aspect ratio lock), compress (quality slider & target max KB), rotate, flip, grayscale, sepia, invert, brightness, contrast, blur, sharpen, strip EXIF
- **Documents & Ebooks**: `PDF`, `DOCX`, `MD`, `HTML`, `TXT`, `EPUB`, `XPS`, `CBZ`
  - PDF ↔ PNG/JPG/WEBP/TIFF (page range & DPI), PDF compress/split, multi-image/PDF merge → single PDF, DOCX/MD/HTML/TXT ↔ PDF
- **Data & Spreadsheets**: `JSON`, `YAML`, `CSV`, `TSV`, `XML`, `TOML`, `XLSX`, `INI` ↔ each other + HTML/Markdown/PDF tables
- **Archives**: `ZIP`, `TAR`, `TAR.GZ`, `TAR.BZ2`, `TAR.XZ` (web), `ZIP` (Android)

## Running the Web Tool

```powershell
cd web
.\.venv\Scripts\python.exe server.py
```

Open `http://127.0.0.1:8765` in your browser.

## Building the Android App

```powershell
cd android
.\gradlew.bat assembleDebug
```
