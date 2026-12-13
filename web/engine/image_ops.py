"""
Image & vector conversion, resizing, cropping, filtering, compression, and PDF export.
"""

from __future__ import annotations

import io
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

import pymupdf as fitz
from PIL import Image, ImageEnhance, ImageFilter, ImageOps


def probe_image(path: Path, ext: str) -> Dict[str, Any]:
    if ext == "svg":
        doc = fitz.open(str(path))
        page = doc[0]
        rect = page.rect
        doc.close()
        return {"width": int(rect.width), "height": int(rect.height), "mode": "Vector SVG"}

    with Image.open(path) as img:
        frames = getattr(img, "n_frames", 1)
        return {
            "width": img.width,
            "height": img.height,
            "mode": img.mode,
            "format": img.format,
            "frames": frames,
        }


def _load_image(path: Path, ext: str, dpi: int = 150) -> Image.Image:
    if ext == "svg":
        doc = fitz.open(str(path))
        page = doc[0]
        zoom = dpi / 72.0
        pix = page.get_pixmap(matrix=fitz.Matrix(zoom, zoom), alpha=True)
        img = Image.frombytes("RGBA", (pix.width, pix.height), pix.samples)
        doc.close()
        return img

    img = Image.open(path)
    img = ImageOps.exif_transpose(img)
    return img.copy()


def _apply_edits(img: Image.Image, options: Dict[str, Any]) -> Image.Image:
    has_alpha = img.mode in ("RGBA", "LA") or ("transparency" in img.info)
    working = img.convert("RGBA" if has_alpha else "RGB")

    # 1. Crop (normalized or pixel)
    cx = options.get("crop_x")
    cy = options.get("crop_y")
    cw = options.get("crop_w")
    ch = options.get("crop_h")
    if all(v is not None and str(v) != "" for v in (cx, cy, cw, ch)):
        x0 = max(0, int(cx))
        y0 = max(0, int(cy))
        x1 = min(working.width, x0 + max(1, int(cw)))
        y1 = min(working.height, y0 + max(1, int(ch)))
        if x1 > x0 and y1 > y0:
            working = working.crop((x0, y0, x1, y1))

    # 2. Rotate & Flip
    rotate_deg = float(options.get("rotate") or 0)
    if rotate_deg % 360 != 0:
        # Negative because PIL rotates counter-clockwise while UI expects clockwise
        working = working.rotate(-rotate_deg, expand=True, resample=Image.Resampling.BICUBIC)

    if options.get("flip_h"):
        working = ImageOps.mirror(working)
    if options.get("flip_v"):
        working = ImageOps.flip(working)

    # 3. Resize
    scale_pct = options.get("scale_percent")
    req_w = options.get("width")
    req_h = options.get("height")
    keep_aspect = options.get("keep_aspect", True)

    if scale_pct and float(scale_pct) != 100.0:
        factor = max(0.01, float(scale_pct) / 100.0)
        new_w = max(1, int(round(working.width * factor)))
        new_h = max(1, int(round(working.height * factor)))
        working = working.resize((new_w, new_h), Image.Resampling.LANCZOS)
    elif req_w or req_h:
        w = int(req_w) if req_w else None
        h = int(req_h) if req_h else None
        if keep_aspect:
            if w and h:
                working.thumbnail((w, h), Image.Resampling.LANCZOS)
            elif w:
                ratio = w / working.width
                working = working.resize((w, max(1, int(round(working.height * ratio)))), Image.Resampling.LANCZOS)
            elif h:
                ratio = h / working.height
                working = working.resize((max(1, int(round(working.width * ratio))), h), Image.Resampling.LANCZOS)
        else:
            final_w = w or working.width
            final_h = h or working.height
            working = working.resize((max(1, final_w), max(1, final_h)), Image.Resampling.LANCZOS)

    # 4. Filters & Enhancements
    alpha_band = working.getchannel("A") if working.mode == "RGBA" else None
    rgb = working.convert("RGB")

    brightness = float(options.get("brightness") or 1.0)
    if abs(brightness - 1.0) > 1e-2:
        rgb = ImageEnhance.Brightness(rgb).enhance(brightness)

    contrast = float(options.get("contrast") or 1.0)
    if abs(contrast - 1.0) > 1e-2:
        rgb = ImageEnhance.Contrast(rgb).enhance(contrast)

    saturation = float(options.get("saturation") or 1.0)
    if abs(saturation - 1.0) > 1e-2:
        rgb = ImageEnhance.Color(rgb).enhance(saturation)

    if options.get("grayscale"):
        rgb = ImageOps.grayscale(rgb).convert("RGB")

    if options.get("sepia"):
        sepia_matrix = (
            0.393, 0.769, 0.189, 0,
            0.349, 0.686, 0.168, 0,
            0.272, 0.534, 0.131, 0,
        )
        rgb = rgb.convert("RGB", sepia_matrix)

    if options.get("invert"):
        rgb = ImageOps.invert(rgb)

    blur_radius = float(options.get("blur") or 0.0)
    if blur_radius > 0:
        rgb = rgb.filter(ImageFilter.GaussianBlur(radius=min(blur_radius, 25.0)))

    if options.get("sharpen"):
        rgb = rgb.filter(ImageFilter.UnsharpMask(radius=1.5, percent=140, threshold=3))

    if alpha_band is not None:
        rgb.putalpha(alpha_band)
        return rgb
    return rgb


def _save_with_target_kb(
    img: Image.Image,
    output_path: Path,
    pil_format: str,
    quality: int,
    target_kb: Optional[int],
    save_kwargs: Dict[str, Any],
) -> None:
    if not target_kb or pil_format not in ("JPEG", "WEBP", "AVIF"):
        img.save(output_path, format=pil_format, quality=quality, **save_kwargs)
        return

    target_bytes = int(target_kb) * 1024
    low, high = 5, min(95, quality)
    best_data: Optional[bytes] = None

    while low <= high:
        mid = (low + high) // 2
        buf = io.BytesIO()
        img.save(buf, format=pil_format, quality=mid, **save_kwargs)
        data = buf.getvalue()
        if len(data) <= target_bytes:
            best_data = data
            low = mid + 1
        else:
            high = mid - 1

    if best_data is None:
        buf = io.BytesIO()
        img.save(buf, format=pil_format, quality=5, **save_kwargs)
        best_data = buf.getvalue()

    output_path.write_bytes(best_data)


def convert_image(
    input_path: Path,
    output_path: Path,
    source_ext: str,
    target_ext: str,
    options: Dict[str, Any],
) -> Path:
    dpi = int(options.get("dpi") or 150)
    img = _load_image(input_path, source_ext, dpi=dpi)
    edited = _apply_edits(img, options)

    quality = max(1, min(100, int(options.get("quality") or 88)))
    target_kb = int(options["target_kb"]) if options.get("target_kb") else None
    strip_exif = bool(options.get("strip_exif", False))

    if target_ext in ("jpg", "jpeg"):
        flat = edited.convert("RGB")
        if edited.mode == "RGBA":
            bg = Image.new("RGB", edited.size, (255, 255, 255))
            bg.paste(edited, mask=edited.split()[3])
            flat = bg
        kwargs: Dict[str, Any] = {"optimize": True, "progressive": True}
        if not strip_exif and "exif" in img.info:
            kwargs["exif"] = img.info["exif"]
        _save_with_target_kb(flat, output_path, "JPEG", quality, target_kb, kwargs)
        return output_path

    if target_ext == "png":
        # Compress level 0-9 derived from quality
        compress_level = max(1, min(9, int(round((100 - quality) / 11)) + 1))
        edited.save(output_path, format="PNG", optimize=True, compress_level=compress_level)
        return output_path

    if target_ext == "webp":
        lossless = quality >= 98 and not target_kb
        _save_with_target_kb(
            edited,
            output_path,
            "WEBP",
            quality,
            target_kb,
            {"lossless": lossless, "method": 4},
        )
        return output_path

    if target_ext == "avif":
        _save_with_target_kb(edited, output_path, "AVIF", quality, target_kb, {})
        return output_path

    if target_ext == "ico":
        ico_img = edited.convert("RGBA")
        ico_img.save(output_path, format="ICO", sizes=[(256, 256), (128, 128), (64, 64), (32, 32), (16, 16)])
        return output_path

    if target_ext == "pdf":
        rgb = edited.convert("RGB")
        if edited.mode == "RGBA":
            bg = Image.new("RGB", edited.size, (255, 255, 255))
            bg.paste(edited, mask=edited.split()[3])
            rgb = bg
        rgb.save(output_path, format="PDF", resolution=float(dpi))
        return output_path

    if target_ext in ("bmp", "tga", "ppm"):
        edited.convert("RGB").save(output_path, format=target_ext.upper())
        return output_path

    if target_ext in ("tiff", "tif"):
        edited.save(output_path, format="TIFF", compression="tiff_deflate")
        return output_path

    if target_ext == "gif":
        edited.convert("RGBA").save(output_path, format="GIF")
        return output_path

    edited.save(output_path)
    return output_path


def merge_images_to_pdf(image_paths: List[Tuple[Path, str]], output_path: Path, options: Dict[str, Any]) -> Path:
    dpi = int(options.get("dpi") or 150)
    pages: List[Image.Image] = []
    for p, ext in image_paths:
        im = _load_image(p, ext, dpi=dpi)
        im = _apply_edits(im, options)
        if im.mode == "RGBA":
            bg = Image.new("RGB", im.size, (255, 255, 255))
            bg.paste(im, mask=im.split()[3])
            im = bg
        else:
            im = im.convert("RGB")
        pages.append(im)

    if not pages:
        raise ValueError("No images provided to merge into PDF.")

    pages[0].save(output_path, format="PDF", resolution=float(dpi), save_all=True, append_images=pages[1:])
    return output_path
