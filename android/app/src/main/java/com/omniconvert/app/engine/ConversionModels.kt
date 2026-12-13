package com.omniconvert.app.engine

import java.io.File

data class FileMetadata(
    val filename: String,
    val extension: String,
    val category: FileCategory,
    val sizeBytes: Long,
    val width: Int? = null,
    val height: Int? = null,
    val durationMs: Long? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val sampleRate: Int? = null,
    val pageCount: Int? = null,
    val lineCount: Int? = null
)

enum class VideoQuality(val label: String, val crf: Int) {
    HIGH("High (CRF 20)", 20),
    BALANCED("Balanced (CRF 24)", 24),
    COMPACT("Compact (CRF 29)", 29),
    TINY("Tiny (CRF 34)", 34)
}

data class ConversionOptions(
    // Shared Resize / Transform
    val width: Int? = null,
    val height: Int? = null,
    val scalePercent: Int = 100,
    val keepAspect: Boolean = true,
    val rotateDeg: Int = 0,
    val flipH: Boolean = false,
    val flipV: Boolean = false,

    // Image
    val quality: Int = 88,
    val targetKb: Int? = null,
    val grayscale: Boolean = false,
    val sepia: Boolean = false,
    val invert: Boolean = false,
    val brightness: Float = 1.0f,
    val contrast: Float = 1.0f,
    val stripExif: Boolean = true,

    // Video
    val videoQuality: VideoQuality = VideoQuality.BALANCED,
    val fps: Int? = null,
    val removeAudio: Boolean = false,
    val startTime: String = "",
    val endTime: String = "",
    val speed: Float = 1.0f,

    // Audio
    val audioBitrate: String = "192k",
    val sampleRate: Int? = null,
    val channels: Int? = null,
    val volumeDb: Int = 0,
    val normalizeAudio: Boolean = false,

    // PDF
    val pageRange: String = "",
    val dpi: Int = 150
)

data class ConversionResult(
    val outputFile: File,
    val originalFilename: String,
    val outputFilename: String,
    val originalSize: Long,
    val outputSize: Long,
    val mimeType: String,
    val category: FileCategory
)

enum class BatchMode(val label: String) {
    INDIVIDUAL_ZIP("Convert all individually → ZIP"),
    MERGE_PDF("Merge Images → Single PDF"),
    PACK_ZIP("Pack all files → ZIP")
}
