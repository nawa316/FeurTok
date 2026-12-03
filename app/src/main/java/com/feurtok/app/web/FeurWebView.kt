package com.feurtok.app.web

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebView

/**
 * Custom WebView that optionally keeps media playback alive when the window
 * goes to the background or the screen turns off.
 */
class FeurWebView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : WebView(context, attrs) {

    @Volatile
    var backgroundPlaybackEnabled: Boolean = true

    override fun onWindowVisibilityChanged(visibility: Int) {
        if (backgroundPlaybackEnabled && visibility != View.VISIBLE) {
            super.onWindowVisibilityChanged(View.VISIBLE)
        } else {
            super.onWindowVisibilityChanged(visibility)
        }
    }
}

class FeurTokJsBridge(
    private val onUrlChangedCallback: (String) -> Unit,
    private val onSurfaceBlockedCallback: (String) -> Unit,
    private val onWatchModeChangedCallback: (Boolean) -> Unit,
    private val onUserProfileDetectedCallback: (String) -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun onUrlChanged(url: String?) {
        if (url.isNullOrBlank()) return
        mainHandler.post { onUrlChangedCallback(url) }
    }

    @JavascriptInterface
    fun onSurfaceBlocked(surfaceKey: String?) {
        if (surfaceKey.isNullOrBlank()) return
        mainHandler.post { onSurfaceBlockedCallback(surfaceKey) }
    }

    @JavascriptInterface
    fun onWatchModeChanged(open: Boolean) {
        mainHandler.post { onWatchModeChangedCallback(open) }
    }

    @JavascriptInterface
    fun onUserProfileDetected(uniqueId: String?) {
        val cleaned = uniqueId?.trim()?.removePrefix("@").orEmpty()
        if (cleaned.isEmpty()) return
        mainHandler.post { onUserProfileDetectedCallback(cleaned) }
    }
}
