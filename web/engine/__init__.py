"""
Unified OmniConvert conversion dispatcher.
"""

from __future__ import annotations

from pathlib import Path
from typing import Any, Dict, List, Tuple

from .archive_ops import convert_archive, pack_files, probe_archive
from .doc_data import convert_document, convert_data, merge_pdfs, probe_document
from .image_ops import convert_image, merge_images_to_pdf, probe_image
from .media import convert_media, probe_media
from .registry import FORMATS, normalize_ext


def inspect_file(path: Path, filename: str) -> Dict[str, Any]:
    ext = normalize_ext(filename)
    info = FORMATS.get(ext)
    meta: Dict[str, Any] = {
        "filename": filename,
        "extension": ext,
        "category": info.category if info else "unknown",
        "size_bytes": path.stat().st_size,
    }
    try:
        if info and info.category in ("video", "audio"):
            meta["details"] = probe_media(path)
        elif info and info.category == "image":
            meta["details"] = probe_image(path, ext)
        elif info and info.category in ("document", "data"):
            meta["details"] = probe_document(path, ext)
        elif info and info.category == "archive":
            meta["details"] = probe_archive(path, ext)
        else:
            meta["details"] = {}
    except Exception as exc:
        meta["details"] = {"probe_warning": str(exc)}
    return meta


def convert_file(
    input_path: Path,
    output_path: Path,
    source_filename: str,
    target_ext: str,
    options: Dict[str, Any] | None = None,
) -> Path:
    opts = options or {}
    source_ext = normalize_ext(source_filename)
    target = normalize_ext(target_ext)

    src_info = FORMATS.get(source_ext)
    src_cat = src_info.category if src_info else "unknown"

    # Any -> Archive wrapping
    if target in ("zip", "tar", "tar.gz", "tgz", "tar.bz2", "tar.xz"):
        if src_cat == "archive":
            return convert_archive(input_path, output_path, source_ext, target)
        # Special case: PDF -> ZIP (render pages into zip)
        if source_ext in ("pdf", "epub", "xps", "cbz") and target == "zip":
            return convert_document(input_path, output_path, source_ext, "png", opts)
        return convert_archive(input_path, output_path, source_ext, target)

    if src_cat in ("video", "audio"):
        return convert_media(input_path, output_path, source_ext, target, opts)

    if src_cat == "image":
        if source_ext == "gif" and target in ("mp4", "webm", "mkv"):
            return convert_media(input_path, output_path, source_ext, target, opts)
        if target == "txt":
            # Base64 text export for image
            import base64
            b64 = base64.b64encode(input_path.read_bytes()).decode("ascii")
            output_path.write_text(f"data:{src_info.mime};base64,{b64}", encoding="utf-8")
            return output_path
        return convert_image(input_path, output_path, source_ext, target, opts)

    if src_cat == "document":
        return convert_document(input_path, output_path, source_ext, target, opts)

    if src_cat == "data":
        return convert_data(input_path, output_path, source_ext, target, opts)

    # Fallback for unknown text/binary
    return convert_document(input_path, output_path, "txt", target, opts)


def convert_batch_combined(
    files: List[Tuple[Path, str]],
    output_path: Path,
    mode: str,
    target_ext: str,
    options: Dict[str, Any] | None = None,
) -> Path:
    """
    Combine multiple files:
    - mode == 'merge_pdf': merge images and/or PDFs into one PDF
    - mode == 'pack_archive': pack all files into zip/tar/tar.gz
    """
    opts = options or {}
    if mode == "merge_pdf":
        import tempfile
        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = Path(tmp)
            pdf_parts: List[Path] = []
            for idx, (p, name) in enumerate(files):
                ext = normalize_ext(name)
                if ext == "pdf":
                    pdf_parts.append(p)
                else:
                    part_pdf = tmp_dir / f"part_{idx:03d}.pdf"
                    convert_file(p, part_pdf, name, "pdf", opts)
                    pdf_parts.append(part_pdf)
            return merge_pdfs(pdf_parts, output_path)

    return pack_files([p for p, _ in files], output_path, normalize_ext(target_ext))
