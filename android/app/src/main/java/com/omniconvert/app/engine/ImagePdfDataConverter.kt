package com.omniconvert.app.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.exifinterface.media.ExifInterface
import org.json.JSONArray
import org.json.JSONObject
import org.yaml.snakeyaml.DumperOptions
import org.yaml.snakeyaml.Yaml
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.max
import kotlin.math.roundToInt

object ImagePdfDataConverter {

    fun probeImage(file: File): Pair<Int, Int>? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        return if (opts.outWidth > 0 && opts.outHeight > 0) opts.outWidth to opts.outHeight else null
    }

    fun probePdfPages(file: File): Int {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer -> return renderer.pageCount }
        }
    }

    fun convertImage(
        inputFile: File,
        outputFile: File,
        targetExt: String,
        options: ConversionOptions
    ): File {
        val raw = BitmapFactory.decodeFile(inputFile.absolutePath)
            ?: throw IllegalArgumentException("Could not decode image: ${inputFile.name}")
        val oriented = applyExifRotation(inputFile, raw)
        val edited = applyBitmapEdits(oriented, options)

        if (targetExt == "pdf") {
            writeBitmapsToPdf(listOf(edited), outputFile)
            return outputFile
        }

        if (targetExt == "bmp") {
            writeBmp(edited, outputFile)
            return outputFile
        }

        val format = when (targetExt) {
            "jpg", "jpeg" -> Bitmap.CompressFormat.JPEG
            "webp" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
            else -> Bitmap.CompressFormat.PNG
        }

        val finalBitmap = if (format == Bitmap.CompressFormat.JPEG) flattenAlphaWhite(edited) else edited
        saveBitmapWithTargetKb(finalBitmap, outputFile, format, options.quality, options.targetKb)
        return outputFile
    }

    fun mergeImagesToPdf(imageFiles: List<File>, outputFile: File, options: ConversionOptions): File {
        val bitmaps = imageFiles.map { f ->
            val raw = BitmapFactory.decodeFile(f.absolutePath)
                ?: throw IllegalArgumentException("Invalid image: ${f.name}")
            applyBitmapEdits(applyExifRotation(f, raw), options)
        }
        writeBitmapsToPdf(bitmaps, outputFile)
        return outputFile
    }

    fun convertPdfToImages(
        inputFile: File,
        outputFile: File,
        targetExt: String,
        options: ConversionOptions
    ): File {
        ParcelFileDescriptor.open(inputFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val total = renderer.pageCount
                val indices = parsePageRange(options.pageRange, total)
                val scale = options.dpi / 72f
                val format = when (targetExt) {
                    "jpg", "jpeg" -> Bitmap.CompressFormat.JPEG
                    "webp" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        Bitmap.CompressFormat.WEBP_LOSSY
                    } else {
                        @Suppress("DEPRECATION")
                        Bitmap.CompressFormat.WEBP
                    }
                    else -> Bitmap.CompressFormat.PNG
                }

                if (indices.size == 1) {
                    val bmp = renderPdfPage(renderer, indices.first(), scale)
                    saveBitmapWithTargetKb(bmp, outputFile, format, options.quality, options.targetKb)
                    return outputFile
                }

                // Multi-page -> ZIP of rendered pages
                val zipFile = File(outputFile.parentFile, "${outputFile.nameWithoutExtension}.zip")
                ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
                    for (idx in indices) {
                        val bmp = renderPdfPage(renderer, idx, scale)
                        val bytes = ByteArrayOutputStream().use { baos ->
                            bmp.compress(format, options.quality.coerceIn(1, 100), baos)
                            baos.toByteArray()
                        }
                        zos.putNextEntry(ZipEntry("page_${(idx + 1).toString().padStart(3, '0')}.$targetExt"))
                        zos.write(bytes)
                        zos.closeEntry()
                    }
                }
                return zipFile
            }
        }
    }

    private fun renderPdfPage(renderer: PdfRenderer, pageIndex: Int, scale: Float): Bitmap {
        renderer.openPage(pageIndex).use { page ->
            val w = max(1, (page.width * scale).roundToInt())
            val h = max(1, (page.height * scale).roundToInt())
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return bmp
        }
    }

    private fun writeBitmapsToPdf(bitmaps: List<Bitmap>, outputFile: File) {
        val doc = PdfDocument()
        try {
            bitmaps.forEachIndexed { idx, bmp ->
                val pageInfo = PdfDocument.PageInfo.Builder(bmp.width, bmp.height, idx + 1).create()
                val page = doc.startPage(pageInfo)
                page.canvas.drawColor(Color.WHITE)
                page.canvas.drawBitmap(bmp, 0f, 0f, null)
                doc.finishPage(page)
            }
            FileOutputStream(outputFile).use { fos -> doc.writeTo(fos) }
        } finally {
            doc.close()
        }
    }

    private fun applyExifRotation(file: File, bmp: Bitmap): Bitmap {
        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.preScale(1f, -1f)
            else -> return bmp
        }
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
    }

    private fun applyBitmapEdits(src: Bitmap, options: ConversionOptions): Bitmap {
        var current = src

        // Resize
        val targetSize: Pair<Int, Int>? = when {
            options.scalePercent != 100 -> {
                val factor = options.scalePercent / 100.0
                max(1, (current.width * factor).roundToInt()) to max(1, (current.height * factor).roundToInt())
            }
            options.width != null || options.height != null -> {
                val w = options.width
                val h = options.height
                if (options.keepAspect) {
                    when {
                        w != null && h != null -> {
                            val ratio = minOf(w.toDouble() / current.width, h.toDouble() / current.height)
                            max(1, (current.width * ratio).roundToInt()) to max(1, (current.height * ratio).roundToInt())
                        }
                        w != null -> {
                            val ratio = w.toDouble() / current.width
                            w to max(1, (current.height * ratio).roundToInt())
                        }
                        else -> {
                            val ratio = h!!.toDouble() / current.height
                            max(1, (current.width * ratio).roundToInt()) to h
                        }
                    }
                } else {
                    (w ?: current.width) to (h ?: current.height)
                }
            }
            else -> null
        }

        if (targetSize != null) {
            current = Bitmap.createScaledBitmap(current, targetSize.first, targetSize.second, true)
        }

        // Rotate / Flip
        if (options.rotateDeg % 360 != 0 || options.flipH || options.flipV) {
            val m = Matrix()
            if (options.rotateDeg % 360 != 0) m.postRotate(options.rotateDeg.toFloat())
            m.postScale(if (options.flipH) -1f else 1f, if (options.flipV) -1f else 1f)
            current = Bitmap.createBitmap(current, 0, 0, current.width, current.height, m, true)
        }

        // Color Filters
        val needsColorFilter = options.grayscale || options.sepia || options.invert ||
            kotlin.math.abs(options.brightness - 1f) > 0.01f ||
            kotlin.math.abs(options.contrast - 1f) > 0.01f

        if (needsColorFilter) {
            val cm = ColorMatrix()
            if (options.grayscale) {
                cm.postConcat(ColorMatrix().apply { setSaturation(0f) })
            }
            if (options.sepia) {
                cm.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            0.393f, 0.769f, 0.189f, 0f, 0f,
                            0.349f, 0.686f, 0.168f, 0f, 0f,
                            0.272f, 0.534f, 0.131f, 0f, 0f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
            if (options.invert) {
                cm.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            -1f, 0f, 0f, 0f, 255f,
                            0f, -1f, 0f, 0f, 255f,
                            0f, 0f, -1f, 0f, 255f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
            if (kotlin.math.abs(options.brightness - 1f) > 0.01f || kotlin.math.abs(options.contrast - 1f) > 0.01f) {
                val c = options.contrast
                val b = (options.brightness - 1f) * 255f
                val t = 128f * (1f - c) + b
                cm.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            c, 0f, 0f, 0f, t,
                            0f, c, 0f, 0f, t,
                            0f, 0f, c, 0f, t,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }

            val out = Bitmap.createBitmap(current.width, current.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(cm) }
            canvas.drawBitmap(current, 0f, 0f, paint)
            current = out
        }

        return current
    }

    private fun flattenAlphaWhite(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.RGB_565)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(src, 0f, 0f, null)
        return out
    }

    private fun saveBitmapWithTargetKb(
        bitmap: Bitmap,
        outputFile: File,
        format: Bitmap.CompressFormat,
        quality: Int,
        targetKb: Int?
    ) {
        val q = quality.coerceIn(5, 100)
        if (targetKb == null || format == Bitmap.CompressFormat.PNG) {
            FileOutputStream(outputFile).use { fos -> bitmap.compress(format, q, fos) }
            return
        }

        val targetBytes = targetKb * 1024
        var low = 5
        var high = q
        var best: ByteArray? = null

        while (low <= high) {
            val mid = (low + high) / 2
            val data = ByteArrayOutputStream().use { baos ->
                bitmap.compress(format, mid, baos)
                baos.toByteArray()
            }
            if (data.size <= targetBytes) {
                best = data
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        val finalBytes = best ?: ByteArrayOutputStream().use { baos ->
            bitmap.compress(format, 5, baos)
            baos.toByteArray()
        }
        outputFile.writeBytes(finalBytes)
    }

    private fun writeBmp(bitmap: Bitmap, outputFile: File) {
        val w = bitmap.width
        val h = bitmap.height
        val rowBytes = w * 3
        val padding = (4 - (rowBytes % 4)) % 4
        val imageSize = (rowBytes + padding) * h
        val fileSize = 54 + imageSize

        val buffer = ByteBuffer.allocate(fileSize).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put('B'.code.toByte())
        buffer.put('M'.code.toByte())
        buffer.putInt(fileSize)
        buffer.putInt(0)
        buffer.putInt(54)
        buffer.putInt(40)
        buffer.putInt(w)
        buffer.putInt(h)
        buffer.putShort(1)
        buffer.putShort(24)
        buffer.putInt(0)
        buffer.putInt(imageSize)
        buffer.putInt(2835)
        buffer.putInt(2835)
        buffer.putInt(0)
        buffer.putInt(0)

        for (y in h - 1 downTo 0) {
            for (x in 0 until w) {
                val pixel = bitmap.getPixel(x, y)
                buffer.put((pixel and 0xFF).toByte())
                buffer.put(((pixel shr 8) and 0xFF).toByte())
                buffer.put(((pixel shr 16) and 0xFF).toByte())
            }
            repeat(padding) { buffer.put(0) }
        }
        outputFile.writeBytes(buffer.array())
    }

    // -------------------------------------------------------------------------
    // Documents & Structured Data (JSON / YAML / CSV / TSV / XML / MD / HTML / TXT / PDF)
    // -------------------------------------------------------------------------

    fun convertDataOrDoc(
        inputFile: File,
        outputFile: File,
        sourceExt: String,
        targetExt: String
    ): File {
        val rawText = inputFile.readText(Charsets.UTF_8)

        if (FormatRegistry.categoryOf(sourceExt) == FileCategory.DATA) {
            val parsed = parseStructuredData(rawText, sourceExt)
            val serialized = serializeStructuredData(parsed, targetExt, inputFile.nameWithoutExtension)
            if (targetExt == "pdf") {
                writeTextToPdf(serialized, outputFile)
            } else {
                outputFile.writeText(serialized, Charsets.UTF_8)
            }
            return outputFile
        }

        // Document (txt / md / html)
        val plain = when (sourceExt) {
            "html", "htm" -> rawText.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()
            else -> rawText
        }
        when (targetExt) {
            "txt" -> outputFile.writeText(plain, Charsets.UTF_8)
            "md" -> outputFile.writeText(plain, Charsets.UTF_8)
            "html", "htm" -> {
                val body = plain.lines().joinToString("\n") { line ->
                    val esc = escapeHtml(line)
                    when {
                        line.startsWith("# ") -> "<h1>${esc.removePrefix("# ")}</h1>"
                        line.startsWith("## ") -> "<h2>${esc.removePrefix("## ")}</h2>"
                        line.isBlank() -> "<br/>"
                        else -> "<p>$esc</p>"
                    }
                }
                outputFile.writeText(
                    "<!DOCTYPE html><html><head><meta charset='utf-8'><title>${escapeHtml(inputFile.nameWithoutExtension)}</title></head><body>$body</body></html>",
                    Charsets.UTF_8
                )
            }
            "pdf" -> writeTextToPdf(plain, outputFile)
            else -> outputFile.writeText(plain, Charsets.UTF_8)
        }
        return outputFile
    }

    fun parseStructuredData(raw: String, ext: String): Any {
        return when (ext) {
            "json" -> {
                val trimmed = raw.trim()
                if (trimmed.startsWith("[")) jsonArrayToList(JSONArray(trimmed))
                else jsonObjectToMap(JSONObject(trimmed))
            }
            "yaml", "yml" -> Yaml().load<Any>(raw) ?: emptyMap<String, Any>()
            "csv", "tsv" -> parseDelimited(raw, if (ext == "tsv") '\t' else ',')
            "xml" -> parseXml(raw)
            else -> mapOf("content" to raw)
        }
    }

    @Suppress("UNCHECKED_CAST")
    fun serializeStructuredData(data: Any, targetExt: String, title: String): String {
        return when (targetExt) {
            "json" -> when (data) {
                is List<*> -> JSONArray(data).toString(2)
                is Map<*, *> -> JSONObject(data).toString(2)
                else -> JSONObject(mapOf("value" to data)).toString(2)
            }
            "yaml", "yml" -> {
                val opts = DumperOptions().apply {
                    defaultFlowStyle = DumperOptions.FlowStyle.BLOCK
                    isPrettyFlow = true
                }
                Yaml(opts).dump(data)
            }
            "csv", "tsv" -> toDelimited(data, if (targetExt == "tsv") '\t' else ',')
            "xml" -> toXmlString("root", data)
            "md" -> toMarkdownTable(data)
            "html" -> toHtmlTable(data, title)
            "pdf", "txt" -> when (data) {
                is List<*> -> JSONArray(data).toString(2)
                is Map<*, *> -> JSONObject(data).toString(2)
                else -> data.toString()
            }
            else -> data.toString()
        }
    }

    private fun writeTextToPdf(text: String, outputFile: File) {
        val doc = PdfDocument()
        try {
            val paint = Paint().apply {
                color = Color.BLACK
                textSize = 11f
                isAntiAlias = true
            }
            val pageW = 595
            val pageH = 842
            val margin = 42f
            val lineHeight = 16f
            var y = margin + 10f
            var pageNum = 1
            var page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())

            val wrappedLines = mutableListOf<String>()
            for (raw in text.lines()) {
                if (raw.length <= 82) wrappedLines.add(raw)
                else raw.chunked(82).forEach { wrappedLines.add(it) }
            }

            for (line in wrappedLines) {
                if (y > pageH - margin) {
                    doc.finishPage(page)
                    pageNum++
                    page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
                    y = margin + 10f
                }
                page.canvas.drawText(line, margin, y, paint)
                y += lineHeight
            }
            doc.finishPage(page)
            FileOutputStream(outputFile).use { fos -> doc.writeTo(fos) }
        } finally {
            doc.close()
        }
    }

    private fun jsonObjectToMap(obj: JSONObject): Map<String, Any?> {
        val map = linkedMapOf<String, Any?>()
        obj.keys().forEach { key ->
            map[key] = when (val v = obj.get(key)) {
                is JSONObject -> jsonObjectToMap(v)
                is JSONArray -> jsonArrayToList(v)
                JSONObject.NULL -> null
                else -> v
            }
        }
        return map
    }

    private fun jsonArrayToList(arr: JSONArray): List<Any?> {
        return (0 until arr.length()).map { i ->
            when (val v = arr.get(i)) {
                is JSONObject -> jsonObjectToMap(v)
                is JSONArray -> jsonArrayToList(v)
                JSONObject.NULL -> null
                else -> v
            }
        }
    }

    private fun parseDelimited(raw: String, delim: Char): List<Map<String, String>> {
        val lines = raw.lines().filter { it.isNotBlank() }
        if (lines.isEmpty()) return emptyList()
        val headers = splitCsvLine(lines.first(), delim)
        return lines.drop(1).map { line ->
            val cols = splitCsvLine(line, delim)
            headers.mapIndexed { idx, h -> h to cols.getOrElse(idx) { "" } }.toMap()
        }
    }

    private fun splitCsvLine(line: String, delim: Char): List<String> {
        val result = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        for (ch in line) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                ch == delim && !inQuotes -> {
                    result.add(sb.toString().trim())
                    sb.clear()
                }
                else -> sb.append(ch)
            }
        }
        result.add(sb.toString().trim())
        return result
    }

    private fun toTable(data: Any): Pair<List<String>, List<List<String>>> {
        if (data is List<*> && data.isNotEmpty() && data.all { it is Map<*, *> }) {
            val maps = data.filterIsInstance<Map<*, *>>()
            val cols = maps.flatMap { it.keys.map { k -> k.toString() } }.distinct()
            val rows = maps.map { m -> cols.map { c -> m[c]?.toString() ?: "" } }
            return cols to rows
        }
        if (data is Map<*, *>) {
            return listOf("key", "value") to data.entries.map { it.key.toString() to (it.value?.toString() ?: "") }
                .map { listOf(it.first, it.second) }
        }
        return listOf("value") to listOf(listOf(data.toString()))
    }

    private fun toDelimited(data: Any, delim: Char): String {
        val (cols, rows) = toTable(data)
        fun esc(s: String): String =
            if (s.contains(delim) || s.contains('"') || s.contains('\n')) "\"${s.replace("\"", "\"\"")}\"" else s
        return (listOf(cols) + rows).joinToString("\n") { row -> row.joinToString(delim.toString()) { esc(it) } }
    }

    private fun toMarkdownTable(data: Any): String {
        val (cols, rows) = toTable(data)
        val head = "| ${cols.joinToString(" | ")} |"
        val sep = "| ${cols.joinToString(" | ") { "---" }} |"
        val body = rows.joinToString("\n") { r -> "| ${r.joinToString(" | ")} |" }
        return "$head\n$sep\n$body"
    }

    private fun toHtmlTable(data: Any, title: String): String {
        val (cols, rows) = toTable(data)
        val th = cols.joinToString("") { "<th>${escapeHtml(it)}</th>" }
        val trs = rows.joinToString("") { r -> "<tr>${r.joinToString("") { "<td>${escapeHtml(it)}</td>" }}</tr>" }
        return "<!DOCTYPE html><html><head><meta charset='utf-8'><title>${escapeHtml(title)}</title></head>" +
            "<body><table border='1' cellspacing='0' cellpadding='6'><thead><tr>$th</tr></thead><tbody>$trs</tbody></table></body></html>"
    }

    private fun parseXml(raw: String): Map<String, Any> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(raw.byteInputStream())
        val root = doc.documentElement
        val list = mutableListOf<Map<String, String>>()
        val nodes = root.childNodes
        for (i in 0 until nodes.length) {
            val n = nodes.item(i)
            if (n.nodeType == org.w3c.dom.Node.ELEMENT_NODE) {
                val map = linkedMapOf<String, String>()
                val children = n.childNodes
                for (j in 0 until children.length) {
                    val c = children.item(j)
                    if (c.nodeType == org.w3c.dom.Node.ELEMENT_NODE) {
                        map[c.nodeName] = c.textContent ?: ""
                    }
                }
                if (map.isEmpty()) map[n.nodeName] = n.textContent ?: ""
                list.add(map)
            }
        }
        return mapOf(root.nodeName to list)
    }

    private fun toXmlString(tag: String, value: Any?, indent: Int = 0): String {
        val pad = "  ".repeat(indent)
        val safeTag = tag.replace(Regex("[^A-Za-z0-9_.-]"), "_").ifEmpty { "item" }
        return when (value) {
            is Map<*, *> -> {
                val inner = value.entries.joinToString("\n") { (k, v) -> toXmlString(k.toString(), v, indent + 1) }
                "$pad<$safeTag>\n$inner\n$pad</$safeTag>"
            }
            is List<*> -> {
                val inner = value.joinToString("\n") { item -> toXmlString("item", item, indent + 1) }
                "$pad<$safeTag>\n$inner\n$pad</$safeTag>"
            }
            else -> "$pad<$safeTag>${escapeHtml(value?.toString() ?: "")}</$safeTag>"
        }
    }

    private fun escapeHtml(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    fun parsePageRange(spec: String, total: Int): List<Int> {
        if (spec.isBlank()) return (0 until total).toList()
        val out = linkedSetOf<Int>()
        for (part in spec.split(",")) {
            val p = part.trim()
            if (p.isEmpty()) continue
            if ("-" in p) {
                val (aS, bS) = p.split("-", limit = 2)
                val a = (aS.trim().toIntOrNull() ?: 1).coerceIn(1, total)
                val b = (bS.trim().toIntOrNull() ?: total).coerceIn(1, total)
                for (i in a..b) out.add(i - 1)
            } else {
                val idx = p.toIntOrNull()
                if (idx != null && idx in 1..total) out.add(idx - 1)
            }
        }
        return if (out.isEmpty()) (0 until total).toList() else out.toList()
    }
}
