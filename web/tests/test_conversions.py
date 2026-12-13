"""
End-to-end conversion tests across Video, Audio, Image, Document, Data, and Archive engines.
"""

from __future__ import annotations

import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

from PIL import Image

WEB_DIR = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(WEB_DIR))

from engine import convert_batch_combined, convert_file, inspect_file  # noqa: E402
from engine.media import get_ffmpeg_bin  # noqa: E402


class OmniConvertEngineTests(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.dir = Path(self.tmp.name)

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def _make_sample_mkv(self, path: Path) -> Path:
        ffmpeg = get_ffmpeg_bin()
        cmd = [
            ffmpeg, "-y", "-hide_banner",
            "-f", "lavfi", "-i", "testsrc=duration=1.5:size=320x240:rate=24",
            "-f", "lavfi", "-i", "sine=frequency=440:duration=1.5",
            "-c:v", "libx264", "-pix_fmt", "yuv420p",
            "-c:a", "aac",
            str(path),
        ]
        proc = subprocess.run(cmd, capture_output=True, text=True)
        self.assertEqual(proc.returncode, 0, proc.stderr)
        return path

    def _make_sample_wav(self, path: Path) -> Path:
        ffmpeg = get_ffmpeg_bin()
        cmd = [
            ffmpeg, "-y", "-hide_banner",
            "-f", "lavfi", "-i", "sine=frequency=523.25:duration=1.2",
            "-c:a", "pcm_s16le",
            str(path),
        ]
        proc = subprocess.run(cmd, capture_output=True, text=True)
        self.assertEqual(proc.returncode, 0, proc.stderr)
        return path

    def test_video_mkv_to_mp4_resize_and_extract_audio(self) -> None:
        mkv = self._make_sample_mkv(self.dir / "sample.mkv")
        meta = inspect_file(mkv, "sample.mkv")
        self.assertEqual(meta["category"], "video")
        self.assertEqual(meta["details"]["width"], 320)

        # MKV -> MP4 with resize
        mp4 = convert_file(mkv, self.dir / "out.mp4", "sample.mkv", "mp4", {"width": 160, "video_quality": "compact"})
        self.assertTrue(mp4.exists() and mp4.stat().st_size > 0)
        mp4_meta = inspect_file(mp4, "out.mp4")
        self.assertEqual(mp4_meta["details"]["width"], 160)

        # MKV -> MP3 audio extractor
        mp3 = convert_file(mkv, self.dir / "extracted.mp3", "sample.mkv", "mp3", {"audio_bitrate": "128k"})
        self.assertTrue(mp3.exists() and mp3.stat().st_size > 0)

        # MP3 -> WAV
        wav = convert_file(mp3, self.dir / "back.wav", "extracted.mp3", "wav", {"sample_rate": 44100})
        self.assertTrue(wav.exists() and wav.stat().st_size > 10000)

        # WAV -> MP3
        mp3_again = convert_file(wav, self.dir / "final.mp3", "back.wav", "mp3", {"audio_bitrate": "192k"})
        self.assertTrue(mp3_again.exists() and mp3_again.stat().st_size > 0)

    def test_image_resize_compress_png_jpg_webp_pdf_roundtrip(self) -> None:
        src_png = self.dir / "photo.png"
        Image.new("RGBA", (800, 600), (45, 140, 230, 255)).save(src_png)

        # PNG -> JPG resized & compressed
        jpg = convert_file(src_png, self.dir / "photo.jpg", "photo.png", "jpg", {"width": 400, "quality": 75, "grayscale": True})
        self.assertTrue(jpg.exists())
        with Image.open(jpg) as im:
            self.assertEqual(im.size, (400, 300))
            self.assertEqual(im.format, "JPEG")

        # JPG -> WEBP target_kb
        webp = convert_file(jpg, self.dir / "photo.webp", "photo.jpg", "webp", {"target_kb": 15})
        self.assertTrue(webp.exists() and webp.stat().st_size <= 16 * 1024)

        # PNG -> PDF -> PNG
        pdf = convert_file(src_png, self.dir / "photo.pdf", "photo.png", "pdf", {})
        self.assertTrue(pdf.exists() and pdf.stat().st_size > 500)
        rendered = convert_file(pdf, self.dir / "page.png", "photo.pdf", "png", {"dpi": 72})
        self.assertTrue(rendered.exists() and rendered.stat().st_size > 100)

    def test_document_and_data_matrix(self) -> None:
        # JSON -> YAML -> CSV -> XLSX -> PDF
        j_path = self.dir / "data.json"
        j_path.write_text(json.dumps([{"name": "Alpha", "score": 98}, {"name": "Beta", "score": 87}]), encoding="utf-8")

        yaml_p = convert_file(j_path, self.dir / "data.yaml", "data.json", "yaml")
        csv_p = convert_file(yaml_p, self.dir / "data.csv", "data.yaml", "csv")
        xlsx_p = convert_file(csv_p, self.dir / "data.xlsx", "data.csv", "xlsx")
        pdf_p = convert_file(xlsx_p, self.dir / "data.pdf", "data.xlsx", "pdf")
        self.assertTrue(all(p.exists() and p.stat().st_size > 0 for p in (yaml_p, csv_p, xlsx_p, pdf_p)))

        # MD -> DOCX -> HTML -> TXT
        md_p = self.dir / "note.md"
        md_p.write_text("# Hello OmniConvert\n\nConversion works cleanly.", encoding="utf-8")
        docx_p = convert_file(md_p, self.dir / "note.docx", "note.md", "docx")
        html_p = convert_file(docx_p, self.dir / "note.html", "note.docx", "html")
        txt_p = convert_file(html_p, self.dir / "note.txt", "note.html", "txt")
        self.assertIn("OmniConvert", txt_p.read_text(encoding="utf-8"))

    def test_archives_and_batch_merge_pdf(self) -> None:
        p1 = self.dir / "a.png"
        p2 = self.dir / "b.png"
        Image.new("RGB", (200, 200), (255, 0, 0)).save(p1)
        Image.new("RGB", (200, 200), (0, 255, 0)).save(p2)

        merged_pdf = convert_batch_combined(
            [(p1, "a.png"), (p2, "b.png")],
            self.dir / "merged.pdf",
            "merge_pdf",
            "pdf",
        )
        meta = inspect_file(merged_pdf, "merged.pdf")
        self.assertEqual(meta["details"]["pages"], 2)

        zip_p = convert_batch_combined([(p1, "a.png"), (p2, "b.png")], self.dir / "pack.zip", "pack_archive", "zip")
        tar_gz = convert_file(zip_p, self.dir / "pack.tar.gz", "pack.zip", "tar.gz")
        self.assertTrue(tar_gz.exists() and tar_gz.stat().st_size > 0)


if __name__ == "__main__":
    unittest.main(verbosity=2)
