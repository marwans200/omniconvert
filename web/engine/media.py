"""
FFmpeg-powered video & audio conversion, extraction, resizing, compression, and editing.
"""

from __future__ import annotations

import os
import re
import shutil
import subprocess
from pathlib import Path
from typing import Any, Dict, List, Optional

import imageio_ffmpeg


def get_ffmpeg_bin() -> str:
    sys_ffmpeg = shutil.which("ffmpeg")
    if sys_ffmpeg:
        return sys_ffmpeg
    return imageio_ffmpeg.get_ffmpeg_exe()


def probe_media(path: Path) -> Dict[str, Any]:
    """Probe media metadata using `ffmpeg -i` (works even when ffprobe is absent)."""
    ffmpeg = get_ffmpeg_bin()
    proc = subprocess.run(
        [ffmpeg, "-hide_banner", "-i", str(path)],
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
    )
    stderr = proc.stderr or ""
    info: Dict[str, Any] = {}

    dur_match = re.search(r"Duration:\s*(\d+):(\d+):(\d+(?:\.\d+)?)", stderr)
    if dur_match:
        h, m, s = int(dur_match.group(1)), int(dur_match.group(2)), float(dur_match.group(3))
        info["duration_seconds"] = round(h * 3600 + m * 60 + s, 2)
        info["duration_label"] = f"{h:02d}:{m:02d}:{int(s):02d}"

    br_match = re.search(r"bitrate:\s*(\d+)\s*kb/s", stderr)
    if br_match:
        info["bitrate_kbps"] = int(br_match.group(1))

    v_match = re.search(r"Stream #.*Video:\s*([^,\s]+).*?,\s*(\d{2,5})x(\d{2,5})", stderr)
    if v_match:
        info["video_codec"] = v_match.group(1)
        info["width"] = int(v_match.group(2))
        info["height"] = int(v_match.group(3))

    fps_match = re.search(r"(\d+(?:\.\d+)?)\s*fps", stderr)
    if fps_match:
        info["fps"] = float(fps_match.group(1))

    a_match = re.search(r"Stream #.*Audio:\s*([^,\s]+).*?,\s*(\d+)\s*Hz,\s*([^,]+)", stderr)
    if a_match:
        info["audio_codec"] = a_match.group(1)
        info["sample_rate"] = int(a_match.group(2))
        info["channels"] = a_match.group(3).strip()

    return info


def _build_atempo_filters(speed: float) -> List[str]:
    filters: List[str] = []
    s = speed
    while s > 2.0:
        filters.append("atempo=2.0")
        s /= 2.0
    while s < 0.5:
        filters.append("atempo=0.5")
        s /= 0.5
    if abs(s - 1.0) > 1e-3:
        filters.append(f"atempo={s:.4f}")
    return filters


def _audio_codec_args(target_ext: str, bitrate: Optional[str]) -> List[str]:
    br = bitrate or "192k"
    mapping = {
        "mp3": ["-c:a", "libmp3lame", "-b:a", br],
        "wav": ["-c:a", "pcm_s16le"],
        "flac": ["-c:a", "flac"],
        "aac": ["-c:a", "aac", "-b:a", br],
        "m4a": ["-c:a", "aac", "-b:a", br],
        "ogg": ["-c:a", "libvorbis", "-b:a", br],
        "opus": ["-c:a", "libopus", "-b:a", br],
        "wma": ["-c:a", "wmav2", "-b:a", br],
        "aiff": ["-c:a", "pcm_s16be"],
        "ac3": ["-c:a", "ac3", "-b:a", br],
        "amr": ["-c:a", "libopencore_amrnb", "-ar", "8000", "-ac", "1", "-b:a", "12.2k"],
    }
    return mapping.get(target_ext, ["-c:a", "aac", "-b:a", br])


def _video_codec_args(target_ext: str, crf: int, preset: str, audio_bitrate: str) -> List[str]:
    if target_ext in ("mp4", "m4v", "mov", "mkv", "ts"):
        args = [
            "-c:v", "libx264",
            "-preset", preset,
            "-crf", str(crf),
            "-pix_fmt", "yuv420p",
            "-c:a", "aac",
            "-b:a", audio_bitrate,
        ]
        if target_ext in ("mp4", "m4v", "mov"):
            args += ["-movflags", "+faststart"]
        return args
    if target_ext == "webm":
        return [
            "-c:v", "libvpx-vp9",
            "-crf", str(min(max(crf + 8, 18), 50)),
            "-b:v", "0",
            "-c:a", "libopus",
            "-b:a", audio_bitrate,
        ]
    if target_ext == "avi":
        qscale = max(2, min(31, int((crf - 10) / 2) + 2))
        return ["-c:v", "mpeg4", "-q:v", str(qscale), "-c:a", "libmp3lame", "-b:a", audio_bitrate]
    if target_ext == "flv":
        return ["-c:v", "flv", "-c:a", "libmp3lame", "-ar", "44100", "-b:a", audio_bitrate]
    if target_ext == "wmv":
        return ["-c:v", "wmv2", "-c:a", "wmav2", "-b:a", audio_bitrate]
    if target_ext == "3gp":
        return ["-c:v", "libx264", "-crf", str(crf), "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "128k"]
    if target_ext == "ogv":
        return ["-c:v", "libtheora", "-q:v", "7", "-c:a", "libvorbis", "-b:a", audio_bitrate]
    return ["-c:v", "libx264", "-crf", str(crf), "-pix_fmt", "yuv420p", "-c:a", "aac"]


def convert_media(
    input_path: Path,
    output_path: Path,
    source_ext: str,
    target_ext: str,
    options: Dict[str, Any],
) -> Path:
    ffmpeg = get_ffmpeg_bin()
    cmd: List[str] = [ffmpeg, "-y", "-hide_banner"]

    start_time = str(options.get("start_time") or "").strip()
    end_time = str(options.get("end_time") or "").strip()
    if start_time:
        cmd += ["-ss", start_time]
    if end_time:
        cmd += ["-to", end_time]

    cmd += ["-i", str(input_path)]

    audio_targets = {"mp3", "wav", "flac", "aac", "m4a", "ogg", "opus", "wma", "aiff", "ac3", "amr"}
    image_targets = {"png", "jpg", "jpeg", "webp"}

    # Video/Audio -> Image frame extraction
    if target_ext in image_targets:
        if not start_time:
            cmd = [ffmpeg, "-y", "-hide_banner", "-ss", "00:00:01", "-i", str(input_path)]
        vfilters = _build_video_filters(options)
        if vfilters:
            cmd += ["-vf", ",".join(vfilters)]
        cmd += ["-vframes", "1", str(output_path)]
        _run_ffmpeg(cmd)
        return output_path

    # Audio -> Video visualizer MP4
    if source_ext in audio_targets and target_ext == "mp4":
        width = int(options.get("width") or 1280)
        height = int(options.get("height") or 720)
        width = max(320, width - (width % 2))
        height = max(240, height - (height % 2))
        cmd += [
            "-filter_complex",
            f"[0:a]showwaves=s={width}x{height}:mode=cline:colors=#ffff5e|#d8d842:rate=30,format=yuv420p[v]",
            "-map", "[v]",
            "-map", "0:a",
            "-c:v", "libx264",
            "-preset", "fast",
            "-crf", "22",
            "-c:a", "aac",
            "-b:a", str(options.get("audio_bitrate") or "192k"),
            "-shortest",
            str(output_path),
        ]
        _run_ffmpeg(cmd)
        return output_path

    # Video/Audio -> Audio conversion / Audio Extraction
    if target_ext in audio_targets:
        cmd += ["-vn"]
        afilters = _build_audio_filters(options)
        if afilters:
            cmd += ["-af", ",".join(afilters)]
        sample_rate = options.get("sample_rate")
        if sample_rate and str(sample_rate).isdigit():
            cmd += ["-ar", str(sample_rate)]
        channels = options.get("channels")
        if channels in (1, 2, "1", "2"):
            cmd += ["-ac", str(channels)]
        cmd += _audio_codec_args(target_ext, options.get("audio_bitrate"))
        cmd.append(str(output_path))
        _run_ffmpeg(cmd)
        return output_path

    # Video / GIF -> GIF
    if target_ext == "gif":
        fps = int(options.get("fps") or 12)
        width = int(options.get("width") or 480)
        vfilters = _build_video_filters(options, default_width=width, force_even=False)
        vf_chain = f"fps={fps}," + (",".join(vfilters) + "," if vfilters else "")
        cmd += [
            "-vf",
            f"{vf_chain}split[s0][s1];[s0]palettegen=max_colors=128[p];[s1][p]paletteuse=dither=bayer",
            "-loop", "0",
            str(output_path),
        ]
        _run_ffmpeg(cmd)
        return output_path

    # Video / GIF -> Video
    crf_map = {"lossless": 16, "high": 20, "balanced": 24, "compact": 29, "tiny": 35}
    quality_mode = str(options.get("video_quality") or "balanced")
    crf = int(options.get("crf") or crf_map.get(quality_mode, 24))
    preset = str(options.get("ffmpeg_preset") or "medium")
    audio_bitrate = str(options.get("audio_bitrate") or "160k")

    vfilters = _build_video_filters(options, force_even=True)
    if vfilters:
        cmd += ["-vf", ",".join(vfilters)]

    fps = options.get("fps")
    if fps and str(fps).replace(".", "", 1).isdigit():
        cmd += ["-r", str(fps)]

    remove_audio = bool(options.get("remove_audio", False))
    speed = float(options.get("speed") or 1.0)
    if abs(speed - 1.0) > 1e-3:
        # Video speed adjustment
        pts_factor = 1.0 / speed
        existing = [f"setpts={pts_factor:.4f}*PTS"]
        if vfilters:
            existing = vfilters + existing
        # replace previous -vf
        if "-vf" in cmd:
            idx = cmd.index("-vf")
            cmd[idx + 1] = ",".join(existing)
        else:
            cmd += ["-vf", ",".join(existing)]

    afilters = _build_audio_filters(options)
    if not remove_audio and afilters:
        cmd += ["-af", ",".join(afilters)]

    cmd += _video_codec_args(target_ext, crf, preset, audio_bitrate)

    target_vbitrate = str(options.get("video_bitrate") or "").strip()
    if target_vbitrate:
        cmd += ["-b:v", target_vbitrate]

    if remove_audio:
        # Replace audio codec flags cleanly with -an
        cleaned: List[str] = []
        skip_next = False
        for token in cmd:
            if skip_next:
                skip_next = False
                continue
            if token in ("-c:a", "-b:a", "-af"):
                skip_next = True
                continue
            cleaned.append(token)
        cmd = cleaned + ["-an"]

    if source_ext == "gif" and target_ext in ("mp4", "mkv", "webm"):
        # Ensure animated gif has no audio stream errors
        if "-an" not in cmd:
            cmd += ["-an"]

    cmd.append(str(output_path))
    _run_ffmpeg(cmd)
    return output_path


def _build_video_filters(
    options: Dict[str, Any],
    default_width: Optional[int] = None,
    force_even: bool = True,
) -> List[str]:
    vfilters: List[str] = []

    width = options.get("width") or default_width
    height = options.get("height")
    scale_pct = options.get("scale_percent")

    if scale_pct and float(scale_pct) != 100.0:
        factor = float(scale_pct) / 100.0
        vfilters.append(f"scale=iw*{factor:.4f}:ih*{factor:.4f}:flags=lanczos")
    elif width or height:
        w = int(width) if width else -2
        h = int(height) if height else -2
        if w > 0 and h > 0:
            vfilters.append(f"scale={w}:{h}:force_original_aspect_ratio=decrease:flags=lanczos")
        else:
            vfilters.append(f"scale={w}:{h}:flags=lanczos")

    rotate = str(options.get("rotate") or "0")
    if rotate == "90":
        vfilters.append("transpose=1")
    elif rotate == "180":
        vfilters.append("transpose=1,transpose=1")
    elif rotate == "270":
        vfilters.append("transpose=2")

    if options.get("flip_h"):
        vfilters.append("hflip")
    if options.get("flip_v"):
        vfilters.append("vflip")

    if options.get("grayscale"):
        vfilters.append("hue=s=0")

    if force_even:
        vfilters.append("scale=trunc(iw/2)*2:trunc(ih/2)*2")

    return vfilters


def _build_audio_filters(options: Dict[str, Any]) -> List[str]:
    afilters: List[str] = []
    gain_db = options.get("volume_db")
    if gain_db is not None and float(gain_db) != 0.0:
        afilters.append(f"volume={float(gain_db):.1f}dB")

    if options.get("normalize_audio"):
        afilters.append("loudnorm")

    speed = float(options.get("speed") or 1.0)
    if abs(speed - 1.0) > 1e-3:
        afilters.extend(_build_atempo_filters(speed))

    fade_in = float(options.get("fade_in") or 0.0)
    if fade_in > 0:
        afilters.append(f"afade=t=in:st=0:d={fade_in:.2f}")

    return afilters


def _run_ffmpeg(cmd: List[str]) -> None:
    proc = subprocess.run(
        cmd,
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
    )
    if proc.returncode != 0:
        tail = "\n".join((proc.stderr or "").splitlines()[-15:])
        raise RuntimeError(f"FFmpeg conversion failed:\n{tail}")
