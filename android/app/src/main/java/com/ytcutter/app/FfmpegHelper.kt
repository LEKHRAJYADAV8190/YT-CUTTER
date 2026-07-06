package com.ytcutter.app

import android.content.Context
import android.os.Build
import android.util.Log
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import java.io.File
import java.io.IOException

object FfmpegHelper {

    private const val TAG = "FfmpegHelper"

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var cachedPath: String? = null

    @Volatile
    var lastLog: String = ""

    fun init(context: Context) {
        appContext = context.applicationContext
        ensureExtracted(context.applicationContext)
        cachedPath = locateFfmpeg(context.applicationContext)
        Log.i(TAG, "ffmpeg path=${cachedPath ?: "NOT FOUND"}")

        var ok = false
        for (command in buildCommandCandidates(context.applicationContext, "-version")) {
            val (success, out) = exec(command, buildEnv(context.applicationContext), workDir(context.applicationContext))
            if (success) {
                Log.i(TAG, "ffmpeg ok via ${command.first()}: ${out.lineSequence().firstOrNull() ?: ""}")
                ok = true
                break
            }
        }
        if (!ok) {
            Log.e(TAG, "ffmpeg version check failed: $lastLog")
        }
    }

    fun packagesDir(context: Context): File {
        return File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg")
    }

    fun run(vararg args: String): Pair<Boolean, String> {
        val context = appContext ?: throw IllegalStateException("ffmpeg init nahi hua")
        ensureExtracted(context)

        val env = buildEnv(context)
        val workDir = workDir(context)

        for (command in buildCommandCandidates(context, *args)) {
            try {
                val (success, output) = exec(command, env, workDir)
                if (success) return true to output
            } catch (e: IOException) {
                Log.w(TAG, "exec failed for ${command.firstOrNull()}: ${e.message}")
            }
        }

        return try {
            val ffmpegPath = cachedPath ?: locateFfmpeg(context)
                ?: throw IllegalStateException("ffmpeg nahi mila — app restart karo")
            val shellCmd = buildShellCommand(ffmpegPath, args, env)
            exec(listOf("/system/bin/sh", "-c", shellCmd), env, workDir)
        } catch (e: Exception) {
            Log.e(TAG, "shell ffmpeg failed", e)
            false to (e.message ?: "ffmpeg error")
        }
    }

    fun probeVideoHeight(file: File): Int {
        val context = appContext ?: return 0
        val ffprobe = File(context.applicationInfo.nativeLibraryDir, "libffprobe.so")
        if (ffprobe.exists()) {
            for (command in buildBinaryCandidates(context, ffprobe.absolutePath,
                    "-v", "error",
                    "-select_streams", "v:0",
                    "-show_entries", "stream=height",
                    "-of", "default=noprint_wrappers=1:nokey=1",
                    file.absolutePath)) {
                val (ok, output) = try {
                    exec(command, buildEnv(context), workDir(context))
                } catch (_: Exception) {
                    continue
                }
                if (ok) {
                    output.trim().toIntOrNull()?.takeIf { it > 0 }?.let { return it }
                }
            }
        }

        val (_, output) = run("-i", file.absolutePath)
        val match = Regex("""\b(\d{3,4})x(\d{3,4})\b""").find(output) ?: return 0
        return match.groupValues[2].toIntOrNull() ?: 0
    }

    /**
     * @param downscaleOnly true = only shrink, never upscale (keeps source sharpness)
     * @param useScale false = no scale filter (re-encode at same resolution with better settings)
     */
    fun encodeToQuality(
        input: File,
        output: File,
        quality: Int,
        downscaleOnly: Boolean = false,
        useScale: Boolean = true,
    ): Boolean {
        if (!input.exists() || input.length() < 1024) return false
        output.parentFile?.mkdirs()
        output.delete()

        val target = VideoQuality.parse(quality)
        val srcHeight = probeVideoHeight(input)

        val needsScale = useScale && srcHeight > 0 && (
            (downscaleOnly && srcHeight > target + 40) ||
            (!downscaleOnly && !VideoQuality.heightMatchesSource(srcHeight, target))
        )

        val args = mutableListOf("-i", input.absolutePath)
        if (needsScale) {
            args.addAll(listOf("-vf", VideoQuality.scaleFilter(quality)))
        }

        val preset = VideoQuality.encodePreset(quality)
        val aBitrate = VideoQuality.audioBitrate(quality)

        if (target >= 1080) {
            args.addAll(listOf(
                "-c:v", "libx264", "-preset", preset, "-crf", VideoQuality.crf(quality),
                "-profile:v", "high", "-level", "4.1",
                "-maxrate", VideoQuality.videoBitrate(quality),
                "-bufsize", VideoQuality.bufSize(quality),
            ))
        } else if (target >= 720) {
            args.addAll(listOf(
                "-c:v", "libx264", "-preset", preset, "-crf", VideoQuality.crf(quality),
            ))
        } else {
            val vBitrate = VideoQuality.videoBitrate(quality)
            args.addAll(listOf(
                "-c:v", "libx264", "-preset", preset,
                "-b:v", vBitrate, "-maxrate", vBitrate, "-bufsize", VideoQuality.bufSize(quality),
            ))
        }

        args.addAll(listOf(
            "-c:a", "aac", "-b:a", aBitrate, "-ar", "44100", "-ac", "2",
            "-movflags", "+faststart",
            "-y", output.absolutePath,
        ))

        val (ok, _) = run(*args.toTypedArray())
        val success = ok && output.exists() && output.length() > 1024
        if (success) {
            Log.i(TAG, "Encoded ${VideoQuality.label(quality)} (${if (needsScale) "scaled" else "same-res"}): ${input.length()}B -> ${output.length()}B")
        }
        return success
    }

    fun remuxCopy(input: File, output: File): Boolean {
        if (!input.exists() || input.length() < 1024) return false
        output.parentFile?.mkdirs()
        output.delete()
        val (ok, _) = run(
            "-i", input.absolutePath,
            "-c", "copy",
            "-movflags", "+faststart",
            "-y", output.absolutePath,
        )
        return ok && output.exists() && output.length() > 1024
    }

    fun remuxViaYtdlp(input: File, output: File): Boolean {
        if (!input.exists() || input.length() < 1024) return false
        output.parentFile?.mkdirs()
        output.delete()

        return try {
            ensureExtracted(appContext ?: return false)
            val request = com.yausername.youtubedl_android.YoutubeDLRequest("file://${input.absolutePath}")
            request.addOption("-o", output.absolutePath)
            request.addOption("--merge-output-format", "mp4")
            request.addOption("--no-playlist")
            request.addOption("-f", "b")
            request.addOption("--no-warnings")

            val response = YoutubeDL.getInstance().execute(request, "remux_${input.nameWithoutExtension}")
            val ok = response.exitCode == 0 && output.exists() && output.length() > 1024
            if (!ok) {
                lastLog = response.err.ifBlank { response.out }.takeLast(1200)
                Log.e(TAG, "yt-dlp remux failed: $lastLog")
            }
            ok
        } catch (e: Exception) {
            Log.e(TAG, "yt-dlp remux exception", e)
            lastLog = e.message ?: "remux error"
            false
        }
    }

    fun probeDuration(file: File): Double {
        val context = appContext ?: return 0.0
        val ffprobe = File(context.applicationInfo.nativeLibraryDir, "libffprobe.so")
        if (ffprobe.exists()) {
            for (command in buildBinaryCandidates(context, ffprobe.absolutePath,
                    "-v", "error",
                    "-show_entries", "format=duration",
                    "-of", "default=noprint_wrappers=1:nokey=1",
                    file.absolutePath)) {
                val (ok, output) = try {
                    exec(command, buildEnv(context), workDir(context))
                } catch (_: Exception) {
                    continue
                }
                if (ok) {
                    output.trim().toDoubleOrNull()?.takeIf { it > 0 }?.let { return it }
                }
            }
        }

        val (_, output) = run("-i", file.absolutePath)
        val match = Regex("""Duration:\s(\d+):(\d+):(\d+(?:\.\d+)?)""").find(output) ?: return 0.0
        val (h, m, s) = match.destructured
        return h.toDouble() * 3600 + m.toDouble() * 60 + s.toDouble()
    }

    private fun exec(command: List<String>, env: Map<String, String>, workDir: File): Pair<Boolean, String> {
        val process = ProcessBuilder(command)
            .redirectErrorStream(true)
            .directory(workDir)
            .apply { environment().putAll(env) }
            .start()

        val output = process.inputStream.bufferedReader().readText()
        val exitCode = process.waitFor()
        lastLog = output.takeLast(1200)
        if (exitCode != 0) {
            Log.e(TAG, "cmd exit $exitCode (${command.take(2).joinToString()}): $lastLog")
        }
        return (exitCode == 0) to output
    }

    private fun buildCommandCandidates(context: Context, vararg args: String): List<List<String>> {
        val ffmpeg = cachedPath ?: locateFfmpeg(context) ?: return emptyList()
        return buildBinaryCandidates(context, ffmpeg, *args)
    }

    private fun buildBinaryCandidates(context: Context, binary: String, vararg args: String): List<List<String>> {
        val argList = args.toList()
        val candidates = mutableListOf<List<String>>()
        candidates.add(listOf(binary) + argList)

        val linkers = mutableListOf("/system/bin/linker64", "/system/bin/linker")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            linkers.add(0, "/apex/com.android.runtime/bin/linker64")
        }
        for (linker in linkers) {
            if (File(linker).exists()) {
                candidates.add(listOf(linker, binary) + argList)
            }
        }
        return candidates
    }

    private fun buildEnv(context: Context): Map<String, String> {
        val baseDir = File(context.noBackupFilesDir, "youtubedl-android")
        val packagesDir = File(baseDir, "packages")
        val pythonDir = File(packagesDir, "python")
        val ffmpegDir = File(packagesDir, "ffmpeg")
        val aria2cDir = File(packagesDir, "aria2c")
        val nativeLibDir = context.applicationInfo.nativeLibraryDir

        val ldParts = mutableListOf<String>()
        File(pythonDir, "usr/lib").takeIf { it.exists() }?.let { ldParts.add(it.absolutePath) }
        File(ffmpegDir, "usr/lib").takeIf { it.exists() }?.let { ldParts.add(it.absolutePath) }
        File(aria2cDir, "usr/lib").takeIf { it.exists() }?.let { ldParts.add(it.absolutePath) }
        ldParts.add(nativeLibDir)

        val path = buildString {
            append(System.getenv("PATH") ?: "/system/bin:/vendor/bin")
            append(":")
            append(nativeLibDir)
        }

        val env = mutableMapOf(
            "LD_LIBRARY_PATH" to ldParts.joinToString(":"),
            "PATH" to path,
            "TMPDIR" to context.cacheDir.absolutePath,
            "HOME" to context.filesDir.absolutePath,
        )

        val cert = File(pythonDir, "usr/etc/tls/cert.pem")
        if (cert.exists()) env["SSL_CERT_FILE"] = cert.absolutePath
        val pythonHome = File(pythonDir, "usr")
        if (pythonHome.exists()) env["PYTHONHOME"] = pythonHome.absolutePath

        return env
    }

    private fun workDir(context: Context): File {
        return packagesDir(context).takeIf { it.exists() } ?: context.cacheDir
    }

    private fun buildShellCommand(ffmpegPath: String, args: Array<out String>, env: Map<String, String>): String {
        val exports = env.entries.joinToString(" ") { (k, v) ->
            "export $k=${shellQuote(v)};"
        }
        val argStr = args.joinToString(" ") { shellQuote(it) }
        return "$exports ${shellQuote(ffmpegPath)} $argStr"
    }

    private fun shellQuote(value: String): String =
        "'" + value.replace("'", "'\\''") + "'"

    private fun ensureExtracted(context: Context) {
        try {
            YoutubeDL.getInstance().init(context.applicationContext)
            FFmpeg.getInstance().init(context.applicationContext)
        } catch (e: Exception) {
            Log.e(TAG, "extract failed", e)
            throw IllegalStateException("ffmpeg setup fail — app restart karo")
        }

        val libDir = File(packagesDir(context), "usr/lib")
        if (!libDir.exists()) {
            throw IllegalStateException("ffmpeg libraries extract nahi hui — app restart karo")
        }
    }

    private fun locateFfmpeg(context: Context): String? {
        val nativeLib = File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so")
        if (nativeLib.exists() && nativeLib.length() > 0) {
            nativeLib.setExecutable(true, false)
            return nativeLib.absolutePath
        }
        return null
    }
}
