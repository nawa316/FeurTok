package com.feurtok.app.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * JVM guard tests for v0.1.8 field regressions:
 *  - version parity between app/build.gradle.kts and the GitHub Release tag,
 *  - scroll isolation markers in the injected script builder,
 *  - verification bridge contract (single, bounded reload).
 *
 * All assertions are pure file/string checks so they stay deterministic and
 * independent of the Android framework.
 */
class V017ScrollIsolationAndVersionParityTest {

    private fun source(relative: String): File {
        val candidates = listOf(
            File(relative),
            File("app/$relative"),
            File("../app/$relative"),
            File("../$relative"),
        )
        return candidates.firstOrNull { it.exists() } ?: File(relative)
    }

    private fun readSource(relative: String): String {
        val file = source(relative)
        assertTrue("Expected source file to exist: ${file.absolutePath}", file.exists())
        return file.readText()
    }

    @Test
    fun gradleDefaultsMatchReleaseVersion() {
        val gradle = readSource("build.gradle.kts")
        assertTrue("versionCode default must be 9", gradle.contains("versionCode = 9"))
        assertTrue("versionName default must be 0.1.8", gradle.contains("versionName = \"0.1.8\""))
        assertTrue(
            "Gradle property override for versionCode must exist",
            gradle.contains("feurtok.versionCode"),
        )
        assertTrue(
            "Gradle property override for versionName must exist",
            gradle.contains("feurtok.versionName"),
        )
        assertFalse("Stale 0.1.5 version must not remain", gradle.contains("0.1.5"))
    }

    @Test
    fun injectionScriptIsNonEmptyAndCarriesBackgroundPlaybackFlag() {
        val script = TikTokScriptBuilder.buildInjectionScript(
            effectiveBlocked = emptySet(),
            feedLayout = FeedLayout.GRID_2COL,
            pageBatchSize = 12,
            videoLinkBehavior = VideoLinkBehavior.WATCH_VIEW,
            forcePureDark = true,
            backgroundPlayback = false,
        )
        assertTrue("Injected script must not be empty", script.isNotEmpty())
        assertTrue(
            "Shell-open class must be toggled by the injected script",
            script.contains("feurtok-shell-open"),
        )
        assertTrue(
            "Verification completion must notify the native bridge",
            script.contains("notifyBridgeVerificationCompleted"),
        )
        assertTrue(
            "Verification state must be tracked to notify only once per transition",
            script.contains("wasVerifyPresent"),
        )
        assertTrue(
            "Overflow must be released when leaving Watch view / grid",
            script.contains("removeProperty('overflow')"),
        )
    }

    @Test
    fun documentStartHookScriptIsStable() {
        val hook = TikTokScriptBuilder.buildDocumentStartHookScript()
        assertTrue("Document-start hook must not be empty", hook.isNotEmpty())
        assertTrue("Must install scroll isolation", hook.contains("installScrollIsolation"))
        assertTrue("Must exclude #captcha_container", hook.contains("#captcha_container"))
        assertTrue("Must exclude [data-testid=\"verify\"]", hook.contains("[data-testid=\"verify\"]"))
        assertTrue("Must mark verify modals as isolated-module", hook.contains("isolated-module"))
        assertTrue("Must skip captcha/verify iframes", hook.contains("window.self !== window.top"))
    }

    @Test
    fun watchViewCloseAndResetRestoreScrollability() {
        val script = TikTokScriptBuilder.buildInjectionScript(
            effectiveBlocked = Surface.defaultBlockedSet(),
            feedLayout = FeedLayout.GRID_2COL,
            pageBatchSize = 8,
            videoLinkBehavior = VideoLinkBehavior.WATCH_VIEW,
            forcePureDark = true,
            backgroundPlayback = false,
        )
        assertTrue("Must define ensureShellScrollable", script.contains("function ensureShellScrollable(shell)"))
        assertTrue("Must define closeWatchView", script.contains("function closeWatchView()"))
        assertTrue("Must expose __feurtokResetScrollIsolation", script.contains("window.__feurtokResetScrollIsolation"))
        assertTrue("CSS must exempt .isolated-module", script.contains(":not(.isolated-module)"))
    }

    @Test
    fun nativeVerificationCallbackIsBoundedAndFlushesCookies() {
        val activity = readSource("src/main/java/com/feurtok/app/MainActivity.kt")
        val bridge = readSource("src/main/java/com/feurtok/app/web/FeurWebView.kt")

        assertTrue(
            "FeurWebView must expose onVerificationCompleted bridge hook",
            bridge.contains("onVerificationCompleted"),
        )
        assertTrue(
            "FeurWebView must annotate bridge methods with @JavascriptInterface",
            bridge.contains("JavascriptInterface"),
        )

        val marker = "onVerificationCompletedCallback"
        val idx = activity.indexOf(marker)
        assertTrue("MainActivity must wire onVerificationCompletedCallback", idx >= 0)
        val block = activity.substring(idx, minOf(activity.length, idx + 1600))
        assertTrue("Callback must flush WebView cookies", block.contains("flushWebViewCookies()"))
        assertTrue(
            "Callback must be bounded by a cooldown timestamp",
            block.contains("lastVerificationCompletedAtMs"),
        )
        assertTrue(
            "Callback must skip reload when already on the profile URL",
            block.contains("isAlreadyOnProfileUrl"),
        )
        assertNotNull(
            Regex("""VERIFICATION_RELOAD_COOLDOWN_MS\s*=\s*[\d_]+L""").find(activity)?.value,
        )
        assertTrue(
            "MainActivity.onPageFinished must invoke resetScrollIsolation()",
            activity.contains("resetScrollIsolation()"),
        )
    }

    @Test
    fun profileTabClearsOverlaysBeforeNavigating() {
        val activity = readSource("src/main/java/com/feurtok/app/MainActivity.kt")
        val idx = activity.indexOf("private fun openProfileTab()")
        assertTrue("openProfileTab() must exist", idx >= 0)
        val block = activity.substring(idx, minOf(activity.length, idx + 1800))
        assertTrue("openProfileTab() must clear overlays", block.contains("hideAllOverlays()"))
    }
}
