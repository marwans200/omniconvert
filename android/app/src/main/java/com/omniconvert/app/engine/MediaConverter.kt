package com.omniconvert.app.engine

import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.FFprobeKit
import com.arthenica.ffmpegkit.ReturnCode
import java.io.File
import java.util.Locale

object MediaConverter {

    private var cachedEncodersOutput: String? = null

    private fun getAvailableEncoders(): String {
        cachedEncodersOutput?.let { return it }
        val session = FFmpegKit.execute("-hide_banner -encoders")
        val out = session.allLogsAsString ?: ""
        cachedEncodersOutput = out
        return out
    }

    private fun pickH264Encoder(): String {
        val enc = getAvailableEncoders()
        return when {
            enc.contains("libx264") -> "libx264"
            enc.contains("libopenh264") -> "libopenh264"
            enc.contains("h264_mediacodec") -> "h264_mediacodec"
            else -> "mpeg4"
        }
    }

    private fun pickMp3Encoder(): String {
        val enc = getAvailableEncoders()
        return if (enc.contains("libmp3lame")) "libmp3lame" else "mp3"
    }

    fun probe(file: File): PartialMediaMeta {
        val infoSession = FFprobeKit.getMediaInformation(file.absolutePath)
        val info = infoSession.mediaInformation ?: return PartialMediaMeta()
        val durSec = info.duration?.toDoubleOrNull()
        val durMs = durSec?.let { (it * 1000).toLong() }

        var width: Int? = null
        var height: Int? = null
        var vCodec: String? = null
        var aCodec: String? = null
        var sampleRate: Int? = null

        info.streams?.forEach { stream ->
            when (stream.type) {
                "video" -> {
                    if (vCodec == null) {
                        vCodec = stream.codec
                        width = stream.width?.toInt()
                        height = stream.height?.toInt()
                    }
                }
                "audio" -> {
                    if (aCodec == null) {
                        aCodec = stream.codec
                        sampleRate = stream.sampleRate?.toIntOrNull()
                    }
                }
            }
        }
        return PartialMediaMeta(width, height, durMs, vCodec, aCodec, sampleRate)
    }

    data class PartialMediaMeta(
        val width: Int? = null,
        val height: Int? = null,
        val durationMs: Long? = null,
        val videoCodec: String? = null,
        val audioCodec: String? = null,
        val sampleRate: Int? = null
    )

    fun convert(
        inputFile: File,
        outputFile: File,
        sourceExt: String,
        targetExt: String,
        options: ConversionOptions,
        totalDurationMs: Long?,
        onProgress: (Float) -> Unit
    ): File {
        val cmdArgs = buildCommand(inputFile, outputFile, sourceExt, targetExt, options)

        if (totalDurationMs != null && totalDurationMs > 0) {
            FFmpegKitConfig.enableStatisticsCallback { stats ->
                val p = (stats.time.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 0.99f)
                onProgress(p)
            }
        }

        val session = FFmpegKit.executeWithArguments(cmdArgs.toTypedArray())
        FFmpegKitConfig.enableStatisticsCallback(null)

        if (!ReturnCode.isSuccess(session.returnCode)) {
            val tail = session.allLogsAsString
                ?.lines()
                ?.takeLast(12)
                ?.joinToString("\n")
                ?: "Unknown FFmpeg error"
            throw RuntimeException("FFmpeg failed (code ${session.returnCode}):\n$tail")
        }
        onProgress(1f)
        return outputFile
    }

    private fun buildCommand(
        inputFile: File,
        outputFile: File,
        sourceExt: String,
        targetExt: String,
        options: ConversionOptions
    ): List<String> {
        val args = mutableListOf("-y", "-hide_banner")
        val audioTargets = FormatRegistry.audioTargets.toSet()
        val imageTargets = setOf("png", "jpg", "jpeg", "webp")

        val start = options.startTime.trim()
        val end = options.endTime.trim()

        if (targetExt in imageTargets) {
            args += listOf("-ss", if (start.isNotEmpty()) start else "00:00:01")
            args += listOf("-i", inputFile.absolutePath)
            val vf = buildVideoFilters(options, forceEven = false)
            if (vf.isNotEmpty()) args += listOf("-vf", vf.joinToString(","))
            args += listOf("-vframes", "1", outputFile.absolutePath)
            return args
        }

        if (start.isNotEmpty()) args += listOf("-ss", start)
        if (end.isNotEmpty()) args += listOf("-to", end)
        args += listOf("-i", inputFile.absolutePath)

        // Audio -> MP4 Waveform Visualizer
        if (sourceExt in audioTargets && targetExt == "mp4") {
            val w = ((options.width ?: 1280) / 2) * 2
            val h = ((options.height ?: 720) / 2) * 2
            val vEnc = pickH264Encoder()
            args += listOf(
                "-filter_complex",
                "[0:a]showwaves=s=${w}x${h}:mode=cline:colors=#ffff5e|#d8d842:rate=30,format=yuv420p[v]",
                "-map", "[v]", "-map", "0:a",
                "-c:v", vEnc,
                "-c:a", "aac", "-b:a", options.audioBitrate,
                "-shortest",
                outputFile.absolutePath
            )
            return args
        }

        // Video/Audio -> Audio (Extraction or Transcode)
        if (targetExt in audioTargets) {
            args += "-vn"
            val af = buildAudioFilters(options)
            if (af.isNotEmpty()) args += listOf("-af", af.joinToString(","))
            options.sampleRate?.let { args += listOf("-ar", it.toString()) }
            options.channels?.let { args += listOf("-ac", it.toString()) }
            args += audioCodecArgs(targetExt, options.audioBitrate)
            args += outputFile.absolutePath
            return args
        }

        // Video -> GIF
        if (targetExt == "gif") {
            val fps = options.fps ?: 12
            val vf = buildVideoFilters(options, defaultWidth = options.width ?: 480, forceEven = false)
            val prefix = if (vf.isNotEmpty()) "fps=$fps,${vf.joinToString(",")}," else "fps=$fps,"
            args += listOf(
                "-vf", "${prefix}split[s0][s1];[s0]palettegen=max_colors=128[p];[s1][p]paletteuse=dither=bayer",
                "-loop", "0",
                outputFile.absolutePath
            )
            return args
        }

        // Video -> Video
        val vf = buildVideoFilters(options, forceEven = true).toMutableList()
        if (kotlin.math.abs(options.speed - 1.0f) > 0.01f) {
            val pts = String.format(Locale.US, "%.4f", 1.0f / options.speed)
            vf.add("setpts=$pts*PTS")
        }
        if (vf.isNotEmpty()) args += listOf("-vf", vf.joinToString(","))

        options.fps?.let { args += listOf("-r", it.toString()) }

        if (options.removeAudio || sourceExt == "gif") {
            args += "-an"
        } else {
            val af = buildAudioFilters(options)
            if (af.isNotEmpty()) args += listOf("-af", af.joinToString(","))
        }

        args += videoCodecArgs(targetExt, options.videoQuality.crf, options.audioBitrate, options.removeAudio || sourceExt == "gif")
        args += outputFile.absolutePath
        return args
    }

    private fun buildVideoFilters(
        options: ConversionOptions,
        defaultWidth: Int? = null,
        forceEven: Boolean = true
    ): List<String> {
        val vf = mutableListOf<String>()
        val w = options.width ?: defaultWidth
        val h = options.height
        if (options.scalePercent != 100) {
            val factor = String.format(Locale.US, "%.4f", options.scalePercent / 100.0)
            vf.add("scale=iw*$factor:ih*$factor:flags=lanczos")
        } else if (w != null || h != null) {
            val sw = w ?: -2
            val sh = h ?: -2
            if (sw > 0 && sh > 0) {
                vf.add("scale=$sw:$sh:force_original_aspect_ratio=decrease:flags=lanczos")
            } else {
                vf.add("scale=$sw:$sh:flags=lanczos")
            }
        }

        when (options.rotateDeg) {
            90 -> vf.add("transpose=1")
            180 -> vf.add("transpose=1,transpose=1")
            270 -> vf.add("transpose=2")
        }
        if (options.flipH) vf.add("hflip")
        if (options.flipV) vf.add("vflip")
        if (options.grayscale) vf.add("hue=s=0")
        if (forceEven) vf.add("scale=trunc(iw/2)*2:trunc(ih/2)*2")
        return vf
    }

    private fun buildAudioFilters(options: ConversionOptions): List<String> {
        val af = mutableListOf<String>()
        if (options.volumeDb != 0) af.add("volume=${options.volumeDb}dB")
        if (options.normalizeAudio) af.add("loudnorm")
        if (kotlin.math.abs(options.speed - 1.0f) > 0.01f) {
            var s = options.speed
            while (s > 2.0f) {
                af.add("atempo=2.0"); s /= 2.0f
            }
            while (s < 0.5f) {
                af.add("atempo=0.5"); s /= 0.5f
            }
            if (kotlin.math.abs(s - 1.0f) > 0.01f) {
                af.add(String.format(Locale.US, "atempo=%.4f", s))
            }
        }
        return af
    }

    private fun audioCodecArgs(ext: String, bitrate: String): List<String> {
        return when (ext) {
            "mp3" -> listOf("-c:a", pickMp3Encoder(), "-b:a", bitrate)
            "wav" -> listOf("-c:a", "pcm_s16le")
            "flac" -> listOf("-c:a", "flac")
            "aac", "m4a" -> listOf("-c:a", "aac", "-b:a", bitrate)
            "ogg" -> listOf("-c:a", "libvorbis", "-b:a", bitrate)
            "opus" -> listOf("-c:a", "libopus", "-b:a", bitrate)
            "wma" -> listOf("-c:a", "wmav2", "-b:a", bitrate)
            "aiff" -> listOf("-c:a", "pcm_s16be")
            "ac3" -> listOf("-c:a", "ac3", "-b:a", bitrate)
            else -> listOf("-c:a", "aac", "-b:a", bitrate)
        }
    }

    private fun videoCodecArgs(ext: String, crf: Int, audioBitrate: String, noAudio: Boolean): List<String> {
        val audioPart = if (noAudio) emptyList() else when (ext) {
            "webm" -> listOf("-c:a", "libopus", "-b:a", audioBitrate)
            "avi", "flv" -> listOf("-c:a", pickMp3Encoder(), "-b:a", audioBitrate)
            "wmv" -> listOf("-c:a", "wmav2", "-b:a", audioBitrate)
            "ogv" -> listOf("-c:a", "libvorbis", "-b:a", audioBitrate)
            else -> listOf("-c:a", "aac", "-b:a", audioBitrate)
        }

        val h264 = pickH264Encoder()
        val videoPart = when (ext) {
            "mp4", "m4v", "mov", "mkv", "ts", "3gp" -> {
                val base = mutableListOf("-c:v", h264, "-pix_fmt", "yuv420p")
                if (h264 == "libx264") base += listOf("-preset", "medium", "-crf", crf.toString())
                if (ext in listOf("mp4", "m4v", "mov")) base += listOf("-movflags", "+faststart")
                base
            }
            "webm" -> {
                val enc = getAvailableEncoders()
                val vp = if (enc.contains("libvpx-vp9")) "libvpx-vp9" else "libvpx"
                listOf("-c:v", vp, "-crf", (crf + 6).coerceIn(18, 45).toString(), "-b:v", "0")
            }
            "avi" -> listOf("-c:v", "mpeg4", "-q:v", ((crf - 10) / 2 + 2).coerceIn(2, 20).toString())
            "flv" -> listOf("-c:v", "flv")
            "wmv" -> listOf("-c:v", "wmv2")
            "ogv" -> listOf("-c:v", "libtheora", "-q:v", "7")
            else -> listOf("-c:v", h264, "-pix_fmt", "yuv420p")
        }
        return videoPart + audioPart
    }
}
