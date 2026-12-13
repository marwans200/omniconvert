"""
OmniConvert Studio — FastAPI Web Server & Universal File Conversion API.
"""

from __future__ import annotations

import json
import mimetypes
import shutil
import tempfile
import time
import uuid
import zipfile
from pathlib import Path
from typing import Any, Dict, List, Optional

from fastapi import FastAPI, File, Form, HTTPException, UploadFile
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse, JSONResponse
from fastapi.staticfiles import StaticFiles

from engine import convert_batch_combined, convert_file, inspect_file
from engine.registry import FORMATS, get_catalog_payload, get_targets_for, normalize_ext

BASE_DIR = Path(__file__).resolve().parent
STATIC_DIR = BASE_DIR / "static"
JOBS_DIR = Path(tempfile.gettempdir()) / "omniconvert_jobs"
JOBS_DIR.mkdir(parents=True, exist_ok=True)

app = FastAPI(title="OmniConvert Studio", version="1.0.0")
app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["*"],
    allow_headers=["*"],
)


def _cleanup_old_jobs(max_age_seconds: int = 3600) -> None:
    now = time.time()
    for child in JOBS_DIR.iterdir():
        if child.is_dir():
            try:
                if now - child.stat().st_mtime > max_age_seconds:
                    shutil.rmtree(child, ignore_errors=True)
            except OSError:
                pass


def _safe_filename(name: str) -> str:
    return Path(name or "file").name.replace("..", "_")


def _parse_options(options_json: str) -> Dict[str, Any]:
    if not options_json or not options_json.strip():
        return {}
    try:
        parsed = json.loads(options_json)
        return parsed if isinstance(parsed, dict) else {}
    except json.JSONDecodeError as exc:
        raise HTTPException(status_code=400, detail=f"Invalid options JSON: {exc}")


@app.get("/api/health")
def health() -> Dict[str, str]:
    return {"status": "ok", "service": "OmniConvert Studio"}


@app.get("/api/catalog")
def catalog() -> Dict[str, Any]:
    return get_catalog_payload()


@app.post("/api/inspect")
async def inspect_uploaded(file: UploadFile = File(...)) -> Dict[str, Any]:
    _cleanup_old_jobs()
    filename = _safe_filename(file.filename or "upload.bin")
    job_dir = JOBS_DIR / f"inspect_{uuid.uuid4().hex[:12]}"
    job_dir.mkdir(parents=True, exist_ok=True)
    tmp_path = job_dir / filename
    try:
        with open(tmp_path, "wb") as f:
            shutil.copyfileobj(file.file, f)
        info = inspect_file(tmp_path, filename)
        info["compatible_targets"] = get_targets_for(info["extension"])
        return info
    finally:
        shutil.rmtree(job_dir, ignore_errors=True)


@app.post("/api/convert")
async def convert_single(
    file: UploadFile = File(...),
    target_ext: str = Form(...),
    options: str = Form("{}"),
) -> JSONResponse:
    _cleanup_old_jobs()
    opts = _parse_options(options)
    filename = _safe_filename(file.filename or "input.bin")
    target = normalize_ext(target_ext)

    job_id = uuid.uuid4().hex[:12]
    job_dir = JOBS_DIR / job_id
    job_dir.mkdir(parents=True, exist_ok=True)

    in_path = job_dir / f"in_{filename}"
    with open(in_path, "wb") as f:
        shutil.copyfileobj(file.file, f)

    original_size = in_path.stat().st_size
    stem = filename
    for multi in (".tar.gz", ".tar.bz2", ".tar.xz"):
        if stem.lower().endswith(multi):
            stem = stem[: -len(multi)]
            break
    else:
        stem = Path(filename).stem

    out_name = f"{stem}_converted.{target}"
    out_path = job_dir / out_name

    try:
        actual_out = convert_file(in_path, out_path, filename, target, opts)
    except Exception as exc:
        shutil.rmtree(job_dir, ignore_errors=True)
        raise HTTPException(status_code=422, detail=str(exc))

    if not actual_out.exists():
        shutil.rmtree(job_dir, ignore_errors=True)
        raise HTTPException(status_code=500, detail="Conversion produced no output file.")

    # Remove input file to save space, keep output
    in_path.unlink(missing_ok=True)

    final_name = actual_out.name
    actual_ext = normalize_ext(final_name)
    out_size = actual_out.stat().st_size
    fmt_info = FORMATS.get(actual_ext)
    mime = fmt_info.mime if fmt_info else (mimetypes.guess_type(final_name)[0] or "application/octet-stream")

    return JSONResponse({
        "job_id": job_id,
        "original_filename": filename,
        "output_filename": final_name,
        "output_ext": actual_ext,
        "original_size": original_size,
        "output_size": out_size,
        "mime": mime,
        "download_url": f"/api/jobs/{job_id}/{final_name}?download=1",
        "preview_url": f"/api/jobs/{job_id}/{final_name}",
    })


@app.post("/api/batch")
async def convert_batch(
    files: List[UploadFile] = File(...),
    mode: str = Form("individual"),  # individual | merge_pdf | pack_archive
    target_ext: str = Form("zip"),
    options: str = Form("{}"),
) -> JSONResponse:
    _cleanup_old_jobs()
    if not files:
        raise HTTPException(status_code=400, detail="No files uploaded.")

    opts = _parse_options(options)
    target = normalize_ext(target_ext)
    job_id = uuid.uuid4().hex[:12]
    job_dir = JOBS_DIR / job_id
    in_dir = job_dir / "inputs"
    out_dir = job_dir / "outputs"
    in_dir.mkdir(parents=True, exist_ok=True)
    out_dir.mkdir(parents=True, exist_ok=True)

    saved_inputs: List[tuple[Path, str]] = []
    total_orig_size = 0
    for idx, uf in enumerate(files):
        fname = _safe_filename(uf.filename or f"file_{idx}")
        dest = in_dir / f"{idx:03d}_{fname}"
        with open(dest, "wb") as f:
            shutil.copyfileobj(uf.file, f)
        total_orig_size += dest.stat().st_size
        saved_inputs.append((dest, fname))

    try:
        if mode in ("merge_pdf", "pack_archive"):
            out_ext = "pdf" if mode == "merge_pdf" else target
            out_name = f"omniconvert_combined.{out_ext}"
            out_path = job_dir / out_name
            actual = convert_batch_combined(saved_inputs, out_path, mode, out_ext, opts)
            shutil.rmtree(in_dir, ignore_errors=True)
            shutil.rmtree(out_dir, ignore_errors=True)
            return JSONResponse({
                "job_id": job_id,
                "mode": mode,
                "output_filename": actual.name,
                "original_size": total_orig_size,
                "output_size": actual.stat().st_size,
                "download_url": f"/api/jobs/{job_id}/{actual.name}?download=1",
                "preview_url": f"/api/jobs/{job_id}/{actual.name}",
                "items": [{"filename": name, "status": "ok"} for _, name in saved_inputs],
            })

        # Individual conversion + bundle into zip
        results = []
        zip_path = job_dir / f"omniconvert_batch_{target}.zip"
        with zipfile.ZipFile(zip_path, "w", compression=zipfile.ZIP_DEFLATED) as zf:
            for idx, (in_p, orig_name) in enumerate(saved_inputs):
                stem = Path(orig_name).stem
                out_p = out_dir / f"{stem}.{target}"
                try:
                    actual = convert_file(in_p, out_p, orig_name, target, opts)
                    arc_name = actual.name
                    if arc_name in zf.namelist():
                        arc_name = f"{idx + 1}_{actual.name}"
                    zf.write(actual, arc_name)
                    results.append({
                        "filename": orig_name,
                        "output_filename": arc_name,
                        "status": "ok",
                        "output_size": actual.stat().st_size,
                    })
                except Exception as exc:
                    results.append({
                        "filename": orig_name,
                        "status": "error",
                        "error": str(exc),
                    })

        shutil.rmtree(in_dir, ignore_errors=True)
        shutil.rmtree(out_dir, ignore_errors=True)
        return JSONResponse({
            "job_id": job_id,
            "mode": "individual",
            "output_filename": zip_path.name,
            "original_size": total_orig_size,
            "output_size": zip_path.stat().st_size,
            "download_url": f"/api/jobs/{job_id}/{zip_path.name}?download=1",
            "items": results,
        })
    except Exception as exc:
        shutil.rmtree(job_dir, ignore_errors=True)
        raise HTTPException(status_code=422, detail=str(exc))


@app.get("/api/jobs/{job_id}/{filename}")
def get_job_file(job_id: str, filename: str, download: Optional[int] = 0):
    safe_id = "".join(c for c in job_id if c.isalnum() or c == "_")
    safe_name = _safe_filename(filename)
    target = (JOBS_DIR / safe_id / safe_name).resolve()
    if not str(target).startswith(str(JOBS_DIR.resolve())) or not target.is_file():
        raise HTTPException(status_code=404, detail="Converted file expired or not found.")

    ext = normalize_ext(safe_name)
    fmt = FORMATS.get(ext)
    media_type = fmt.mime if fmt else (mimetypes.guess_type(safe_name)[0] or "application/octet-stream")

    if download:
        return FileResponse(path=target, media_type=media_type, filename=safe_name)
    return FileResponse(path=target, media_type=media_type)


app.mount("/", StaticFiles(directory=str(STATIC_DIR), html=True), name="static")

if __name__ == "__main__":
    import uvicorn
    uvicorn.run("server:app", host="127.0.0.1", port=8765, reload=False)
