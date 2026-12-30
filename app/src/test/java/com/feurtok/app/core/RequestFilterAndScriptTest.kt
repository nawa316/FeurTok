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
        assertTrue(css.contains("#080A0F"))
        assertTrue(css.contains("html.feurtok-search-page"))
        assertTrue(css.contains("html.feurtok-profile-page"))
        assertTrue(css.contains("html.feurtok-login-page"))
        assertTrue(css.contains("--tux-colorBGPrimary: #080A0F"))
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
    fun liquidGlassDarkThemeIncludesTokensBackdropBlurFallbackAndFocusRing() {
        val cssDark = TikTokScriptBuilder.buildCss(Surface.defaultBlockedSet(), forcePureDark = true)
        val cssLightHost = TikTokScriptBuilder.buildCss(Surface.defaultBlockedSet(), forcePureDark = false)

        for (css in listOf(cssDark, cssLightHost)) {
            assertTrue(css.contains("--ft-canvas: #080A0F;"))
            assertTrue(css.contains("--ft-glass-bg:"))
            assertTrue(css.contains("--ft-glass-bg-elevated:"))
            assertTrue(css.contains("--ft-glass-border:"))
            assertTrue(css.contains("--ft-glass-highlight:"))
            assertTrue(css.contains("backdrop-filter:"))
            assertTrue(css.contains("-webkit-backdrop-filter:"))
            assertTrue(css.contains("inset 0 1px 0"))
            assertTrue(css.contains("@supports not ((backdrop-filter: blur(1px)) or (-webkit-backdrop-filter: blur(1px)))"))
            assertTrue(css.contains(":focus-visible"))
        }

        // Specificity guardrail: forcePureDark must not override FeurTok Liquid Glass shells
        assertTrue(cssDark.contains(":not(#feurtok-yt-shell):not(#feurtok-watch-shell):not([class*=\"ft-glass\"])"))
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
    fun semverComparisonDetectsNewerReleases() {
        assertTrue(UpdateChecker.isNewerVersion("v0.2.0", "0.1.0"))
        assertTrue(UpdateChecker.isNewerVersion("1.0.0", "0.9.9"))
        assertFalse(UpdateChecker.isNewerVersion("v0.1.0", "0.1.0"))
        assertFalse(UpdateChecker.isNewerVersion("v0.0.9", "0.1.0"))
    }
}
