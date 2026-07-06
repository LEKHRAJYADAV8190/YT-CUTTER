package com.ytcutter.app

object VideoQuality {

    fun parse(value: Int): Int = when (value) {
        360 -> 360
        420, 480 -> 480
        720 -> 720
        1020, 1080 -> 1080
        else -> 720
    }

    /** Best DASH video+audio up to target height, then progressive fallbacks. */
    fun ytdlpFormat(height: Int): String {
        val h = parse(height)
        return "bv*[height<=$h]+ba/b[height<=$h]/bv*+ba/b"
    }

    fun ytdlpFormatFallback(height: Int): String {
        val h = parse(height)
        return "best[height<=$h]/best"
    }

    /** res:H = best up to H px (descending = biggest first); br = highest bitrate. */
    fun ytdlpSort(height: Int): String {
        val h = parse(height)
        return "res:$h,br,fps"
    }

    /** web/web_safari expose full HD DASH formats; tv/ios are PO-token-free fallbacks. */
    fun ytdlpPlayerClient(): String =
        "youtube:player_client=web_safari,web,tv,ios"

    fun targetWidth(height: Int): Int = when (parse(height)) {
        360 -> 640
        480 -> 854
        720 -> 1280
        1080 -> 1920
        else -> 1280
    }

    fun targetHeight(height: Int): Int = parse(height)

    fun videoBitrate(height: Int): String = when (parse(height)) {
        360 -> "800k"
        480 -> "1500k"
        720 -> "3500k"
        1080 -> "10000k"
        else -> "3500k"
    }

    fun audioBitrate(height: Int): String = when (parse(height)) {
        360 -> "96k"
        480 -> "128k"
        720 -> "160k"
        1080 -> "192k"
        else -> "160k"
    }

    fun encodePreset(height: Int): String = if (parse(height) >= 1080) "fast" else "ultrafast"

    fun crf(height: Int): String = when (parse(height)) {
        360 -> "28"
        480 -> "26"
        720 -> "22"
        1080 -> "17"
        else -> "22"
    }

    fun bufSize(height: Int): String = when (parse(height)) {
        360 -> "1600k"
        480 -> "3000k"
        720 -> "7000k"
        1080 -> "20000k"
        else -> "7000k"
    }

    fun scaleFilter(height: Int): String {
        val w = targetWidth(height)
        val h = targetHeight(height)
        return "scale=$w:$h:force_original_aspect_ratio=decrease," +
            "pad=$w:$h:(ow-iw)/2:(oh-ih)/2,setsar=1"
    }

    /** Source already matches — skip re-encode to keep YouTube sharpness */
    fun heightMatchesSource(sourceHeight: Int, target: Int): Boolean {
        if (sourceHeight <= 0) return false
        val t = parse(target)
        return sourceHeight >= t - 50 && sourceHeight <= t + 120
    }

    fun label(height: Int): String = "${parse(height)}p"
}
