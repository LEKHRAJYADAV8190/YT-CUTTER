package com.ytcutter.app

import android.app.Application
import android.util.Log
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException

class YTCutterApp : Application() {

    override fun onCreate() {
        super.onCreate()
        Thread {
            try {
                YoutubeDL.getInstance().init(applicationContext)
                FFmpeg.getInstance().init(applicationContext)
                FfmpegHelper.init(applicationContext)
                try {
                    YoutubeDL.getInstance().updateYoutubeDL(
                        applicationContext,
                        YoutubeDL.UpdateChannel.STABLE,
                    )
                    Log.i(TAG, "yt-dlp updated")
                } catch (e: Exception) {
                    Log.w(TAG, "yt-dlp update skipped: ${e.message}")
                }
                isReady = true
                Log.i(TAG, "YoutubeDL ready")
            } catch (e: YoutubeDLException) {
                initError = e.message ?: "Init fail"
                Log.e(TAG, "YoutubeDL init failed", e)
            }
        }.start()
    }

    companion object {
        private const val TAG = "YTCutterApp"

        @Volatile
        var isReady: Boolean = false

        @Volatile
        var initError: String? = null
    }
}
