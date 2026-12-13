"""
Universal file format registry, MIME/extension detection, and conversion compatibility graph.
"""

from __future__ import annotations

from dataclasses import dataclass, asdict
from typing import Dict, List


@dataclass(frozen=True)
class FormatInfo:
    ext: str
    label: str
    category: str  # video | audio | image | document | data | archive
    mime: str
    description: str


FORMATS: Dict[str, FormatInfo] = {
    # Video
    "mp4": FormatInfo("mp4", "MP4", "video", "video/mp4", "H.264/AAC universal video"),
    "mkv": FormatInfo("mkv", "MKV", "video", "video/x-matroska", "Matroska multimedia container"),
    "webm": FormatInfo("webm", "WEBM", "video", "video/webm", "VP9/Opus web video"),
    "avi": FormatInfo("avi", "AVI", "video", "video/x-msvideo", "Audio Video Interleave"),
    "mov": FormatInfo("mov", "MOV", "video", "video/quicktime", "Apple QuickTime movie"),
    "flv": FormatInfo("flv", "FLV", "video", "video/x-flv", "Flash video container"),
    "wmv": FormatInfo("wmv", "WMV", "video", "video/x-ms-wmv", "Windows Media Video"),
    "m4v": FormatInfo("m4v", "M4V", "video", "video/x-m4v", "MPEG-4 video"),
    "ts": FormatInfo("ts", "MPEG-TS", "video", "video/mp2t", "MPEG Transport Stream"),
    "3gp": FormatInfo("3gp", "3GP", "video", "video/3gpp", "Mobile 3GPP video"),
    "ogv": FormatInfo("ogv", "OGV", "video", "video/ogg", "Ogg Theora video"),

    # Audio
    "mp3": FormatInfo("mp3", "MP3", "audio", "audio/mpeg", "MPEG-1 Audio Layer III"),
    "wav": FormatInfo("wav", "WAV", "audio", "audio/wav", "Uncompressed PCM waveform"),
    "flac": FormatInfo("flac", "FLAC", "audio", "audio/flac", "Lossless audio codec"),
    "aac": FormatInfo("aac", "AAC", "audio", "audio/aac", "Advanced Audio Coding"),
    "m4a": FormatInfo("m4a", "M4A", "audio", "audio/mp4", "MPEG-4 audio"),
    "ogg": FormatInfo("ogg", "OGG", "audio", "audio/ogg", "Ogg Vorbis audio"),
    "opus": FormatInfo("opus", "OPUS", "audio", "audio/opus", "Opus interactive audio"),
    "wma": FormatInfo("wma", "WMA", "audio", "audio/x-ms-wma", "Windows Media Audio"),
    "aiff": FormatInfo("aiff", "AIFF", "audio", "audio/aiff", "Audio Interchange File Format"),
    "ac3": FormatInfo("ac3", "AC3", "audio", "audio/ac3", "Dolby Digital AC-3"),
    "amr": FormatInfo("amr", "AMR", "audio", "audio/amr", "Adaptive Multi-Rate speech"),

    # Image
    "png": FormatInfo("png", "PNG", "image", "image/png", "Lossless raster with alpha"),
    "jpg": FormatInfo("jpg", "JPG", "image", "image/jpeg", "Compressed JPEG photo"),
    "jpeg": FormatInfo("jpeg", "JPEG", "image", "image/jpeg", "Compressed JPEG photo"),
    "webp": FormatInfo("webp", "WEBP", "image", "image/webp", "Modern web image format"),
    "gif": FormatInfo("gif", "GIF", "image", "image/gif", "Animated / palette graphics"),
    "bmp": FormatInfo("bmp", "BMP", "image", "image/bmp", "Bitmap raster image"),
    "tiff": FormatInfo("tiff", "TIFF", "image", "image/tiff", "High-precision raster"),
    "tif": FormatInfo("tif", "TIF", "image", "image/tiff", "High-precision raster"),
    "ico": FormatInfo("ico", "ICO", "image", "image/x-icon", "Windows/Favicon multi-size icon"),
    "tga": FormatInfo("tga", "TGA", "image", "image/x-tga", "Truevision TGA raster"),
    "ppm": FormatInfo("ppm", "PPM", "image", "image/x-portable-pixmap", "Portable Pixmap"),
    "avif": FormatInfo("avif", "AVIF", "image", "image/avif", "AV1 Image File Format"),
    "svg": FormatInfo("svg", "SVG", "image", "image/svg+xml", "Scalable Vector Graphics"),

    # Document & Ebook
    "pdf": FormatInfo("pdf", "PDF", "document", "application/pdf", "Portable Document Format"),
    "docx": FormatInfo("docx", "DOCX", "document", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "Microsoft Word document"),
    "md": FormatInfo("md", "Markdown", "document", "text/markdown", "Markdown formatted text"),
    "html": FormatInfo("html", "HTML", "document", "text/html", "HyperText Markup Language"),
    "htm": FormatInfo("htm", "HTM", "document", "text/html", "HyperText Markup Language"),
    "txt": FormatInfo("txt", "TXT", "document", "text/plain", "Plain UTF-8 text"),
    "epub": FormatInfo("epub", "EPUB", "document", "application/epub+zip", "Electronic publication ebook"),
    "xps": FormatInfo("xps", "XPS", "document", "application/oxps", "Open XML Paper Specification"),
    "cbz": FormatInfo("cbz", "CBZ", "document", "application/vnd.comicbook+zip", "Comic book archive"),

    # Structured Data & Spreadsheets
    "json": FormatInfo("json", "JSON", "data", "application/json", "JavaScript Object Notation"),
    "yaml": FormatInfo("yaml", "YAML", "data", "application/x-yaml", "YAML Ain't Markup Language"),
    "yml": FormatInfo("yml", "YML", "data", "application/x-yaml", "YAML Ain't Markup Language"),
    "csv": FormatInfo("csv", "CSV", "data", "text/csv", "Comma-Separated Values"),
    "tsv": FormatInfo("tsv", "TSV", "data", "text/tab-separated-values", "Tab-Separated Values"),
    "xml": FormatInfo("xml", "XML", "data", "application/xml", "Extensible Markup Language"),
    "toml": FormatInfo("toml", "TOML", "data", "application/toml", "Tom's Obvious Minimal Language"),
    "xlsx": FormatInfo("xlsx", "XLSX", "data", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "Microsoft Excel spreadsheet"),
    "ini": FormatInfo("ini", "INI", "data", "text/plain", "INI configuration file"),

    # Archives
    "zip": FormatInfo("zip", "ZIP", "archive", "application/zip", "ZIP compressed archive"),
    "tar": FormatInfo("tar", "TAR", "archive", "application/x-tar", "Unix tape archive"),
    "tar.gz": FormatInfo("tar.gz", "TAR.GZ", "archive", "application/gzip", "Gzipped tar archive"),
    "tgz": FormatInfo("tgz", "TGZ", "archive", "application/gzip", "Gzipped tar archive"),
    "tar.bz2": FormatInfo("tar.bz2", "TAR.BZ2", "archive", "application/x-bzip2", "Bzip2 tar archive"),
    "tar.xz": FormatInfo("tar.xz", "TAR.XZ", "archive", "application/x-xz", "XZ/LZMA tar archive"),
}


VIDEO_TARGETS = ["mp4", "mkv", "webm", "avi", "mov", "flv", "wmv", "m4v", "ts", "3gp", "ogv", "gif"]
AUDIO_TARGETS = ["mp3", "wav", "flac", "aac", "m4a", "ogg", "opus", "wma", "aiff", "ac3"]
IMAGE_TARGETS = ["png", "jpg", "webp", "bmp", "gif", "tiff", "ico", "tga", "ppm", "avif", "pdf"]
DOC_TEXT_TARGETS = ["pdf", "docx", "html", "md", "txt"]
DATA_TARGETS = ["json", "yaml", "csv", "tsv", "xml", "toml", "xlsx", "html", "md", "pdf", "txt"]
ARCHIVE_TARGETS = ["zip", "tar", "tar.gz", "tar.bz2", "tar.xz"]


def normalize_ext(filename_or_ext: str) -> str:
    lower = filename_or_ext.strip().lower().lstrip(".")
    for multi in ("tar.gz", "tar.bz2", "tar.xz"):
        if lower.endswith(multi):
            return multi
    if "." in lower:
        lower = lower.rsplit(".", 1)[-1]
    return lower


def get_targets_for(ext: str) -> List[str]:
    ext = normalize_ext(ext)
    info = FORMATS.get(ext)
    if not info:
        # Unknown text/binary fallback: allow wrapping in archive or converting as text
        return ["zip", "tar.gz", "txt", "pdf"]

    cat = info.category
    if cat == "video":
        return VIDEO_TARGETS + AUDIO_TARGETS + ["png", "jpg", "webp", "zip"]
    if cat == "audio":
        return AUDIO_TARGETS + ["mp4", "zip"]
    if ext == "svg":
        return ["png", "jpg", "webp", "bmp", "tiff", "ico", "pdf", "txt", "zip"]
    if cat == "image":
        targets = list(IMAGE_TARGETS)
        if ext == "gif":
            targets += ["mp4", "webm", "mkv"]
        targets.append("zip")
        return list(dict.fromkeys(targets))
    if ext == "pdf":
        return ["pdf", "png", "jpg", "webp", "tiff", "txt", "html", "md", "docx", "zip"]
    if ext in ("epub", "xps", "cbz"):
        return ["pdf", "png", "jpg", "webp", "txt", "html", "zip"]
    if cat == "document":
        return DOC_TEXT_TARGETS + ["zip"]
    if cat == "data":
        return DATA_TARGETS + ["zip"]
    if cat == "archive":
        return ARCHIVE_TARGETS
    return ["zip", "txt", "pdf"]


def get_catalog_payload() -> dict:
    return {
        "formats": {k: asdict(v) for k, v in FORMATS.items()},
        "categories": {
            "video": VIDEO_TARGETS,
            "audio": AUDIO_TARGETS,
            "image": IMAGE_TARGETS,
            "document": DOC_TEXT_TARGETS,
            "data": DATA_TARGETS,
            "archive": ARCHIVE_TARGETS,
        },
    }
