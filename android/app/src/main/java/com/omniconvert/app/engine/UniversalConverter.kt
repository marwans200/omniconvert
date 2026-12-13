package com.omniconvert.app.engine

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object UniversalConverter {

    private fun workDir(context: Context): File {
        return File(context.cacheDir, "converted").apply { mkdirs() }
    }

    fun resolveFilename(context: Context, uri: Uri): String {
        if (uri.scheme == "content") {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return c.getString(idx) ?: "file"
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    }

    suspend fun copyUriToCache(context: Context, uri: Uri): Pair<File, String> = withContext(Dispatchers.IO) {
        val name = resolveFilename(context, uri)
        val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val dest = File(workDir(context), "src_${System.currentTimeMillis()}_$safe")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dest).use { output -> input.copyTo(output) }
        } ?: throw IllegalArgumentException("Unable to open selected file")
        dest to name
    }

    suspend fun probe(file: File, originalName: String): FileMetadata = withContext(Dispatchers.IO) {
        val ext = FormatRegistry.normalizeExt(originalName)
        val cat = FormatRegistry.categoryOf(ext)
        val size = file.length()

        return@withContext when (cat) {
            FileCategory.VIDEO, FileCategory.AUDIO -> {
                val m = runCatching { MediaConverter.probe(file) }.getOrNull()
                FileMetadata(
                    filename = originalName,
                    extension = ext,
                    category = cat,
                    sizeBytes = size,
                    width = m?.width,
                    height = m?.height,
                    durationMs = m?.durationMs,
                    videoCodec = m?.videoCodec,
                    audioCodec = m?.audioCodec,
                    sampleRate = m?.sampleRate
                )
            }
            FileCategory.IMAGE -> {
                val dims = runCatching { ImagePdfDataConverter.probeImage(file) }.getOrNull()
                FileMetadata(
                    filename = originalName,
                    extension = ext,
                    category = cat,
                    sizeBytes = size,
                    width = dims?.first,
                    height = dims?.second
                )
            }
            FileCategory.DOCUMENT -> {
                val pages = if (ext == "pdf") runCatching { ImagePdfDataConverter.probePdfPages(file) }.getOrNull() else null
                val lines = if (ext != "pdf") runCatching { file.readLines().size }.getOrNull() else null
                FileMetadata(
                    filename = originalName,
                    extension = ext,
                    category = cat,
                    sizeBytes = size,
                    pageCount = pages,
                    lineCount = lines
                )
            }
            FileCategory.DATA -> {
                val lines = runCatching { file.readLines().size }.getOrNull()
                FileMetadata(
                    filename = originalName,
                    extension = ext,
                    category = cat,
                    sizeBytes = size,
                    lineCount = lines
                )
            }
            else -> FileMetadata(originalName, ext, cat, size)
        }
    }

    suspend fun convertSingle(
        context: Context,
        inputFile: File,
        meta: FileMetadata,
        targetExt: String,
        options: ConversionOptions,
        onProgress: (Float) -> Unit
    ): ConversionResult = withContext(Dispatchers.IO) {
        val tgt = FormatRegistry.normalizeExt(targetExt)
        val baseName = meta.filename.substringBeforeLast('.')
        val outFile = File(workDir(context), "${baseName}_converted_${System.currentTimeMillis() % 10000}.$tgt")

        val actualOut: File = when {
            tgt == "zip" && meta.extension != "pdf" -> {
                if (meta.category == FileCategory.ARCHIVE) ArchiveConverter.repackZip(inputFile, outFile)
                else ArchiveConverter.packFiles(listOf(inputFile), outFile)
            }
            meta.category == FileCategory.VIDEO || meta.category == FileCategory.AUDIO -> {
                MediaConverter.convert(inputFile, outFile, meta.extension, tgt, options, meta.durationMs, onProgress)
            }
            meta.category == FileCategory.IMAGE -> {
                if (meta.extension == "gif" && tgt in listOf("mp4", "webm", "mkv")) {
                    MediaConverter.convert(inputFile, outFile, meta.extension, tgt, options, meta.durationMs, onProgress)
                } else {
                    onProgress(0.4f)
                    val res = ImagePdfDataConverter.convertImage(inputFile, outFile, tgt, options)
                    onProgress(1f)
                    res
                }
            }
            meta.extension == "pdf" -> {
                onProgress(0.4f)
                val imgTarget = if (tgt == "zip") "png" else tgt
                val res = ImagePdfDataConverter.convertPdfToImages(inputFile, outFile, imgTarget, options)
                onProgress(1f)
                res
            }
            meta.category == FileCategory.DOCUMENT || meta.category == FileCategory.DATA -> {
                onProgress(0.5f)
                val res = ImagePdfDataConverter.convertDataOrDoc(inputFile, outFile, meta.extension, tgt)
                onProgress(1f)
                res
            }
            else -> {
                ImagePdfDataConverter.convertDataOrDoc(inputFile, outFile, "txt", tgt)
            }
        }

        val actualExt = FormatRegistry.normalizeExt(actualOut.name)
        ConversionResult(
            outputFile = actualOut,
            originalFilename = meta.filename,
            outputFilename = "${baseName}_converted.$actualExt",
            originalSize = inputFile.length(),
            outputSize = actualOut.length(),
            mimeType = FormatRegistry.mimeOf(actualExt),
            category = FormatRegistry.categoryOf(actualExt)
        )
    }

    suspend fun runBatch(
        context: Context,
        inputs: List<Pair<File, String>>,
        mode: BatchMode,
        targetExt: String,
        options: ConversionOptions,
        onProgress: (Float) -> Unit
    ): ConversionResult = withContext(Dispatchers.IO) {
        val dir = workDir(context)
        val stamp = System.currentTimeMillis() % 100000
        val totalOrig = inputs.sumOf { it.first.length() }

        val outFile = when (mode) {
            BatchMode.PACK_ZIP -> {
                onProgress(0.5f)
                val zip = File(dir, "omniconvert_pack_$stamp.zip")
                ArchiveConverter.packFiles(inputs.map { it.first }, zip)
            }
            BatchMode.MERGE_PDF -> {
                onProgress(0.5f)
                val pdf = File(dir, "omniconvert_merged_$stamp.pdf")
                ImagePdfDataConverter.mergeImagesToPdf(inputs.map { it.first }, pdf, options)
            }
            BatchMode.INDIVIDUAL_ZIP -> {
                val convertedFiles = mutableListOf<File>()
                inputs.forEachIndexed { idx, (file, name) ->
                    val meta = probe(file, name)
                    val res = convertSingle(context, file, meta, targetExt, options) {}
                    convertedFiles.add(res.outputFile)
                    onProgress((idx + 1).toFloat() / inputs.size.toFloat())
                }
                val zip = File(dir, "omniconvert_batch_${targetExt}_$stamp.zip")
                ArchiveConverter.packFiles(convertedFiles, zip)
            }
        }
        onProgress(1f)
        val ext = FormatRegistry.normalizeExt(outFile.name)
        ConversionResult(
            outputFile = outFile,
            originalFilename = "${inputs.size} files",
            outputFilename = outFile.name,
            originalSize = totalOrig,
            outputSize = outFile.length(),
            mimeType = FormatRegistry.mimeOf(ext),
            category = FormatRegistry.categoryOf(ext)
        )
    }

    fun saveToDownloads(context: Context, result: ConversionResult): Uri? {
        val resolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, result.outputFilename)
                put(MediaStore.Downloads.MIME_TYPE, result.mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/OmniConvert")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.use { os ->
                result.outputFile.inputStream().use { it.copyTo(os) }
            }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return uri
        }
        return null
    }
}
