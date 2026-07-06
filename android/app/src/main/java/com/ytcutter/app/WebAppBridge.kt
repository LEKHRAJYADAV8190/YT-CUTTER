package com.ytcutter.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONObject

class WebAppBridge(
    private val context: Context,
    private val webView: WebView,
) {

    @JavascriptInterface
    fun isReady(): Boolean = YTCutterApp.isReady

    @JavascriptInterface
    fun getInitStatus(): String {
        return JSONObject().apply {
            put("ready", YTCutterApp.isReady)
            put("error", YTCutterApp.initError ?: "")
        }.toString()
    }

    @JavascriptInterface
    fun getVideoInfo(url: String) {
        Thread {
            try {
                waitUntilReady()
                val info = ClipDownloader.fetchInfo(url)
                dispatch("onNativeVideoInfo", JSONObject().apply {
                    put("success", true)
                    put("data", info)
                    put("message", "")
                })
            } catch (e: Exception) {
                dispatch("onNativeVideoInfo", JSONObject().apply {
                    put("success", false)
                    put("data", JSONObject())
                    put("message", friendlyError(e))
                })
            }
        }.start()
    }

    @JavascriptInterface
    fun downloadClip(payloadJson: String) {
        Thread {
            try {
                waitUntilReady()
                val payload = JSONObject(payloadJson)
                val url = payload.getString("url")
                val transition = payload.optString("transition", "none")
                val transitionSec = payload.optDouble("transition_duration", 0.6)
                val quality = parsePayloadQuality(payload)

                val segments = if (payload.has("segments")) {
                    ClipDownloader.parseSegments(payload.getJSONArray("segments"))
                } else {
                    listOf(
                        VideoMerger.Segment(
                            ClipDownloader.parseTimeToSeconds(payload.getString("start")),
                            ClipDownloader.parseTimeToSeconds(payload.getString("end")),
                        )
                    )
                }

                val filename = ClipDownloader.downloadClipsCombined(
                    context.applicationContext, url, segments, quality, transition, transitionSec
                ) { pct, msg ->
                    webView.post {
                        webView.evaluateJavascript(
                            "window.onNativeProgress && window.onNativeProgress($pct, ${JSONObject.quote(msg)});",
                            null,
                        )
                    }
                }

                val clipCount = segments.size
                val doneMsg = if (clipCount > 1) {
                    "$clipCount clips combine ho gayi! Downloads me dekho — $filename"
                } else {
                    "Download ho gaya! Downloads me dekho — $filename"
                }

                dispatch("onNativeDownloadDone", JSONObject().apply {
                    put("success", true)
                    put("message", doneMsg)
                })
            } catch (e: Throwable) {
                android.util.Log.e("WebAppBridge", "Download failed", e)
                dispatch("onNativeDownloadDone", JSONObject().apply {
                    put("success", false)
                    put("message", friendlyError(e as? Exception ?: Exception(e.message)))
                })
            }
        }.start()
    }

    @JavascriptInterface
    fun openYouTube(videoId: String) {
        val intent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.youtube.com/watch?v=$videoId"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    private fun parsePayloadQuality(payload: JSONObject): Int {
        if (!payload.has("quality")) return 720
        return when (val q = payload.get("quality")) {
            is Number -> ClipDownloader.parseQuality(q.toInt())
            is String -> ClipDownloader.parseQuality(q.replace("p", "", ignoreCase = true).trim().toIntOrNull() ?: 720)
            else -> 720
        }
    }

    private fun waitUntilReady() {
        var waited = 0
        while (!YTCutterApp.isReady && YTCutterApp.initError == null && waited < 120_000) {
            Thread.sleep(500)
            waited += 500
        }
        YTCutterApp.initError?.let { throw IllegalStateException(it) }
        if (!YTCutterApp.isReady) {
            throw IllegalStateException("App abhi load ho rahi hai, thoda wait karo")
        }
    }

    private fun friendlyError(e: Exception): String {
        val msg = e.message.orEmpty()
        return when {
            msg.contains("HTTP Error", true) -> "Download fail — thodi der baad dobara try karo"
            msg.contains("Private video", true) -> "Ye video private hai"
            msg.contains("Sign in", true) -> "Ye video login maangti hai, public video try karo"
            msg.contains("Unsupported URL", true) -> "Sirf YouTube link paste karo"
            msg.length > 120 -> msg.take(120) + "..."
            msg.isNotBlank() -> msg
            else -> "Kuch galat ho gaya, dobara try karo"
        }
    }

    private fun dispatch(callback: String, payload: JSONObject) {
        webView.post {
            webView.evaluateJavascript(
                "window.$callback && window.$callback($payload);",
                null,
            )
        }
    }
}
