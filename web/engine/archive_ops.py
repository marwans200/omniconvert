"""
Archive creation, inspection, extraction, and format repacking (ZIP / TAR / TAR.GZ / TAR.BZ2 / TAR.XZ).
"""

from __future__ import annotations

import shutil
import tarfile
import tempfile
import zipfile
from pathlib import Path
from typing import Any, Dict, List


def probe_archive(path: Path, ext: str) -> Dict[str, Any]:
    entries: List[str] = []
    if ext == "zip":
        with zipfile.ZipFile(path, "r") as zf:
            entries = zf.namelist()
    elif ext in ("tar", "tar.gz", "tgz", "tar.bz2", "tar.xz"):
        with tarfile.open(path, "r:*") as tf:
            entries = tf.getnames()
    return {"file_count": len(entries), "preview_entries": entries[:15]}


def _safe_extract(input_path: Path, source_ext: str, dest_dir: Path) -> None:
    if source_ext == "zip":
        with zipfile.ZipFile(input_path, "r") as zf:
            for member in zf.infolist():
                target = (dest_dir / member.filename).resolve()
                if not str(target).startswith(str(dest_dir.resolve())):
                    continue
                zf.extract(member, dest_dir)
        return

    with tarfile.open(input_path, "r:*") as tf:
        for member in tf.getmembers():
            target = (dest_dir / member.name).resolve()
            if not str(target).startswith(str(dest_dir.resolve())):
                continue
            tf.extract(member, dest_dir, filter="data")


def pack_files(paths: List[Path], output_path: Path, target_ext: str) -> Path:
    if target_ext == "zip":
        with zipfile.ZipFile(output_path, "w", compression=zipfile.ZIP_DEFLATED) as zf:
            for p in paths:
                if p.is_dir():
                    for sub in p.rglob("*"):
                        if sub.is_file():
                            zf.write(sub, sub.relative_to(p.parent))
                else:
                    zf.write(p, p.name)
        return output_path

    mode_map = {
        "tar": "w",
        "tar.gz": "w:gz",
        "tgz": "w:gz",
        "tar.bz2": "w:bz2",
        "tar.xz": "w:xz",
    }
    mode = mode_map.get(target_ext)
    if not mode:
        raise ValueError(f"Unsupported archive format: {target_ext}")

    with tarfile.open(output_path, mode) as tf:
        for p in paths:
            tf.add(p, arcname=p.name)
    return output_path


def convert_archive(
    input_path: Path,
    output_path: Path,
    source_ext: str,
    target_ext: str,
) -> Path:
    with tempfile.TemporaryDirectory() as tmp:
        tmp_dir = Path(tmp)
        if source_ext in ("zip", "tar", "tar.gz", "tgz", "tar.bz2", "tar.xz"):
            _safe_extract(input_path, source_ext, tmp_dir)
            items = list(tmp_dir.iterdir())
        else:
            copied = tmp_dir / input_path.name
            shutil.copy2(input_path, copied)
            items = [copied]
        return pack_files(items, output_path, target_ext)
