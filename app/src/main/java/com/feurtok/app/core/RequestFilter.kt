package com.feurtok.app.core

import java.net.URI

sealed class NavigationDecision {
    data object Allow : NavigationDecision()
    data class Redirect(val url: String) : NavigationDecision()
    data class BlockedPage(val surface: Surface, val title: String, val message: String) : NavigationDecision()
}

/**
 * Pure URL & network request classifier for TikTok web.
 * Decides whether subresource requests should be dropped and whether top-level
 * navigations should be allowed, normalized, redirected, or replaced with a FeurTok notice.
 */
object RequestFilter {

    const val FALLBACK_MOBILE_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    const val FALLBACK_DESKTOP_USER_AGENT =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private val CHROME_VERSION_REGEX = Regex("""\bChrome/(\d+(?:\.\d+){1,3})\b""", RegexOption.IGNORE_CASE)

    private val AD_HOSTS = setOf(
        "ads.tiktok.com",
        "ads-sg.tiktok.com",
        "ads-api.tiktok.com",
        "business-api.tiktok.com",
        "analytics.tiktok.com",
        "analytics-sg.tiktok.com",
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "pagead2.googlesyndication.com",
    )

    private val AD_PATH_PATTERNS = listOf(
        "/api/ad/",
        "/aweme/v1/ad/",
        "/pagead/",
        "/pcs/activeview",
        "/tt_ads/",
    )

    private val TELEMETRY_HOSTS = setOf(
        "mon.tiktokv.com",
        "mon-va.tiktokv.com",
        "mon-sg.tiktokv.com",
        "mon-useast2a.tiktokv.com",
        "mcs-va.tiktokv.com",
        "mcs-sg.tiktokv.com",
        "mcs-us.tiktokv.com",
        "log-va.tiktokv.com",
        "log-sg.tiktokv.com",
        "log.tiktokv.com",
        "rtlog.tiktokv.com",
        "google-analytics.com",
        "www.google-analytics.com",
        "ssl.google-analytics.com",
    )

    private val TELEMETRY_PATH_PATTERNS = listOf(
        "/monitor_web/",
        "/service/2/app_log/",
        "/v1/list?aid=",
        "/tiktok/v1/report/",
        "/api/report/web_log/",
    )

    private val LIVE_API_PATTERNS = listOf(
        "/webcast/",
        "/api/live/",
    )

    private val SHOP_PATHS = listOf(
        "/shop",
        "/mall",
        "/explore",
        "/discover",
    )

    /**
     * Evaluates a subresource / XHR / fetch request made by the WebView.
     * Returns true if the request should be silently blocked.
     */
    fun shouldBlockSubresource(
        rawUrl: String,
        effectiveBlocked: Set<Surface>,
        blockTelemetry: Boolean,
    ): Boolean {
        val uri = parseSafe(rawUrl) ?: return false
        val host = uri.host?.lowercase() ?: return false
        val path = uri.path?.lowercase() ?: ""
        val pathAndQuery = if (uri.query.isNullOrEmpty()) path else "$path?${uri.query.lowercase()}"

        // Never interfere with authentication, verification, or actual video/image CDNs.
        if (isAuthOrMediaHost(host)) return false

        if (Surface.ADS in effectiveBlocked) {
            if (matchesAnyDomain(host, AD_HOSTS)) return true
            if (AD_PATH_PATTERNS.any { pathAndQuery.contains(it) }) return true
        }

        if (blockTelemetry) {
            if (matchesAnyDomain(host, TELEMETRY_HOSTS)) return true
            if (isTikTokHost(host) && TELEMETRY_PATH_PATTERNS.any { pathAndQuery.contains(it) }) return true
        }

        if (Surface.LIVE in effectiveBlocked && isTikTokHost(host)) {
            if (LIVE_API_PATTERNS.any { path.contains(it) }) return true
        }

        return false
    }

    /**
     * Evaluates a top-level page navigation or deep link.
     */
    fun evaluateNavigation(
        rawUrl: String,
        effectiveBlocked: Set<Surface>,
        landingTab: NavTab,
    ): NavigationDecision {
        val uri = parseSafe(rawUrl) ?: return NavigationDecision.Allow
        val host = uri.host?.lowercase() ?: return NavigationDecision.Allow
        val rawPath = uri.path ?: "/"
        val path = rawPath.lowercase()

        if (!isTikTokHost(host)) {
            return NavigationDecision.Allow
        }

        // Let short share links resolve through TikTok redirects first.
        if (host == "vm.tiktok.com" || host == "vt.tiktok.com") {
            return NavigationDecision.Allow
        }

        // Normalize legacy mobile share URLs like m.tiktok.com/v/123456.html -> www.tiktok.com/@_/video/123456
        if (host == "m.tiktok.com") {
            val legacyId = extractLegacyMobileVideoId(rawPath)
            if (legacyId != null) {
                return NavigationDecision.Redirect("https://www.tiktok.com/@_/video/$legacyId")
            }
            val queryPart = uri.rawQuery?.let { "?$it" } ?: ""
            val normalized = "https://www.tiktok.com${uri.rawPath ?: "/"}$queryPart"
            return evaluateNavigation(normalized, effectiveBlocked, landingTab)
        }

        // LIVE blocking
        if (Surface.LIVE in effectiveBlocked && isLivePath(path)) {
            return NavigationDecision.BlockedPage(
                surface = Surface.LIVE,
                title = "TikTok LIVE blocked",
                message = "LIVE streams are blocked by FeurTok. Open Settings to adjust your filters or start an Unlock timer session.",
            )
        }

        // Shop / Explore blocking
        if (Surface.SHOP in effectiveBlocked && SHOP_PATHS.any { path == it || path.startsWith("$it/") }) {
            return NavigationDecision.BlockedPage(
                surface = Surface.SHOP,
                title = "Shop & Explore blocked",
                message = "TikTok Shop and Explore feeds are blocked by FeurTok.",
            )
        }

        // Optional strict FYP blocking (off by default because FeurTok turns FYP into a YouTube-style grid)
        if (Surface.FYP_FEED in effectiveBlocked && isFypPath(path)) {
            return if (landingTab != NavTab.FYP) {
                NavigationDecision.Redirect(landingTab.url)
            } else {
                NavigationDecision.BlockedPage(
                    surface = Surface.FYP_FEED,
                    title = "FYP feed blocked",
                    message = "Use Following or Search to watch intentionally, or disable 'Hide FYP completely' in Settings.",
                )
            }
        }

        return NavigationDecision.Allow
    }

    fun extractVideoId(rawUrl: String): String? {
        val uri = parseSafe(rawUrl) ?: return null
        val path = uri.path ?: return null
        val match = Regex("/video/(\\d{6,})").find(path)
        if (match != null) return match.groupValues[1]
        return extractLegacyMobileVideoId(path)
    }

    private fun extractLegacyMobileVideoId(path: String): String? {
        val match = Regex("^/v/(\\d{6,})(?:\\.html)?/?$", RegexOption.IGNORE_CASE).find(path)
        return match?.groupValues?.get(1)
    }

    fun detectActiveTab(rawUrl: String): NavTab? {
        val uri = parseSafe(rawUrl) ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (!isTikTokHost(host)) return null
        val path = uri.path?.lowercase() ?: "/"
        return when {
            path == "/following" || path.startsWith("/following/") -> NavTab.FOLLOWING
            path == "/search" || path.startsWith("/search/") -> NavTab.SEARCH
            path == "/profile" || path.startsWith("/profile/") || (path.startsWith("/@") && !path.contains("/video/")) -> NavTab.PROFILE
            isFypPath(path) -> NavTab.FYP
            else -> null
        }
    }

    /**
     * Converts a user search input into a TikTok URL.
     * Queries starting with '@' navigate directly to that creator's profile.
     */
    fun buildSearchUrl(rawQuery: String): String? {
        val q = rawQuery.trim()
        if (q.isEmpty()) return null
        if (q.startsWith("@") && !q.contains(" ")) {
            val handle = q.removePrefix("@").trim()
            if (handle.isNotEmpty()) {
                return "https://www.tiktok.com/@$handle"
            }
        }
        val encoded = java.net.URLEncoder.encode(q, "UTF-8").replace("+", "%20")
        return "https://www.tiktok.com/search?q=$encoded"
    }

    fun isTikTokHost(host: String): Boolean {
        val h = host.lowercase()
        return h == "tiktok.com" || h.endsWith(".tiktok.com")
    }

    fun isAuthHost(host: String): Boolean {
        val h = host.lowercase()
        return h == "accounts.google.com" ||
            h == "myaccount.google.com" ||
            h == "appleid.apple.com" ||
            h == "m.facebook.com" ||
            h == "www.facebook.com" ||
            h == "facebook.com" ||
            h == "api.twitter.com" ||
            h == "twitter.com" ||
            h == "x.com" ||
            h == "passport.tiktok.com" ||
            h.endsWith(".tiktokv.com") && h.startsWith("passport") ||
            (h.endsWith(".google.com") && h.startsWith("accounts."))
    }

    /**
     * Builds a clean Desktop Chrome User-Agent synchronized with the device WebView's
     * actual Chromium version (stripped of `; wv`, `Version/X.Y`, `Android`, and `Mobile`)
     * so www.tiktok.com serves the full Desktop Web App (FYP/Following JSON feeds,
     * interactive Search, full Profile video grid, and no mobile bottom navbar).
     */
    fun buildDesktopUserAgent(rawUa: String?): String {
        val chromeVersion = rawUa
            ?.let { CHROME_VERSION_REGEX.find(it)?.groupValues?.getOrNull(1) }
            ?.takeIf { it.isNotBlank() }
        return if (chromeVersion != null) {
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chromeVersion Safari/537.36"
        } else {
            FALLBACK_DESKTOP_USER_AGENT
        }
    }

    /**
     * Cleans Android WebView's default User-Agent by stripping embedded WebView markers
     * (`; wv` and `Version/X.Y`) while preserving the device's real Android & Chromium
     * fingerprint so TikTok's security checks see consistent client hints.
     */
    fun sanitizeUserAgent(rawUa: String?): String {
        val cleaned = rawUa
            ?.replace(Regex(";\\s*wv\\b", RegexOption.IGNORE_CASE), "")
            ?.replace(Regex("\\bVersion/\\d+(?:\\.\\d+)*\\s*", RegexOption.IGNORE_CASE), "")
            ?.replace(Regex("\\s{2,}"), " ")
            ?.trim()
            .orEmpty()
        return if (cleaned.isNotBlank() && cleaned.contains("Mozilla/")) {
            cleaned
        } else {
            FALLBACK_MOBILE_USER_AGENT
        }
    }

    /**
     * Host-only allowlist for TikTok web integrity SDK (`mssdk*`), official verification
     * endpoints (`verify*`), and static web assets (`*.ttwstatic.com`).
     * Never inspects path or query so ad/telemetry URLs cannot bypass filtering.
     */
    fun isSecurityOrVerificationHost(host: String): Boolean {
        val h = host.lowercase()
        return h == "ttwstatic.com" ||
            h.endsWith(".ttwstatic.com") ||
            ((h == "mssdk.tiktokv.com" || h == "mssdk.tiktok.com" ||
                h.startsWith("mssdk-") || h.startsWith("mssdk.")) &&
                (h.endsWith(".tiktokv.com") || h.endsWith(".tiktok.com"))) ||
            ((h == "verify.tiktok.com" || h == "verify.tiktokv.com" ||
                h.startsWith("verify-") || h.startsWith("verify.")) &&
                (h.endsWith(".tiktok.com") || h.endsWith(".tiktokv.com")))
    }

    fun isFypPath(path: String): Boolean {
        val clean = path.lowercase().trimEnd('/')
        return clean.isEmpty() || clean == "/foryou" || clean == "/en" || clean == "/id"
    }

    fun isLivePath(path: String): Boolean {
        val clean = path.lowercase()
        return clean == "/live" || clean.startsWith("/live/") || clean.endsWith("/live")
    }

    private fun isAuthOrMediaHost(host: String): Boolean {
        if (isAuthHost(host)) return true
        if (isSecurityOrVerificationHost(host)) return true
        return host.endsWith(".tiktokcdn.com") ||
            host.endsWith(".tiktokcdn-us.com") ||
            host.endsWith(".tiktokcdn-eu.com") ||
            host.endsWith(".byteoversea.com") ||
            host.endsWith(".ibytedtos.com") ||
            host.endsWith(".ibyteimg.com") ||
            host.endsWith(".muscdn.com") ||
            host.contains("webapp-prime") ||
            host.startsWith("v16-") ||
            host.startsWith("v19-") ||
            host.startsWith("p16-") ||
            host.startsWith("p19-")
    }

    private fun matchesAnyDomain(host: String, domains: Set<String>): Boolean =
        domains.any { domain -> host == domain || host.endsWith(".$domain") }

    private fun parseSafe(rawUrl: String): URI? = try {
        URI(rawUrl)
    } catch (_: Exception) {
        null
    }
}
