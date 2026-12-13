package com.omniconvert.app.engine

enum class FileCategory(val label: String) {
    VIDEO("Video"),
    AUDIO("Audio"),
    IMAGE("Image"),
    DOCUMENT("Document"),
    DATA("Data"),
    ARCHIVE("Archive"),
    UNKNOWN("File")
}

data class FormatSpec(
    val ext: String,
    val label: String,
    val category: FileCategory,
    val mime: String
)

object FormatRegistry {
    val formats: Map<String, FormatSpec> = listOf(
        // Video
        FormatSpec("mp4", "MP4", FileCategory.VIDEO, "video/mp4"),
        FormatSpec("mkv", "MKV", FileCategory.VIDEO, "video/x-matroska"),
        FormatSpec("webm", "WEBM", FileCategory.VIDEO, "video/webm"),
        FormatSpec("avi", "AVI", FileCategory.VIDEO, "video/x-msvideo"),
        FormatSpec("mov", "MOV", FileCategory.VIDEO, "video/quicktime"),
        FormatSpec("flv", "FLV", FileCategory.VIDEO, "video/x-flv"),
        FormatSpec("wmv", "WMV", FileCategory.VIDEO, "video/x-ms-wmv"),
        FormatSpec("m4v", "M4V", FileCategory.VIDEO, "video/x-m4v"),
        FormatSpec("ts", "TS", FileCategory.VIDEO, "video/mp2t"),
        FormatSpec("3gp", "3GP", FileCategory.VIDEO, "video/3gpp"),
        FormatSpec("ogv", "OGV", FileCategory.VIDEO, "video/ogg"),

        // Audio
        FormatSpec("mp3", "MP3", FileCategory.AUDIO, "audio/mpeg"),
        FormatSpec("wav", "WAV", FileCategory.AUDIO, "audio/wav"),
        FormatSpec("flac", "FLAC", FileCategory.AUDIO, "audio/flac"),
        FormatSpec("aac", "AAC", FileCategory.AUDIO, "audio/aac"),
        FormatSpec("m4a", "M4A", FileCategory.AUDIO, "audio/mp4"),
        FormatSpec("ogg", "OGG", FileCategory.AUDIO, "audio/ogg"),
        FormatSpec("opus", "OPUS", FileCategory.AUDIO, "audio/opus"),
        FormatSpec("wma", "WMA", FileCategory.AUDIO, "audio/x-ms-wma"),
        FormatSpec("aiff", "AIFF", FileCategory.AUDIO, "audio/aiff"),
        FormatSpec("ac3", "AC3", FileCategory.AUDIO, "audio/ac3"),

        // Image
        FormatSpec("png", "PNG", FileCategory.IMAGE, "image/png"),
        FormatSpec("jpg", "JPG", FileCategory.IMAGE, "image/jpeg"),
        FormatSpec("jpeg", "JPEG", FileCategory.IMAGE, "image/jpeg"),
        FormatSpec("webp", "WEBP", FileCategory.IMAGE, "image/webp"),
        FormatSpec("bmp", "BMP", FileCategory.IMAGE, "image/bmp"),
        FormatSpec("gif", "GIF", FileCategory.IMAGE, "image/gif"),
        FormatSpec("heic", "HEIC", FileCategory.IMAGE, "image/heic"),

        // Document
        FormatSpec("pdf", "PDF", FileCategory.DOCUMENT, "application/pdf"),
        FormatSpec("md", "Markdown", FileCategory.DOCUMENT, "text/markdown"),
        FormatSpec("html", "HTML", FileCategory.DOCUMENT, "text/html"),
        FormatSpec("htm", "HTM", FileCategory.DOCUMENT, "text/html"),
        FormatSpec("txt", "TXT", FileCategory.DOCUMENT, "text/plain"),

        // Data
        FormatSpec("json", "JSON", FileCategory.DATA, "application/json"),
        FormatSpec("yaml", "YAML", FileCategory.DATA, "application/x-yaml"),
        FormatSpec("yml", "YML", FileCategory.DATA, "application/x-yaml"),
        FormatSpec("csv", "CSV", FileCategory.DATA, "text/csv"),
        FormatSpec("tsv", "TSV", FileCategory.DATA, "text/tab-separated-values"),
        FormatSpec("xml", "XML", FileCategory.DATA, "application/xml"),

        // Archive
        FormatSpec("zip", "ZIP", FileCategory.ARCHIVE, "application/zip")
    ).associateBy { it.ext }

    val videoTargets = listOf("mp4", "mkv", "webm", "avi", "mov", "flv", "wmv", "m4v", "ts", "3gp", "gif")
    val audioTargets = listOf("mp3", "wav", "flac", "aac", "m4a", "ogg", "opus", "wma", "aiff", "ac3")
    val imageTargets = listOf("png", "jpg", "webp", "bmp", "pdf", "zip")
    val docTargets = listOf("pdf", "html", "md", "txt", "zip")
    val dataTargets = listOf("json", "yaml", "csv", "tsv", "xml", "html", "md", "pdf", "txt", "zip")

    fun normalizeExt(nameOrExt: String): String {
        val clean = nameOrExt.trim().lowercase().removePrefix(".")
        return if (clean.contains(".")) clean.substringAfterLast('.') else clean
    }

    fun categoryOf(ext: String): FileCategory {
        return formats[normalizeExt(ext)]?.category ?: FileCategory.UNKNOWN
    }

    fun mimeOf(ext: String): String {
        return formats[normalizeExt(ext)]?.mime ?: "application/octet-stream"
    }

    fun targetsFor(ext: String): List<String> {
        val norm = normalizeExt(ext)
        val cat = categoryOf(norm)
        return when {
            cat == FileCategory.VIDEO -> videoTargets + audioTargets + listOf("png", "jpg", "webp", "zip")
            cat == FileCategory.AUDIO -> audioTargets + listOf("mp4", "zip")
            cat == FileCategory.IMAGE -> {
                val base = imageTargets.toMutableList()
                if (norm == "gif") base.addAll(listOf("mp4", "webm", "mkv"))
                base.distinct()
            }
            norm == "pdf" -> listOf("png", "jpg", "webp", "zip")
            cat == FileCategory.DOCUMENT -> docTargets
            cat == FileCategory.DATA -> dataTargets
            cat == FileCategory.ARCHIVE -> listOf("zip")
            else -> listOf("zip", "txt", "pdf")
        }
    }
}
