package com.ytcutter.app

import android.content.Context
import android.util.Log
import java.io.File

object VideoMerger {

    private const val TAG = "VideoMerger"
    private const val MIN_OUTPUT_BYTES = 1024L

    data class Segment(val start: Double, val end: Double) {
        val duration: Double get() = end - start
    }

    fun mergeWithTransitions(
        context: Context,
        clipFiles: List<File>,
        durations: List<Double>,
        quality: Int,
        transition: String,
        transitionSec: Double,
        outputFile: File,
    ) {
        require(clipFiles.size == durations.size && clipFiles.isNotEmpty())

        val videoQuality = VideoQuality.parse(quality)
        val useTransitions = transition.isNotBlank() && transition != "none" && transition != "direct"
        FfmpegHelper.init(context)

        if (clipFiles.size == 1) {
            copySingle(clipFiles[0], outputFile)
            return
        }

        val workDir = File(outputFile.parentFile, "join_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            val normalized = normalizeAllForMerge(clipFiles, workDir)
            Log.i(TAG, "Normalized ${normalized.size} clips for merge at ${VideoQuality.label(videoQuality)}")

            if (mergeConcatCopy(normalized, outputFile)) {
                Log.i(TAG, "Merged via lossless concat")
                return
            }
            outputFile.delete()

            if (mergeConcatCopyWithAudioFix(normalized, outputFile, videoQuality)) {
                Log.i(TAG, "Merged via concat (video copy, audio remux)")
                return
            }
            outputFile.delete()

            if (!useTransitions) {
                throw IllegalStateException(
                    "Clips merge nahi ho payi — Direct Join me original quality ke liye sab clips same format me honi chahiye"
                )
            }

            val actualDurations = normalized.mapIndexed { index, file ->
                FfmpegHelper.probeDuration(file).takeIf { d -> d > 0 } ?: durations[index]
            }
            val minDuration = actualDurations.minOrNull() ?: durations.minOrNull() ?: 1.0
            val trans = transitionSec.coerceIn(0.3, minOf(1.0, minDuration * 0.4))
            val transName = mapTransition(transition)

            Log.i(TAG, "Trying xfade ($transName) — re-encode required for transitions")
            if (mergeXfade(normalized, actualDurations, transName, trans, outputFile, videoQuality)) {
                return
            }
            outputFile.delete()

            if (mergeConcatCopyWithAudioFix(normalized, outputFile, videoQuality)) {
                Log.i(TAG, "Merged via concat fallback (video copy)")
                return
            }

            throw IllegalStateException("Clips merge nahi ho payi — dobara try karo")
        } finally {
            workDir.deleteRecursively()
        }
    }

    private fun copySingle(input: File, output: File) {
        if (FfmpegHelper.remuxCopy(input, output)) return
        input.copyTo(output, overwrite = true)
        if (!isValidOutput(output)) {
            throw IllegalStateException("Clip save nahi ho payi")
        }
    }

    /** Same container format — concat copy ke liye */
    private fun normalizeAllForMerge(clips: List<File>, workDir: File): List<File> {
        return clips.mapIndexed { index, clip ->
            val out = File(workDir, "clip_$index.mp4")
            if (remuxForConcat(clip, out)) {
                clip.delete()
                out
            } else {
                Log.w(TAG, "Remux skip clip $index, using original")
                clip
            }
        }
    }

    private fun remuxForConcat(input: File, output: File): Boolean {
        output.delete()
        if (FfmpegHelper.remuxCopy(input, output)) return true

        return runFfmpeg(
            "-i", input.absolutePath,
            "-c:v", "copy",
            "-c:a", "copy",
            "-bsf:a", "aac_adtstoasc",
            "-movflags", "+faststart",
            "-y", output.absolutePath,
        ) && isValidOutput(output)
    }

    private fun mergeConcatCopyWithAudioFix(clips: List<File>, output: File, quality: Int): Boolean {
        val listFile = writeConcatList(clips, output.parentFile) ?: return false
        val aBitrate = VideoQuality.audioBitrate(quality)

        val strategies = listOf(
            arrayOf(
                "-f", "concat", "-safe", "0", "-i", listFile.absolutePath,
                "-c:v", "copy",
                "-c:a", "aac", "-b:a", aBitrate, "-ar", "44100", "-ac", "2",
                "-movflags", "+faststart",
            ),
        )

        var ok = false
        for (args in strategies) {
            output.delete()
            if (runFfmpeg(*args, "-y", output.absolutePath) && isValidOutput(output)) {
                ok = true
                break
            }
        }
        listFile.delete()
        return ok
    }

    /** Re-encode fallback — only used when transitions require it */
    private fun mergeConcatHighQuality(clips: List<File>, output: File, quality: Int): Boolean {
        val listFile = writeConcatList(clips, output.parentFile) ?: return false
        val preset = VideoQuality.encodePreset(quality)
        val crf = VideoQuality.crf(quality)
        val aBitrate = VideoQuality.audioBitrate(quality)

        val strategies = listOf(
            arrayOf(
                "-f", "concat", "-safe", "0", "-i", listFile.absolutePath,
                "-c:v", "copy", "-c:a", "copy",
                "-movflags", "+faststart",
            ),
            arrayOf(
                "-f", "concat", "-safe", "0", "-i", listFile.absolutePath,
                "-c:v", "libx264", "-preset", preset, "-crf", crf,
                "-c:a", "aac", "-b:a", aBitrate,
                "-movflags", "+faststart",
            ),
        )

        var ok = false
        for (args in strategies) {
            output.delete()
            if (runFfmpeg(*args, "-y", output.absolutePath) && isValidOutput(output)) {
                ok = true
                break
            }
        }
        listFile.delete()
        return ok
    }

    private fun mergeXfade(
        clips: List<File>,
        durations: List<Double>,
        transition: String,
        transSec: Double,
        output: File,
        quality: Int,
    ): Boolean {
        val preset = VideoQuality.encodePreset(quality)
        val crf = VideoQuality.crf(quality)
        val aBitrate = VideoQuality.audioBitrate(quality)
        val scale = VideoQuality.scaleFilter(quality)
        val heights = clips.map { FfmpegHelper.probeVideoHeight(it) }.filter { it > 0 }
        val sameHeight = heights.isNotEmpty() && heights.distinct().size == 1

        val inputs = clips.flatMap { listOf("-i", it.absolutePath) }
        val filter = buildString {
            for (i in clips.indices) {
                if (sameHeight) {
                    append("[${i}:v]setpts=PTS-STARTPTS[v$i];")
                } else {
                    append("[${i}:v]${scale},setpts=PTS-STARTPTS[v$i];")
                }
                append("[${i}:a]aresample=44100,aformat=channel_layouts=stereo:sample_rates=44100[a$i];")
            }
            append(buildXfadeFilter(clips.size, durations, transition, transSec, "v", "a"))
        }

        return runFfmpeg(
            *inputs.toTypedArray(),
            "-filter_complex", filter,
            "-map", "[vout]",
            "-map", "[aout]",
            "-c:v", "libx264", "-preset", preset, "-crf", crf,
            "-c:a", "aac", "-b:a", aBitrate,
            "-movflags", "+faststart",
            "-y", output.absolutePath,
        ) && isValidOutput(output)
    }

    private fun mergeConcatCopy(clips: List<File>, output: File): Boolean {
        val listFile = writeConcatList(clips, output.parentFile) ?: return false

        val strategies = listOf(
            arrayOf("-f", "concat", "-safe", "0", "-i", listFile.absolutePath, "-c", "copy", "-movflags", "+faststart"),
            arrayOf("-f", "concat", "-safe", "0", "-i", listFile.absolutePath, "-c", "copy", "-avoid_negative_ts", "make_zero", "-movflags", "+faststart"),
            arrayOf("-f", "concat", "-safe", "0", "-i", listFile.absolutePath, "-c:v", "copy", "-c:a", "copy", "-bsf:a", "aac_adtstoasc", "-movflags", "+faststart"),
        )

        var ok = false
        for (args in strategies) {
            output.delete()
            if (runFfmpeg(*args, "-y", output.absolutePath) && isValidOutput(output)) {
                ok = true
                break
            }
        }
        listFile.delete()
        return ok
    }

    private fun writeConcatList(clips: List<File>, dir: File?): File? {
        if (dir == null) return null
        val listFile = File(dir, "concat_${System.currentTimeMillis()}.txt")
        listFile.writeText(
            clips.joinToString("\n") { "file '${it.absolutePath.replace("'", "'\\''")}'" }
        )
        return listFile
    }

    private fun isValidOutput(file: File): Boolean =
        file.exists() && file.length() >= MIN_OUTPUT_BYTES

    private fun runFfmpeg(vararg args: String): Boolean = FfmpegHelper.run(*args).first

    private fun buildXfadeFilter(
        count: Int,
        durations: List<Double>,
        transition: String,
        transSec: Double,
        videoPrefix: String = "v",
        audioPrefix: String = "a",
    ): String {
        val parts = mutableListOf<String>()

        var videoLabel = "[$videoPrefix" + "0]"
        var audioLabel = "[$audioPrefix" + "0]"
        var offset = (durations[0] - transSec).coerceAtLeast(0.0)

        for (i in 1 until count) {
            val outV = if (i == count - 1) "[vout]" else "[vx$i]"
            val outA = if (i == count - 1) "[aout]" else "[ax$i]"

            parts.add(
                "$videoLabel[$videoPrefix$i]xfade=transition=$transition:duration=$transSec:offset=$offset$outV"
            )
            parts.add(
                "$audioLabel[$audioPrefix$i]acrossfade=d=$transSec:c1=tri:c2=tri$outA"
            )

            videoLabel = outV
            audioLabel = outA
            offset += durations[i] - transSec
        }

        return parts.joinToString(";")
    }

    private fun mapTransition(name: String): String = when (name) {
        "dissolve" -> "dissolve"
        "wipeleft" -> "wipeleft"
        "wiperight" -> "wiperight"
        "slideleft" -> "slideleft"
        "slideright" -> "slideright"
        "circleopen" -> "circleopen"
        "circleclose" -> "circleclose"
        "pixelize" -> "pixelize"
        "smoothleft" -> "smoothleft"
        "smoothright" -> "smoothright"
        else -> "fade"
    }
}
