package com.ytcutter.app

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.max

object ClipDownloader {

    private const val TAG = "ClipDownloader"
    private const val MAX_SEGMENTS = 8
    private const val MAX_SEGMENT_SEC = 600
    private const val MAX_TOTAL_SEC = 1800

    fun fetchInfo(url: String): JSONObject {
        val normalized = normalizeUrl(url)
        val request = YoutubeDLRequest(normalized)
        applyCommonOptions(request)

        Log.i(TAG, "Fetching info for $normalized")
        val info = YoutubeDL.getInstance().getInfo(request)

        val duration = info.duration.toDouble().toInt()
        val videoId = extractVideoId(normalized, info.id)

        return JSONObject().apply {
            put("title", info.title?.takeIf { it.isNotBlank() } ?: "Unknown")
            put("duration", duration)
            put("duration_text", secondsToTimestamp(duration.toDouble()))
            put("thumbnail", "https://i.ytimg.com/vi/$videoId/hqdefault.jpg")
            put("video_id", videoId)
        }
    }

    fun downloadClipsCombined(
        context: Context,
        url: String,
        segments: List<VideoMerger.Segment>,
        quality: Int,
        transition: String,
        transitionSec: Double,
        onProgress: (Int, String) -> Unit,
    ): String {
        require(segments.isNotEmpty()) { "Kam se kam 1 clip select karo" }
        require(segments.size <= MAX_SEGMENTS) { "Maximum $MAX_SEGMENTS clips allowed" }

        val normalized = normalizeUrl(url)
        val totalDuration = segments.sumOf { it.duration }
        if (totalDuration > MAX_TOTAL_SEC) {
            throw IllegalArgumentException("Total clip time 30 minute se zyada nahi ho sakti")
        }

        segments.forEach { seg ->
            if (seg.duration <= 0) throw IllegalArgumentException("Har clip ka end, start se baad hona chahiye")
            if (seg.duration > MAX_SEGMENT_SEC) throw IllegalArgumentException("Ek clip maximum 10 minute ki ho sakti hai")
        }

        val videoQuality = VideoQuality.parse(quality)
        Log.i(TAG, "Download quality: ${VideoQuality.label(videoQuality)}")

        FfmpegHelper.init(context)
        val workDir = getWorkDir(context)
        workDir.listFiles()?.forEach { it.delete() }

        val clipFiles = mutableListOf<File>()
        val durations = mutableListOf<Double>()

        segments.forEachIndexed { index, segment ->
            val pctBase = (index * 80) / segments.size
            onProgress(pctBase, "Clip ${index + 1}/${segments.size} (${VideoQuality.label(videoQuality)})...")

            val clipFile = downloadSingleSegment(
                context,
                normalized,
                segment.start,
                segment.end,
                workDir,
                index,
                videoQuality,
            ) { localPct ->
                val overall = pctBase + (localPct * 80 / segments.size / 100)
                onProgress(overall, "Clip ${index + 1}/${segments.size} download... $localPct%")
            }

            clipFiles.add(clipFile)
            durations.add(segment.duration)
        }

        onProgress(82, "${VideoQuality.label(videoQuality)} me save ho rahi hai...")

        val title = safeFilename(
            try {
                fetchInfo(normalized).optString("title", "youtube-clip")
            } catch (_: Exception) {
                "youtube-clip"
            }
        )

        if (segments.size == 1) {
            onProgress(95, "Downloads folder me save ho rahi hai...")
            val filename = saveToDownloads(context, clipFiles[0], "${title}_${VideoQuality.label(videoQuality)}.mp4")
            workDir.listFiles()?.forEach { it.delete() }
            onProgress(100, "Done!")
            return filename
        }

        FfmpegHelper.init(context)
        val mergedFile = File(workDir, "merged_${System.currentTimeMillis()}.mp4")

        VideoMerger.mergeWithTransitions(
            context = context,
            clipFiles = clipFiles,
            durations = durations,
            quality = videoQuality,
            transition = transition,
            transitionSec = transitionSec,
            outputFile = mergedFile,
        )

        onProgress(95, "Downloads folder me save ho rahi hai...")

        val filename = saveToDownloads(context, mergedFile, "${title}_combined_${VideoQuality.label(videoQuality)}.mp4")

        workDir.listFiles()?.forEach { it.delete() }
        onProgress(100, "Done!")
        return filename
    }

    fun parseSegments(json: JSONArray): List<VideoMerger.Segment> {
        val list = mutableListOf<VideoMerger.Segment>()
        for (i in 0 until json.length()) {
            val obj = json.getJSONObject(i)
            val start = parseTimeToSeconds(obj.getString("start"))
            val end = parseTimeToSeconds(obj.getString("end"))
            list.add(VideoMerger.Segment(start, end))
        }
        return list
    }

    fun parseQuality(value: Int): Int = VideoQuality.parse(value)

    private fun downloadSingleSegment(
        context: Context,
        url: String,
        startSec: Double,
        endSec: Double,
        workDir: File,
        index: Int,
        quality: Int,
        onProgress: (Int) -> Unit,
    ): File {
        val segmentDir = File(workDir, "seg_$index").apply { mkdirs() }
        val format = VideoQuality.ytdlpFormat(quality)
        val formatFallback = VideoQuality.ytdlpFormatFallback(quality)

        val strategies = listOf(
            { downloadViaSections(url, startSec, endSec, segmentDir, quality, format, onProgress) },
            { downloadViaSections(url, startSec, endSec, segmentDir, quality, formatFallback, onProgress) },
            { downloadViaSectionsWithKeyframeCuts(url, startSec, endSec, segmentDir, quality, format, onProgress) },
            { downloadViaStream(url, startSec, endSec, segmentDir, quality, onProgress) },
        )

        var lastError: Exception? = null
        for (strategy in strategies) {
            try {
                val raw = strategy()
                onProgress(90)
                return enforceQuality(context, raw, segmentDir, quality, onProgress)
            } catch (e: Exception) {
                lastError = e
                segmentDir.listFiles()?.forEach { it.delete() }
            }
        }
        throw lastError ?: IllegalStateException("Clip ${index + 1} download fail")
    }

    private fun enforceQuality(
        context: Context,
        input: File,
        workDir: File,
        quality: Int,
        onProgress: ((Int) -> Unit)? = null,
    ): File {
        if (!input.exists() || input.length() < 1024) {
            throw IllegalStateException("Downloaded clip khali hai")
        }

        onProgress?.invoke(92)
        FfmpegHelper.init(context)
        val srcHeight = FfmpegHelper.probeVideoHeight(input)
        val target = VideoQuality.parse(quality)
        val out = File(workDir, "clip_${target}p_${System.currentTimeMillis()}.mp4")

        Log.i(TAG, "Source=${srcHeight}px target=${VideoQuality.label(target)} raw=${input.length()}B")

        // YouTube se sahi quality mili — re-encode mat karo (1080p sharp rahega)
        if (VideoQuality.heightMatchesSource(srcHeight, target)) {
            if (FfmpegHelper.remuxCopy(input, out)) {
                input.delete()
                onProgress?.invoke(100)
                Log.i(TAG, "Original ${srcHeight}p preserved (${out.length()}B)")
                return out
            }
        }

        // Zyada badi stream — sirf downscale
        if (srcHeight > target + 40) {
            if (FfmpegHelper.encodeToQuality(input, out, target, downscaleOnly = true)) {
                input.delete()
                onProgress?.invoke(100)
                return out
            }
        }

        // Chhoti stream — fake upscale mat karo, original rakho
        if (srcHeight in 1 until target - 40) {
            Log.w(TAG, "YouTube pe ${VideoQuality.label(target)} nahi mili — ${srcHeight}p save ho rahi hai")
            if (FfmpegHelper.remuxCopy(input, out)) {
                input.delete()
                onProgress?.invoke(100)
                return out
            }
        }

        // 360/480 ke liye encode (size control)
        if (target <= 480) {
            if (FfmpegHelper.encodeToQuality(input, out, target, downscaleOnly = true)) {
                input.delete()
                onProgress?.invoke(100)
                return out
            }
        }

        // Last resort
        if (FfmpegHelper.remuxCopy(input, out)) {
            input.delete()
            onProgress?.invoke(100)
            return out
        }

        throw IllegalStateException("${VideoQuality.label(target)} save fail — dobara try karo")
    }

    private fun getWorkDir(context: Context): File {
        return File(context.getExternalFilesDir(null), "YTCutter/work").apply { mkdirs() }
    }

    private fun applyCommonOptions(request: YoutubeDLRequest) {
        request.addOption("--no-warnings")
        request.addOption("--no-mtime")
        request.addOption("--extractor-args", VideoQuality.ytdlpPlayerClient())
    }

    private fun downloadViaSections(
        url: String,
        startSec: Double,
        endSec: Double,
        workDir: File,
        quality: Int,
        format: String,
        onProgress: (Int) -> Unit,
    ): File {
        val outputTemplate = File(workDir, "clip_${System.currentTimeMillis()}.%(ext)s").absolutePath
        val section = "*${secondsToTimestamp(startSec)}-${secondsToTimestamp(endSec)}"

        val request = YoutubeDLRequest(url).apply {
            applyCommonOptions(this)
            addOption("-f", format)
            addOption("-S", VideoQuality.ytdlpSort(quality))
            addOption("-o", outputTemplate)
            addOption("--download-sections", section)
            addOption("--merge-output-format", "mp4")
            addOption("--postprocessor-args", "ffmpeg:-movflags +faststart")
        }
        Log.i(TAG, "Section download f='$format' S='${VideoQuality.ytdlpSort(quality)}'")

        var lastProgress = 0
        val response = YoutubeDL.getInstance().execute(request, "clip_sections") { progress, _, line ->
            val pct = progress.toInt().takeIf { it in 1..99 } ?: parseProgress(line)
            if (pct != null && pct != lastProgress) {
                lastProgress = pct
                onProgress(pct)
            }
        }

        if (response.exitCode != 0) {
            throw IllegalStateException(response.err.ifBlank { "Section download fail" })
        }

        return findOutputFile(workDir)
    }

    /** Last-resort section cut — may re-encode at cuts; only when clean copy fails */
    private fun downloadViaSectionsWithKeyframeCuts(
        url: String,
        startSec: Double,
        endSec: Double,
        workDir: File,
        quality: Int,
        format: String,
        onProgress: (Int) -> Unit,
    ): File {
        val outputTemplate = File(workDir, "clip_kf_${System.currentTimeMillis()}.%(ext)s").absolutePath
        val section = "*${secondsToTimestamp(startSec)}-${secondsToTimestamp(endSec)}"

        val request = YoutubeDLRequest(url).apply {
            applyCommonOptions(this)
            addOption("-f", format)
            addOption("-S", VideoQuality.ytdlpSort(quality))
            addOption("-o", outputTemplate)
            addOption("--download-sections", section)
            addOption("--force-keyframes-at-cuts")
            addOption("--merge-output-format", "mp4")
            addOption("--postprocessor-args", "ffmpeg:-movflags +faststart")
        }

        var lastProgress = 0
        val response = YoutubeDL.getInstance().execute(request, "clip_sections_kf") { progress, _, line ->
            val pct = progress.toInt().takeIf { it in 1..99 } ?: parseProgress(line)
            if (pct != null && pct != lastProgress) {
                lastProgress = pct
                onProgress(pct)
            }
        }

        if (response.exitCode != 0) {
            throw IllegalStateException(response.err.ifBlank { "Keyframe section download fail" })
        }

        return findOutputFile(workDir)
    }

    private fun downloadViaStream(
        url: String,
        startSec: Double,
        endSec: Double,
        workDir: File,
        quality: Int,
        onProgress: (Int) -> Unit,
    ): File {
        onProgress(15)

        val infoRequest = YoutubeDLRequest(url).apply {
            applyCommonOptions(this)
            addOption("-f", VideoQuality.ytdlpFormat(quality))
            addOption("-S", VideoQuality.ytdlpSort(quality))
        }
        val info = YoutubeDL.getInstance().getInfo(infoRequest)
        val streamUrl = info.url ?: throw IllegalStateException("Stream URL nahi mila")

        onProgress(25)
        val outputFile = File(workDir, "clip_stream_${System.currentTimeMillis()}.mp4")
        val duration = endSec - startSec

        val request = YoutubeDLRequest(streamUrl).apply {
            addOption("-o", outputFile.absolutePath)
            addOption("--downloader", "ffmpeg")
            addOption("--downloader-args", "ffmpeg_i:-ss $startSec -t $duration")
        }

        val response = YoutubeDL.getInstance().execute(request, "clip_stream") { progress, _, _ ->
            onProgress(25 + (progress * 0.7f).toInt())
        }

        if (response.exitCode != 0 || !outputFile.exists() || outputFile.length() == 0L) {
            throw IllegalStateException("Stream trim fail")
        }

        return outputFile
    }

    private fun findOutputFile(workDir: File): File {
        return workDir.listFiles()
            ?.filter { it.isFile && it.length() > 1024 }
            ?.maxByOrNull { it.lastModified() }
            ?: throw IllegalStateException("Clip file nahi bani")
    }

    private fun parseProgress(line: String): Int? {
        val match = Regex("""(\d+(?:\.\d+)?)%""").find(line) ?: return null
        return match.groupValues[1].toFloatOrNull()?.toInt()
    }

    fun normalizeUrl(url: String): String {
        var u = url.trim()
        if (!u.startsWith("http")) u = "https://$u"
        if (u.contains("youtube.com") || u.contains("youtu.be")) return u
        throw IllegalArgumentException("Sirf YouTube link paste karo")
    }

    fun parseTimeToSeconds(value: String): Double {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) throw IllegalArgumentException("Time khali hai")
        if (trimmed.matches(Regex("""\d+(\.\d+)?"""))) return trimmed.toDouble()

        val parts = trimmed.split(":").map { it.toDouble() }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> throw IllegalArgumentException("Galat time format: $value")
        }
    }

    fun secondsToTimestamp(seconds: Double): String {
        val total = max(0, seconds.toInt())
        val hours = total / 3600
        val minutes = (total % 3600) / 60
        val secs = total % 60
        return if (hours > 0) {
            "$hours:${minutes.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"
        } else {
            "$minutes:${secs.toString().padStart(2, '0')}"
        }
    }

    private fun extractVideoId(url: String, fallback: String?): String {
        val patterns = listOf(
            Regex("""[?&]v=([^&]+)"""),
            Regex("""youtu\.be/([^?&]+)"""),
            Regex("""/shorts/([^?&/]+)"""),
            Regex("""/embed/([^?&/]+)"""),
        )
        for (pattern in patterns) {
            val match = pattern.find(url)
            if (match != null) return match.groupValues[1]
        }
        return fallback?.takeIf { it.isNotBlank() } ?: "unknown"
    }

    private fun safeFilename(title: String): String {
        return title.replace(Regex("""[<>:"/\\|?*]"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .take(60)
            .ifBlank { "youtube-clip" }
    }

    private fun saveToDownloads(context: Context, source: File, filename: String): String {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, filename)
            put(MediaStore.Downloads.MIME_TYPE, "video/mp4")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }

        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Downloads folder access nahi mila")

        resolver.openOutputStream(uri)?.use { out ->
            source.inputStream().use { input -> input.copyTo(out) }
        } ?: throw IllegalStateException("File save nahi ho payi")

        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        source.delete()
        return filename
    }
}
