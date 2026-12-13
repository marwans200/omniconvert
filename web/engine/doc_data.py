"""
Document, Ebook, PDF, Spreadsheet, and Structured Data conversions.
"""

from __future__ import annotations

import configparser
import csv
import html as html_lib
import io
import json
import re
import tomllib
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple
from xml.dom import minidom

import pymupdf as fitz
import markdown as md_lib
import openpyxl
import tomli_w
import yaml
from bs4 import BeautifulSoup
from docx import Document as DocxDocument
from PIL import Image
from pypdf import PdfReader, PdfWriter
from reportlab.lib import colors
from reportlab.lib.pagesizes import letter
from reportlab.lib.styles import ParagraphStyle, getSampleStyleSheet
from reportlab.lib.units import inch
from reportlab.platypus import Paragraph, Preformatted, SimpleDocTemplate, Spacer, Table, TableStyle


def probe_document(path: Path, ext: str) -> Dict[str, Any]:
    info: Dict[str, Any] = {}
    if ext in ("pdf", "epub", "xps", "cbz"):
        doc = fitz.open(str(path))
        info["pages"] = len(doc)
        if doc.metadata and doc.metadata.get("title"):
            info["title"] = doc.metadata["title"]
        doc.close()
    elif ext == "docx":
        d = DocxDocument(str(path))
        info["paragraphs"] = len(d.paragraphs)
        info["tables"] = len(d.tables)
    elif ext == "xlsx":
        wb = openpyxl.load_workbook(str(path), read_only=True)
        info["sheets"] = wb.sheetnames
        wb.close()
    elif ext in ("txt", "md", "markdown", "html", "htm", "json", "yaml", "yml", "csv", "tsv", "xml", "toml", "ini"):
        raw = path.read_text(encoding="utf-8", errors="replace")
        info["lines"] = raw.count("\n") + 1
        info["characters"] = len(raw)
    return info


def parse_page_range(spec: str, total_pages: int) -> List[int]:
    """Parse '1-3,5' into 0-based sorted unique page indices."""
    if not spec or not spec.strip():
        return list(range(total_pages))
    indices: List[int] = []
    for part in spec.split(","):
        part = part.strip()
        if not part:
            continue
        if "-" in part:
            a_s, b_s = part.split("-", 1)
            a = max(1, int(a_s.strip())) if a_s.strip() else 1
            b = min(total_pages, int(b_s.strip())) if b_s.strip() else total_pages
            for p in range(a, b + 1):
                if 1 <= p <= total_pages and (p - 1) not in indices:
                    indices.append(p - 1)
        else:
            p = int(part)
            if 1 <= p <= total_pages and (p - 1) not in indices:
                indices.append(p - 1)
    return indices or list(range(total_pages))


def merge_pdfs(pdf_paths: List[Path], output_path: Path) -> Path:
    writer = PdfWriter()
    for p in pdf_paths:
        reader = PdfReader(str(p))
        for page in reader.pages:
            writer.add_page(page)
    with open(output_path, "wb") as f:
        writer.write(f)
    return output_path


def convert_pdf_like(
    input_path: Path,
    output_path: Path,
    source_ext: str,
    target_ext: str,
    options: Dict[str, Any],
) -> Path:
    doc = fitz.open(str(input_path))
    try:
        total = len(doc)
        pages = parse_page_range(str(options.get("page_range") or ""), total)
        dpi = int(options.get("dpi") or 150)

        if target_ext == "pdf":
            out_doc = fitz.open()
            out_doc.insert_pdf(doc, from_page=pages[0], to_page=pages[0]) if len(pages) == 1 else None
            if len(pages) != 1:
                for idx in pages:
                    out_doc.insert_pdf(doc, from_page=idx, to_page=idx)
            out_doc.save(str(output_path), garbage=4, deflate=True, clean=True)
            out_doc.close()
            return output_path

        if target_ext in ("png", "jpg", "jpeg", "webp", "tiff", "tif"):
            zoom = dpi / 72.0
            mat = fitz.Matrix(zoom, zoom)
            pil_fmt = {"jpg": "JPEG", "jpeg": "JPEG", "png": "PNG", "webp": "WEBP", "tiff": "TIFF", "tif": "TIFF"}[target_ext]
            quality = int(options.get("quality") or 88)

            if len(pages) == 1:
                pix = doc[pages[0]].get_pixmap(matrix=mat, alpha=(target_ext == "png"))
                mode = "RGBA" if pix.alpha else "RGB"
                im = Image.frombytes(mode, (pix.width, pix.height), pix.samples)
                if pil_fmt == "JPEG":
                    im = im.convert("RGB")
                im.save(output_path, format=pil_fmt, quality=quality)
                return output_path

            # Multi-page -> ZIP of rendered page images
            zip_out = output_path.with_suffix(".zip")
            with zipfile.ZipFile(zip_out, "w", compression=zipfile.ZIP_DEFLATED) as zf:
                for idx in pages:
                    pix = doc[idx].get_pixmap(matrix=mat, alpha=(target_ext == "png"))
                    mode = "RGBA" if pix.alpha else "RGB"
                    im = Image.frombytes(mode, (pix.width, pix.height), pix.samples)
                    if pil_fmt == "JPEG":
                        im = im.convert("RGB")
                    buf = io.BytesIO()
                    im.save(buf, format=pil_fmt, quality=quality)
                    zf.writestr(f"page_{idx + 1:03d}.{target_ext}", buf.getvalue())
            return zip_out

        if target_ext == "txt":
            text = "\n\n".join(doc[idx].get_text("text") for idx in pages)
            output_path.write_text(text, encoding="utf-8")
            return output_path

        if target_ext == "html":
            blocks = [doc[idx].get_text("html") for idx in pages]
            wrapped = f"<!DOCTYPE html><html><head><meta charset='utf-8'><title>{html_lib.escape(input_path.stem)}</title></head><body>{''.join(blocks)}</body></html>"
            output_path.write_text(wrapped, encoding="utf-8")
            return output_path

        if target_ext == "md":
            lines = []
            for idx in pages:
                lines.append(f"## Page {idx + 1}\n\n{doc[idx].get_text('text').strip()}")
            output_path.write_text("\n\n---\n\n".join(lines), encoding="utf-8")
            return output_path

        if target_ext == "docx":
            d = DocxDocument()
            for i, idx in enumerate(pages):
                if i > 0:
                    d.add_page_break()
                for para in doc[idx].get_text("text").splitlines():
                    if para.strip():
                        d.add_paragraph(para)
            d.save(str(output_path))
            return output_path

        raise ValueError(f"Unsupported PDF conversion target: {target_ext}")
    finally:
        doc.close()


def _text_to_pdf(text: str, output_path: Path, title: str = "Document") -> Path:
    doc = SimpleDocTemplate(
        str(output_path),
        pagesize=letter,
        leftMargin=0.75 * inch,
        rightMargin=0.75 * inch,
        topMargin=0.75 * inch,
        bottomMargin=0.75 * inch,
        title=title,
    )
    styles = getSampleStyleSheet()
    body_style = ParagraphStyle(
        "OmniBody",
        parent=styles["Normal"],
        fontSize=10.5,
        leading=14.5,
        spaceAfter=6,
    )
    h1_style = ParagraphStyle("OmniH1", parent=styles["Heading1"], fontSize=17, spaceAfter=10)
    h2_style = ParagraphStyle("OmniH2", parent=styles["Heading2"], fontSize=13.5, spaceAfter=8)

    story: List[Any] = []
    for raw_line in text.splitlines():
        line = raw_line.rstrip()
        if not line:
            story.append(Spacer(1, 6))
        elif line.startswith("# "):
            story.append(Paragraph(html_lib.escape(line[2:].strip()), h1_style))
        elif line.startswith("## "):
            story.append(Paragraph(html_lib.escape(line[3:].strip()), h2_style))
        else:
            story.append(Paragraph(html_lib.escape(line), body_style))

    if not story:
        story.append(Paragraph("(Empty document)", body_style))
    doc.build(story)
    return output_path


def _html_to_markdown(html_str: str) -> str:
    soup = BeautifulSoup(html_str, "html.parser")
    for tag in soup(["script", "style"]):
        tag.decompose()
    lines: List[str] = []
    for el in soup.find_all(["h1", "h2", "h3", "h4", "p", "li", "pre", "blockquote"]):
        txt = el.get_text(" ", strip=True)
        if not txt:
            continue
        name = el.name
        if name == "h1":
            lines.append(f"# {txt}")
        elif name == "h2":
            lines.append(f"## {txt}")
        elif name == "h3":
            lines.append(f"### {txt}")
        elif name == "h4":
            lines.append(f"#### {txt}")
        elif name == "li":
            lines.append(f"- {txt}")
        elif name == "blockquote":
            lines.append(f"> {txt}")
        elif name == "pre":
            lines.append(f"```\n{el.get_text()}\n```")
        else:
            lines.append(txt)
    if not lines:
        return soup.get_text("\n", strip=True)
    return "\n\n".join(lines)


def convert_document(
    input_path: Path,
    output_path: Path,
    source_ext: str,
    target_ext: str,
    options: Dict[str, Any],
) -> Path:
    if source_ext in ("pdf", "epub", "xps", "cbz"):
        return convert_pdf_like(input_path, output_path, source_ext, target_ext, options)

    # Extract intermediate markdown/plain/html from source
    plain_text = ""
    md_text = ""
    html_text = ""

    if source_ext == "docx":
        d = DocxDocument(str(input_path))
        md_lines: List[str] = []
        plain_lines: List[str] = []
        for p in d.paragraphs:
            t = p.text.strip()
            if not t:
                md_lines.append("")
                plain_lines.append("")
                continue
            style_name = (p.style.name or "").lower() if p.style else ""
            if "heading 1" in style_name or style_name == "title":
                md_lines.append(f"# {t}")
            elif "heading 2" in style_name:
                md_lines.append(f"## {t}")
            elif "heading 3" in style_name:
                md_lines.append(f"### {t}")
            else:
                md_lines.append(t)
            plain_lines.append(t)
        for tbl in d.tables:
            rows = [[cell.text.strip().replace("\n", " ") for cell in row.cells] for row in tbl.rows]
            if rows:
                md_lines.append(_rows_to_markdown_table(rows))
                plain_lines.extend(["\t".join(r) for r in rows])
        md_text = "\n\n".join(md_lines)
        plain_text = "\n".join(plain_lines)
        html_body = md_lib.markdown(md_text, extensions=["tables", "fenced_code"])
        html_text = _wrap_html(input_path.stem, html_body)

    elif source_ext in ("md", "markdown"):
        md_text = input_path.read_text(encoding="utf-8", errors="replace")
        html_body = md_lib.markdown(md_text, extensions=["tables", "fenced_code"])
        html_text = _wrap_html(input_path.stem, html_body)
        plain_text = BeautifulSoup(html_body, "html.parser").get_text("\n")

    elif source_ext in ("html", "htm"):
        html_text = input_path.read_text(encoding="utf-8", errors="replace")
        soup = BeautifulSoup(html_text, "html.parser")
        for tag in soup(["script", "style"]):
            tag.decompose()
        plain_text = soup.get_text("\n", strip=True)
        md_text = _html_to_markdown(html_text)

    else:  # txt / fallback text
        plain_text = input_path.read_text(encoding="utf-8", errors="replace")
        md_text = plain_text
        html_text = _wrap_html(input_path.stem, f"<pre>{html_lib.escape(plain_text)}</pre>")

    if target_ext == "txt":
        output_path.write_text(plain_text, encoding="utf-8")
        return output_path
    if target_ext in ("md", "markdown"):
        output_path.write_text(md_text, encoding="utf-8")
        return output_path
    if target_ext in ("html", "htm"):
        output_path.write_text(html_text, encoding="utf-8")
        return output_path
    if target_ext == "pdf":
        return _text_to_pdf(md_text or plain_text, output_path, title=input_path.stem)
    if target_ext == "docx":
        d = DocxDocument()
        for line in (md_text or plain_text).splitlines():
            s = line.strip()
            if s.startswith("# "):
                d.add_heading(s[2:].strip(), level=1)
            elif s.startswith("## "):
                d.add_heading(s[3:].strip(), level=2)
            elif s.startswith("### "):
                d.add_heading(s[4:].strip(), level=3)
            elif s:
                d.add_paragraph(s)
        d.save(str(output_path))
        return output_path

    raise ValueError(f"Unsupported document target: {target_ext}")


def _wrap_html(title: str, body: str) -> str:
    return (
        "<!DOCTYPE html><html><head><meta charset='utf-8'>"
        f"<title>{html_lib.escape(title)}</title>"
        "<style>body{font-family:system-ui,-apple-system,sans-serif;max-width:860px;margin:2rem auto;padding:0 1.25rem;line-height:1.6;color:#111827}"
        "table{border-collapse:collapse;width:100%;margin:1rem 0}th,td{border:1px solid #d1d5db;padding:.5rem .75rem;text-align:left}"
        "th{background:#f3f4f6}pre,code{background:#f3f4f6;padding:.2rem .4rem;border-radius:4px}</style>"
        f"</head><body>{body}</body></html>"
    )


# ---------------------------------------------------------------------------
# Structured Data & Spreadsheets
# ---------------------------------------------------------------------------

def _rows_to_markdown_table(rows: List[List[Any]]) -> str:
    if not rows:
        return ""
    header = [str(c) for c in rows[0]]
    sep = ["---"] * len(header)
    lines = ["| " + " | ".join(header) + " |", "| " + " | ".join(sep) + " |"]
    for row in rows[1:]:
        padded = [str(row[i]) if i < len(row) else "" for i in range(len(header))]
        lines.append("| " + " | ".join(padded) + " |")
    return "\n".join(lines)


def _xml_element_to_obj(el: ET.Element) -> Any:
    children = list(el)
    if not children:
        text = (el.text or "").strip()
        if el.attrib:
            out = dict(el.attrib)
            if text:
                out["_text"] = text
            return out
        return text
    result: Dict[str, Any] = dict(el.attrib)
    for child in children:
        val = _xml_element_to_obj(child)
        if child.tag in result:
            if not isinstance(result[child.tag], list):
                result[child.tag] = [result[child.tag]]
            result[child.tag].append(val)
        else:
            result[child.tag] = val
    return result


def _obj_to_xml(tag: str, val: Any) -> ET.Element:
    safe_tag = re.sub(r"[^A-Za-z0-9_.-]", "_", str(tag)) or "item"
    if safe_tag[0].isdigit():
        safe_tag = f"item_{safe_tag}"
    el = ET.Element(safe_tag)
    if isinstance(val, dict):
        for k, v in val.items():
            if isinstance(v, list):
                for sub in v:
                    el.append(_obj_to_xml(k, sub))
            else:
                el.append(_obj_to_xml(k, v))
    elif isinstance(val, list):
        for item in val:
            el.append(_obj_to_xml("item", item))
    else:
        el.text = "" if val is None else str(val)
    return el


def _load_structured_data(path: Path, ext: str) -> Any:
    if ext == "json":
        return json.loads(path.read_text(encoding="utf-8", errors="replace"))
    if ext in ("yaml", "yml"):
        return yaml.safe_load(path.read_text(encoding="utf-8", errors="replace"))
    if ext == "toml":
        return tomllib.loads(path.read_text(encoding="utf-8", errors="replace"))
    if ext in ("csv", "tsv"):
        delim = "\t" if ext == "tsv" else ","
        raw = path.read_text(encoding="utf-8-sig", errors="replace")
        reader = csv.DictReader(io.StringIO(raw), delimiter=delim)
        return list(reader)
    if ext == "xlsx":
        wb = openpyxl.load_workbook(str(path), data_only=True)
        ws = wb.active
        rows = list(ws.iter_rows(values_only=True))
        wb.close()
        if not rows:
            return []
        headers = [str(h) if h is not None else f"col_{i}" for i, h in enumerate(rows[0])]
        records = []
        for row in rows[1:]:
            if all(v is None for v in row):
                continue
            records.append({headers[i]: (row[i] if i < len(row) else None) for i in range(len(headers))})
        return records
    if ext == "xml":
        tree = ET.parse(str(path))
        root = tree.getroot()
        parsed = _xml_element_to_obj(root)
        if isinstance(parsed, dict) and len(parsed) == 1:
            only_val = next(iter(parsed.values()))
            if isinstance(only_val, list):
                return only_val
        return parsed
    if ext == "ini":
        cp = configparser.ConfigParser()
        cp.read(str(path), encoding="utf-8")
        return {sec: dict(cp.items(sec)) for sec in cp.sections()}
    raise ValueError(f"Unsupported structured data input: {ext}")


def _to_table(data: Any) -> Tuple[List[str], List[List[Any]]]:
    if isinstance(data, list):
        if not data:
            return ["value"], []
        if all(isinstance(r, dict) for r in data):
            cols: List[str] = []
            for r in data:
                for k in r.keys():
                    ks = str(k)
                    if ks not in cols:
                        cols.append(ks)
            rows = [[_cell_scalar(r.get(c)) for c in cols] for r in data]
            return cols, rows
        return ["value"], [[_cell_scalar(item)] for item in data]
    if isinstance(data, dict):
        # Check if dict wraps a single list of dicts
        for v in data.values():
            if isinstance(v, list) and v and all(isinstance(x, dict) for x in v):
                return _to_table(v)
        return ["key", "value"], [[str(k), _cell_scalar(v)] for k, v in data.items()]
    return ["value"], [[_cell_scalar(data)]]


def _cell_scalar(v: Any) -> Any:
    if isinstance(v, (dict, list)):
        return json.dumps(v, ensure_ascii=False)
    return "" if v is None else v


def convert_data(
    input_path: Path,
    output_path: Path,
    source_ext: str,
    target_ext: str,
    options: Dict[str, Any],
) -> Path:
    data = _load_structured_data(input_path, source_ext)

    if target_ext == "json":
        output_path.write_text(json.dumps(data, indent=2, ensure_ascii=False, default=str), encoding="utf-8")
        return output_path

    if target_ext in ("yaml", "yml"):
        output_path.write_text(yaml.safe_dump(data, allow_unicode=True, sort_keys=False), encoding="utf-8")
        return output_path

    if target_ext == "toml":
        payload = data if isinstance(data, dict) else {"items": data}
        def _clean_toml(obj: Any) -> Any:
            if isinstance(obj, dict):
                return {str(k): _clean_toml(v) for k, v in obj.items() if v is not None}
            if isinstance(obj, list):
                return [_clean_toml(x) for x in obj if x is not None]
            if isinstance(obj, (str, int, float, bool)):
                return obj
            return str(obj)
        output_path.write_text(tomli_w.dumps(_clean_toml(payload)), encoding="utf-8")
        return output_path

    if target_ext == "xml":
        root = _obj_to_xml("root", data)
        rough = ET.tostring(root, encoding="utf-8")
        pretty = minidom.parseString(rough).toprettyxml(indent="  ")
        output_path.write_text(pretty, encoding="utf-8")
        return output_path

    cols, rows = _to_table(data)

    if target_ext in ("csv", "tsv"):
        delim = "\t" if target_ext == "tsv" else ","
        buf = io.StringIO()
        writer = csv.writer(buf, delimiter=delim)
        writer.writerow(cols)
        writer.writerows(rows)
        output_path.write_text(buf.getvalue(), encoding="utf-8")
        return output_path

    if target_ext == "xlsx":
        wb = openpyxl.Workbook()
        ws = wb.active
        ws.title = "Data"
        ws.append(cols)
        for r in rows:
            ws.append(r)
        wb.save(str(output_path))
        return output_path

    if target_ext == "md":
        output_path.write_text(_rows_to_markdown_table([cols] + rows), encoding="utf-8")
        return output_path

    if target_ext == "html":
        th = "".join(f"<th>{html_lib.escape(str(c))}</th>" for c in cols)
        trs = []
        for r in rows:
            tds = "".join(f"<td>{html_lib.escape(str(c))}</td>" for c in r)
            trs.append(f"<tr>{tds}</tr>")
        table_html = f"<table><thead><tr>{th}</tr></thead><tbody>{''.join(trs)}</tbody></table>"
        output_path.write_text(_wrap_html(input_path.stem, table_html), encoding="utf-8")
        return output_path

    if target_ext == "txt":
        output_path.write_text(json.dumps(data, indent=2, ensure_ascii=False, default=str), encoding="utf-8")
        return output_path

    if target_ext == "pdf":
        doc = SimpleDocTemplate(str(output_path), pagesize=letter)
        styles = getSampleStyleSheet()
        if rows and len(cols) <= 8:
            table_data = [[str(c) for c in cols]] + [[str(c)[:60] for c in r] for r in rows[:200]]
            t = Table(table_data, repeatRows=1)
            t.setStyle(TableStyle([
                ("BACKGROUND", (0, 0), (-1, 0), colors.HexColor("#1e293b")),
                ("TEXTCOLOR", (0, 0), (-1, 0), colors.white),
                ("GRID", (0, 0), (-1, -1), 0.5, colors.HexColor("#cbd5e1")),
                ("FONTSIZE", (0, 0), (-1, -1), 8),
                ("ROWBACKGROUNDS", (0, 1), (-1, -1), [colors.white, colors.HexColor("#f8fafc")]),
            ]))
            doc.build([Paragraph(html_lib.escape(input_path.stem), styles["Heading2"]), Spacer(1, 10), t])
        else:
            pretty = json.dumps(data, indent=2, ensure_ascii=False, default=str)
            doc.build([Preformatted(pretty[:20000], styles["Code"])])
        return output_path

    raise ValueError(f"Unsupported structured data target: {target_ext}")
