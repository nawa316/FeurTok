package com.feurtok.app.web

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebView

/**
 * Custom WebView that:
 *  - Optionally keeps media playback alive when the window goes to the background.
 *  - Locks horizontal scroll strictly to x = 0 so wide desktop TikTok elements cannot pan
 *    the page left/right, while ALWAYS passing vertical scroll (y / deltaY / scrollRangeY)
 *    through unmodified so FYP grid and Watch View scrolling never freezes.
 */
class FeurWebView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : WebView(context, attrs) {

    @Volatile
    var backgroundPlaybackEnabled: Boolean = true

    @Volatile
    var lockHorizontalScroll: Boolean = true

    init {
        isVerticalScrollBarEnabled = true
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        if (backgroundPlaybackEnabled && visibility != View.VISIBLE) {
            super.onWindowVisibilityChanged(View.VISIBLE)
        } else {
            super.onWindowVisibilityChanged(visibility)
        }
    }

    override fun scrollTo(x: Int, y: Int) {
        if (lockHorizontalScroll && x != 0) {
            super.scrollTo(0, y)
        } else {
            super.scrollTo(x, y)
        }
    }

    override fun scrollBy(x: Int, y: Int) {
        if (lockHorizontalScroll && x != 0) {
            super.scrollBy(0, y)
        } else {
            super.scrollBy(x, y)
        }
    }

    override fun overScrollBy(
        deltaX: Int,
        deltaY: Int,
        scrollX: Int,
        scrollY: Int,
        scrollRangeX: Int,
        scrollRangeY: Int,
        maxOverScrollX: Int,
        maxOverScrollY: Int,
        isTouchEvent: Boolean,
    ): Boolean {
        return if (lockHorizontalScroll) {
            super.overScrollBy(
                0,
                deltaY,
                0,
                scrollY,
                0,
                scrollRangeY,
                0,
                maxOverScrollY,
                isTouchEvent,
            )
        } else {
            super.overScrollBy(
                deltaX,
                deltaY,
                scrollX,
                scrollY,
                scrollRangeX,
                scrollRangeY,
                maxOverScrollX,
                maxOverScrollY,
                isTouchEvent,
            )
        }
    }
}

class FeurTokJsBridge(
    private val onUrlChangedCallback: (String) -> Unit,
    private val onSurfaceBlockedCallback: (String) -> Unit,
    private val onWatchModeChangedCallback: (Boolean) -> Unit,
    private val onUserProfileDetectedCallback: (String) -> Unit,
    private val onPageBatchSizeChangedCallback: (Int) -> Unit,
    private val onVerificationCompletedCallback: () -> Unit = {},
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

    @JavascriptInterface
    fun onPageBatchSizeChanged(size: Int) {
        mainHandler.post { onPageBatchSizeChangedCallback(size) }
    }

    /**
     * Called from the injected script once TikTok's verification/captcha challenge
     * has been solved, so the host can persist cookies and reload the profile tab once.
     */
    @JavascriptInterface
    fun onVerificationCompleted() {
        mainHandler.post { onVerificationCompletedCallback() }
    }
}
