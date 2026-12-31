package com.feurtok.app.core

import com.feurtok.app.update.UpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestFilterAndScriptTest {

    @Test
    fun blocksAdsAndTelemetryWithoutBreakingVideoOrAuth() {
        val blocked = Surface.defaultBlockedSet()

        assertTrue(RequestFilter.shouldBlockSubresource("https://ads.tiktok.com/api/ad/fetch", blocked, true))
        assertTrue(RequestFilter.shouldBlockSubresource("https://mon-va.tiktokv.com/monitor_web/collect", blocked, true))
        assertTrue(RequestFilter.shouldBlockSubresource("https://www.tiktok.com/webcast/room/info", blocked, true))

        // Authentication and media delivery must never be blocked.
        assertFalse(RequestFilter.shouldBlockSubresource("https://accounts.google.com/ServiceLogin", blocked, true))
        assertFalse(RequestFilter.shouldBlockSubresource("https://passport.tiktok.com/passport/web/login/", blocked, true))
        assertFalse(RequestFilter.shouldBlockSubresource("https://v16-webapp-prime.tiktok.com/video/tos/useast2a/123.mp4", blocked, true))
        assertFalse(RequestFilter.shouldBlockSubresource("https://p16-sign-va.tiktokcdn.com/obj/thumb.jpeg", blocked, true))
    }

    @Test
    fun allowsYouTubeStyleFypByDefaultAndBlocksLiveAndShop() {
        val blocked = Surface.defaultBlockedSet()

        val fypDecision = RequestFilter.evaluateNavigation(
            rawUrl = "https://www.tiktok.com/foryou",
            effectiveBlocked = blocked,
            landingTab = NavTab.FYP,
        )
        assertEquals(NavigationDecision.Allow, fypDecision)

        val liveDecision = RequestFilter.evaluateNavigation(
            rawUrl = "https://www.tiktok.com/live",
            effectiveBlocked = blocked,
            landingTab = NavTab.FYP,
        )
        assertTrue(liveDecision is NavigationDecision.BlockedPage)

        val shopDecision = RequestFilter.evaluateNavigation(
            rawUrl = "https://www.tiktok.com/shop",
            effectiveBlocked = blocked,
            landingTab = NavTab.FYP,
        )
        assertTrue(shopDecision is NavigationDecision.BlockedPage)

        val legacyMobile = RequestFilter.evaluateNavigation(
            rawUrl = "https://m.tiktok.com/v/7312345678901234567.html",
            effectiveBlocked = blocked,
            landingTab = NavTab.FYP,
        )
        assertEquals(
            NavigationDecision.Redirect("https://www.tiktok.com/@_/video/7312345678901234567"),
            legacyMobile,
        )

        val strictFypBlocked = RequestFilter.evaluateNavigation(
            rawUrl = "https://www.tiktok.com/foryou",
            effectiveBlocked = blocked + Surface.FYP_FEED,
            landingTab = NavTab.FOLLOWING,
        )
        assertEquals(NavigationDecision.Redirect(NavTab.FOLLOWING.url), strictFypBlocked)
    }

    @Test
    fun scriptBuilderIncludesYouTubeGridPaginationWatchViewAndMonochromePages() {
        val earlyHook = TikTokScriptBuilder.buildDocumentStartHookScript()
        assertTrue(earlyHook.contains("__feurtokEarlyHookInstalled"))
        assertTrue(earlyHook.contains("__feurtokEarlyBuffer"))
        assertTrue(earlyHook.contains("tiktok_webapp_theme"))
        assertTrue(earlyHook.contains("width=device-width"))
        assertTrue(earlyHook.contains("overflow-x:hidden"))

        val css = TikTokScriptBuilder.buildCss(Surface.defaultBlockedSet(), forcePureDark = true)
        assertTrue(css.contains("#feurtok-yt-shell"))
        assertTrue(css.contains("#feurtok-watch-shell"))
        assertTrue(css.contains("html.feurtok-shell-open"))
        assertTrue(css.contains("overflow-x: hidden !important;"))
        assertTrue(css.contains("#000000"))
        assertTrue(css.contains("html.feurtok-search-page"))
        assertTrue(css.contains("html.feurtok-profile-page"))
        assertTrue(css.contains("html.feurtok-login-page"))
        assertTrue(css.contains("--tux-colorBGPrimary: #000000"))
        assertTrue(css.contains("a[href^=\"/live\"]"))
        assertFalse(css.contains("[data-e2e=\"comment-list\"]"))

        val cssWithCommentsAndCounts = TikTokScriptBuilder.buildCss(
            setOf(Surface.COMMENTS, Surface.VANITY_COUNTS),
            forcePureDark = false,
        )
        assertTrue(cssWithCommentsAndCounts.contains("[data-e2e=\"comment-list\"]"))
        assertTrue(cssWithCommentsAndCounts.contains("[data-e2e=\"like-count\"]"))

        val script = TikTokScriptBuilder.buildInjectionScript(
            effectiveBlocked = Surface.defaultBlockedSet(),
            feedLayout = FeedLayout.GRID_2COL,
            pageBatchSize = 12,
            videoLinkBehavior = VideoLinkBehavior.WATCH_VIEW,
            forcePureDark = true,
            backgroundPlayback = true,
        )
        assertTrue(script.contains("Muat Berikutnya"))
        assertTrue(script.contains("Rekomendasi Selanjutnya"))
        assertTrue(script.contains("__feurtokShouldGateUrl"))
        assertTrue(script.contains("extractVideoObjects"))
        assertTrue(script.contains("extractFromReactFiber"))
        assertTrue(script.contains("enforceProfileMobileWidth"))
        assertTrue(script.contains("PAGE_SIZE_PRESETS = [4, 8, 12, 16, 20]"))
        assertTrue(script.contains("hideOpenAppPrompts"))
        assertTrue(script.contains("pageBatchSize: 12"))
    }

    @Test
    fun profileSidebarRemovalCoversHashedContainersAndComputedStyles() {
        val css = TikTokScriptBuilder.buildCss(Surface.defaultBlockedSet(), forcePureDark = true)
        assertTrue(css.contains("[data-e2e=\"nav-sidebar\"]"))
        assertTrue(css.contains("[data-e2e=\"side-nav\"]"))
        assertTrue(css.contains("[class*=\"SideNav\"]"))
        assertTrue(css.contains("[class*=\"Sider\"]"))
        assertTrue(css.contains("[class*=\"LeftBar\"]"))
        assertTrue(css.contains("html.feurtok-profile-page aside:not(.ft-watch-aside)"))
        assertTrue(css.contains("html.feurtok-profile-page nav:not([role=\"tablist\"])"))
        assertTrue(css.contains("grid-template-columns: repeat(3, minmax(0, 1fr)) !important;"))

        val script = TikTokScriptBuilder.buildInjectionScript(
            effectiveBlocked = Surface.defaultBlockedSet(),
            feedLayout = FeedLayout.GRID_2COL,
            pageBatchSize = 8,
            videoLinkBehavior = VideoLinkBehavior.WATCH_VIEW,
            forcePureDark = true,
            backgroundPlayback = false,
        )
        assertTrue(script.contains("window.getComputedStyle"))
        assertTrue(script.contains("[data-e2e=\"nav-foryou\"]"))
        assertTrue(script.contains("containsProfileContent"))
        assertTrue(script.contains("hideLeftSidebarElement"))
        assertTrue(script.contains("grid-template-columns"))
        assertTrue(script.contains("margin-left"))
        assertTrue(script.contains("padding-left"))
    }

    @Test
    fun fypScrollLockFixIncludesSignatureDiffingScrollRestoreAndDecoderCleanup() {
        val css = TikTokScriptBuilder.buildCss(Surface.defaultBlockedSet(), forcePureDark = true)
        assertTrue(css.contains("touch-action: pan-y !important;"))
        assertTrue(css.contains("overscroll-behavior-y: contain !important;"))
        assertTrue(css.contains("height: 100% !important;"))

        val script = TikTokScriptBuilder.buildInjectionScript(
            effectiveBlocked = Surface.defaultBlockedSet(),
            feedLayout = FeedLayout.GRID_2COL,
            pageBatchSize = 8,
            videoLinkBehavior = VideoLinkBehavior.WATCH_VIEW,
            forcePureDark = true,
            backgroundPlayback = false,
        )
        assertTrue(script.contains("lastShellSignature"))
        assertTrue(script.contains("lastWatchSignature"))
        assertTrue(script.contains("savedGridScrollTop"))
        assertTrue(script.contains("ensureShellScrollable"))
        assertTrue(script.contains("releaseVideoElement"))
        assertTrue(script.contains("v.removeAttribute('src')"))
        assertTrue(script.contains("requestAnimationFrame"))
    }

    @Test
    fun pureMonochromeDarkThemeEliminatesBackdropBlurAndProtectsVerifyModals() {
        val cssDark = TikTokScriptBuilder.buildCss(Surface.defaultBlockedSet(), forcePureDark = true)
        val cssLightHost = TikTokScriptBuilder.buildCss(Surface.defaultBlockedSet(), forcePureDark = false)

        for (css in listOf(cssDark, cssLightHost)) {
            assertTrue(css.contains("--ft-canvas: #000000;"))
            assertTrue(css.contains("--ft-surface: #121212;"))
            assertTrue(css.contains("--ft-surface-elevated: #1C1C1C;"))
            assertTrue(css.contains("--ft-border: #2A2A2A;"))
            assertFalse(css.contains("backdrop-filter"))
            assertFalse(css.contains("-webkit-backdrop-filter"))
            assertFalse(css.contains("#080A0F"))
            assertTrue(css.contains(":focus-visible"))
        }
    }

    @Test
    fun allowsSecurityAndVerificationHostsWithoutAdOrTelemetryBypass() {
        val blocked = Surface.defaultBlockedSet()

        // Official TikTok security/integrity SDK, verification endpoints, and static assets must pass.
        assertFalse(RequestFilter.shouldBlockSubresource("https://mssdk-va.tiktokv.com/web/report", blocked, true))
        assertFalse(RequestFilter.shouldBlockSubresource("https://mssdk-sg.tiktokv.com/web/common", blocked, true))
        assertFalse(RequestFilter.shouldBlockSubresource("https://verify.tiktok.com/captcha/get", blocked, true))
        assertFalse(RequestFilter.shouldBlockSubresource("https://verify-sg.tiktokv.com/captcha/verify", blocked, true))
        assertFalse(
            RequestFilter.shouldBlockSubresource(
                "https://sf16-website-login.neutral.ttwstatic.com/obj/verify.js",
                blocked,
                true,
            )
        )

        // Host-only allowlist: ad/telemetry URLs containing mssdk/verify in path or query must remain blocked.
        assertTrue(RequestFilter.shouldBlockSubresource("https://ads.tiktok.com/?ref=mssdk", blocked, true))
        assertTrue(RequestFilter.shouldBlockSubresource("https://mon-va.tiktokv.com/verify", blocked, true))
        assertTrue(RequestFilter.shouldBlockSubresource("https://ads.tiktok.com/api/ad/fetch", blocked, true))
        assertTrue(RequestFilter.shouldBlockSubresource("https://mon-va.tiktokv.com/monitor_web/collect", blocked, true))
        assertTrue(RequestFilter.shouldBlockSubresource("https://ads-verify.tiktok.com/api/ad/fetch", blocked, true))
    }

    @Test
    fun buildsCleanDesktopUserAgentSyncedWithDeviceChromeVersion() {
        val webViewUa =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/AP1A.240405.002; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/134.0.6998.135 Mobile Safari/537.36"
        val desktopUa = RequestFilter.buildDesktopUserAgent(webViewUa)
        assertEquals(
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.6998.135 Safari/537.36",
            desktopUa,
        )
        assertTrue(desktopUa.contains("X11; Linux x86_64"))
        assertTrue(desktopUa.contains("Chrome/134.0.6998.135"))
        assertFalse(desktopUa.contains("; wv"))
        assertFalse(desktopUa.contains("Version/"))
        assertFalse(desktopUa.contains("Android"))
        assertFalse(desktopUa.contains("Mobile"))

        // Null, blank, or malformed UAs without a Chrome/ version token fall back safely.
        assertEquals(RequestFilter.FALLBACK_DESKTOP_USER_AGENT, RequestFilter.buildDesktopUserAgent(null))
        assertEquals(RequestFilter.FALLBACK_DESKTOP_USER_AGENT, RequestFilter.buildDesktopUserAgent(""))
        assertEquals(RequestFilter.FALLBACK_DESKTOP_USER_AGENT, RequestFilter.buildDesktopUserAgent("   "))
        assertEquals(
            RequestFilter.FALLBACK_DESKTOP_USER_AGENT,
            RequestFilter.buildDesktopUserAgent("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Mobile Safari/537.36"),
        )
        assertTrue(RequestFilter.FALLBACK_DESKTOP_USER_AGENT.contains("X11; Linux x86_64"))
        assertTrue(RequestFilter.FALLBACK_DESKTOP_USER_AGENT.contains("Chrome/"))
        assertFalse(RequestFilter.FALLBACK_DESKTOP_USER_AGENT.contains("; wv"))
        assertFalse(RequestFilter.FALLBACK_DESKTOP_USER_AGENT.contains("Version/"))
        assertFalse(RequestFilter.FALLBACK_DESKTOP_USER_AGENT.contains("Android"))
        assertFalse(RequestFilter.FALLBACK_DESKTOP_USER_AGENT.contains("Mobile"))
    }

    @Test
    fun antiDoubleNavbarAndSearchProfileProtectionArePresentInScript() {
        val css = TikTokScriptBuilder.buildCss(Surface.defaultBlockedSet(), forcePureDark = true)
        assertTrue(css.contains("[data-e2e=\"bottom-nav\"]"))
        assertTrue(css.contains("[class*=\"BottomNav\"]"))
        assertTrue(css.contains("[class*=\"TabBar\"]"))
        assertTrue(css.contains("[class*=\"FooterNav\"]"))
        assertTrue(css.contains("html.feurtok-search-page aside:not(.ft-watch-aside)"))
        assertTrue(css.contains("html.feurtok-search-page nav:not([role=\"tablist\"])"))

        val script = TikTokScriptBuilder.buildInjectionScript(
            effectiveBlocked = Surface.defaultBlockedSet(),
            feedLayout = FeedLayout.GRID_2COL,
            pageBatchSize = 8,
            videoLinkBehavior = VideoLinkBehavior.WATCH_VIEW,
            forcePureDark = true,
            backgroundPlayback = false,
        )
        assertTrue(script.contains("function hideTikTokBottomNav()"))
        assertTrue(script.contains("function containsSearchContent(el)"))
        assertTrue(script.contains("function enforceSearchMobileWidth()"))
        assertTrue(script.contains("containsProfileContent"))
        assertTrue(script.contains("[data-e2e=\"user-post-item\"]"))
        assertTrue(script.contains("[data-e2e=\"search_top-item-list\"]"))
        assertTrue(script.contains("[data-e2e=\"search-video-item-list\"]"))
    }

    @Test
    fun sanitizesUserAgentWithoutWvAndProvidesFallback() {
        val webViewUa =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/AP1A.240405.002; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/131.0.6778.200 Mobile Safari/537.36"
        val sanitized = RequestFilter.sanitizeUserAgent(webViewUa)
        assertFalse(sanitized.contains("; wv"))
        assertFalse(sanitized.contains("Version/4.0"))
        assertTrue(sanitized.contains("Android 14"))
        assertTrue(sanitized.contains("Chrome/131.0.6778.200"))

        assertEquals(RequestFilter.FALLBACK_MOBILE_USER_AGENT, RequestFilter.sanitizeUserAgent(null))
        assertEquals(RequestFilter.FALLBACK_MOBILE_USER_AGENT, RequestFilter.sanitizeUserAgent(""))
        assertEquals(RequestFilter.FALLBACK_MOBILE_USER_AGENT, RequestFilter.sanitizeUserAgent("   "))
        assertEquals(RequestFilter.FALLBACK_MOBILE_USER_AGENT, RequestFilter.sanitizeUserAgent("invalid-ua"))
        assertFalse(RequestFilter.FALLBACK_MOBILE_USER_AGENT.contains("; wv"))
    }

    @Test
    fun profileWidthGuardYieldsToVerificationModals() {
        val css = TikTokScriptBuilder.buildCss(Surface.defaultBlockedSet(), forcePureDark = true)
        assertTrue(css.contains("#tiktok-verify-ele"))
        assertTrue(css.contains(".captcha_verify_container"))
        assertTrue(css.contains("[class*=\"secsdk-captcha\"]"))

        val script = TikTokScriptBuilder.buildInjectionScript(
            effectiveBlocked = Surface.defaultBlockedSet(),
            feedLayout = FeedLayout.GRID_2COL,
            pageBatchSize = 8,
            videoLinkBehavior = VideoLinkBehavior.WATCH_VIEW,
            forcePureDark = true,
            backgroundPlayback = false,
        )
        assertTrue(script.contains("if (isAuthOrVerifyPresent()) return;"))
        assertTrue(script.contains("secsdk-captcha"))
        assertTrue(script.contains("captcha_verify_container"))
        assertTrue(script.contains("#tiktok-verify-ele"))
    }

    @Test
    fun extractsVideoIdsDetectsTabsAndBuildsSearchUrls() {
        assertEquals("7312345678901234567", RequestFilter.extractVideoId("https://www.tiktok.com/@creator/video/7312345678901234567"))
        assertEquals(NavTab.FYP, RequestFilter.detectActiveTab("https://www.tiktok.com/foryou"))
        assertEquals(NavTab.FOLLOWING, RequestFilter.detectActiveTab("https://www.tiktok.com/following"))
        assertEquals(NavTab.SEARCH, RequestFilter.detectActiveTab("https://www.tiktok.com/search?q=kotlin"))
        assertEquals(NavTab.PROFILE, RequestFilter.detectActiveTab("https://www.tiktok.com/profile"))
        assertEquals(NavTab.PROFILE, RequestFilter.detectActiveTab("https://www.tiktok.com/@nawa316"))
        assertEquals(null, RequestFilter.detectActiveTab("https://www.tiktok.com/@nawa316/video/7312345678901234567"))

        assertEquals("https://www.tiktok.com/search?q=android%20kotlin", RequestFilter.buildSearchUrl("android kotlin"))
        assertEquals("https://www.tiktok.com/@creator", RequestFilter.buildSearchUrl("@creator"))
        assertEquals(null, RequestFilter.buildSearchUrl("   "))
    }

    @Test
    fun verificationCompletedBridgeIsExposedToJavascript() {
        val source = listOf(
            java.io.File("src/main/java/com/feurtok/app/web/FeurWebView.kt"),
            java.io.File("app/src/main/java/com/feurtok/app/web/FeurWebView.kt"),
        ).firstOrNull { it.isFile }?.readText()

        org.junit.Assume.assumeTrue("FeurWebView.kt not resolvable from working directory", source != null)
        val text = source!!

        // The JS bridge must expose the verification callback with @JavascriptInterface
        // so the injected script can trigger a cookie flush + single profile reload.
        assertTrue(text.contains("fun onVerificationCompleted()"))
        assertTrue(text.contains("onVerificationCompletedCallback"))
        assertTrue(text.contains("@JavascriptInterface"))
        assertFalse(text.contains("fun onVerificationCompleted(\""))
    }

    @Test
    fun scrollIsolationGuardsCaptchaAndCloseWatchViewRestoresInFinally() {
        val earlyHook = TikTokScriptBuilder.buildDocumentStartHookScript()
        assertTrue(earlyHook.contains("installScrollIsolation"))
        assertTrue(earlyHook.contains("#captcha_container"))
        assertTrue(earlyHook.contains(".verify-modal"))
        assertTrue(earlyHook.contains("[data-e2e=\"captcha\"]"))
        assertTrue(earlyHook.contains("target.closest(VERIFY_EXCLUSION_SEL)"))

        val script = TikTokScriptBuilder.buildInjectionScript(
            effectiveBlocked = Surface.defaultBlockedSet(),
            feedLayout = FeedLayout.GRID_2COL,
            pageBatchSize = 8,
            videoLinkBehavior = VideoLinkBehavior.WATCH_VIEW,
            forcePureDark = true,
            backgroundPlayback = false,
        )
        assertTrue(script.contains("function closeWatchView()"))
        assertTrue(script.contains("} finally {"))
        assertTrue(script.contains("ytShell.style.setProperty('pointer-events', 'auto', 'important')"))
        assertTrue(script.contains("ytShell.style.setProperty('overflow-y', 'auto', 'important')"))
        assertTrue(script.contains("ytShell.style.setProperty('touch-action', 'pan-y', 'important')"))
        assertTrue(script.contains("ensureShellScrollable(ytShell)"))
    }

    @Test
    fun mainActivityWiresVerificationCompletedAndGuardsProfileReload() {
        val source = listOf(
            java.io.File("src/main/java/com/feurtok/app/MainActivity.kt"),
            java.io.File("app/src/main/java/com/feurtok/app/MainActivity.kt"),
        ).firstOrNull { it.isFile }?.readText()

        org.junit.Assume.assumeTrue("MainActivity.kt not resolvable from working directory", source != null)
        val text = source!!

        assertTrue(text.contains("onVerificationCompletedCallback = {"))
        assertTrue(text.contains("flushWebViewCookies()"))
        assertTrue(text.contains("private fun isAlreadyOnProfileUrl(handle: String): Boolean"))
        assertTrue(text.contains("if (!isAlreadyOnProfileUrl(safeHandle))"))
        assertTrue(text.contains("VERIFICATION_RELOAD_COOLDOWN_MS = 10_000L"))
        assertFalse(text.contains("verificationReloadCooldownMs"))
        assertFalse(text.contains("private fun handleVerificationCompleted()"))
        assertEquals(
            "isAlreadyOnProfileUrl must be declared exactly once",
            1,
            text.split("private fun isAlreadyOnProfileUrl(handle: String): Boolean").size - 1,
        )
        assertFalse(text.contains("private val onVerificationCompletedCallback"))
        assertEquals(
            "onVerificationCompletedCallback must be wired exactly once",
            1,
            text.split("onVerificationCompletedCallback = {").size - 1,
        )
    }

    @Test
    fun semverComparisonDetectsNewerReleases() {
        assertTrue(UpdateChecker.isNewerVersion("v0.2.0", "0.1.0"))
        assertTrue(UpdateChecker.isNewerVersion("1.0.0", "0.9.9"))
        assertFalse(UpdateChecker.isNewerVersion("v0.1.0", "0.1.0"))
        assertFalse(UpdateChecker.isNewerVersion("v0.0.9", "0.1.0"))
    }
}
