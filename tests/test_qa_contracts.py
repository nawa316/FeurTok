import math
import pathlib
import re
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent


def read_text(rel_path: str) -> str:
    return (ROOT / rel_path).read_text(encoding="utf-8")


def srgb_to_linear(channel_8bit: int) -> float:
    c = channel_8bit / 255.0
    return c / 12.92 if c <= 0.03928 else ((c + 0.055) / 1.055) ** 2.4


def relative_luminance(hex_rgb: str) -> float:
    h = hex_rgb.lstrip("#")
    r, g, b = int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16)
    return 0.2126 * srgb_to_linear(r) + 0.7152 * srgb_to_linear(g) + 0.0722 * srgb_to_linear(b)


def contrast_ratio(fg_hex: str, bg_hex: str) -> float:
    l1 = relative_luminance(fg_hex)
    l2 = relative_luminance(bg_hex)
    lighter, darker = max(l1, l2), min(l1, l2)
    return (lighter + 0.05) / (darker + 0.05)


class FeurTokQAContractTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.script_builder = read_text("app/src/main/java/com/feurtok/app/core/TikTokScriptBuilder.kt")
        cls.feur_webview = read_text("app/src/main/java/com/feurtok/app/web/FeurWebView.kt")
        cls.tokens = read_text("app/src/main/java/com/feurtok/app/ui/MonochromeTokens.kt")
        cls.main_activity = read_text("app/src/main/java/com/feurtok/app/MainActivity.kt")
        cls.settings_dialog = read_text("app/src/main/java/com/feurtok/app/ui/SettingsDialog.kt")
        cls.timer_pill = read_text("app/src/main/java/com/feurtok/app/ui/FloatingTimerPill.kt")
        cls.switch_view = read_text("app/src/main/java/com/feurtok/app/ui/ExpressiveSwitch.kt")
        cls.themes = read_text("app/src/main/res/values/themes.xml")
        cls.request_filter = read_text("app/src/main/java/com/feurtok/app/core/RequestFilter.kt")
        cls.unit_tests = read_text("app/src/test/java/com/feurtok/app/core/RequestFilterAndScriptTest.kt")
        cls.ci_workflow = read_text(".github/workflows/build.yml")

    # --- US-1: Profile Full-Width & Sidebar Removal (AC-01..AC-03, EC-01) ---

    def test_ac01_profile_sidebar_css_selectors(self) -> None:
        required_selectors = [
            '[data-e2e="nav-sidebar"]',
            '[data-e2e="side-nav"]',
            '[class*="SideNav"]',
            '[class*="Sider"]',
            '[class*="LeftBar"]',
            'html.feurtok-profile-page aside:not(.ft-watch-aside)',
            'html.feurtok-profile-page nav:not([role="tablist"])',
            'html.feurtok-profile-page [role="navigation"]:not([role="tablist"])',
            'display: none !important;',
        ]
        for token in required_selectors:
            self.assertIn(token, self.script_builder, f"Missing AC-01 selector/rule: {token}")

    def test_ac02_ec01_profile_computed_style_and_hashed_sidebar_detection(self) -> None:
        required_js = [
            "function enforceProfileMobileWidth()",
            "window.getComputedStyle(el)",
            '[data-e2e="nav-foryou"]',
            "containsProfileContent",
            "hideLeftSidebarElement",
            "parseFloat(cs.marginLeft)",
            "parseFloat(cs.paddingLeft)",
            "cs.gridTemplateColumns",
            "minmax(0, 1fr)",
            "rect.left <= 8 && rect.width >= 120 && rect.width <= 340",
        ]
        for token in required_js:
            self.assertIn(token, self.script_builder, f"Missing AC-02/EC-01 JS logic: {token}")

    def test_ac03_profile_three_column_grid_and_wrap_header(self) -> None:
        for selector in [
            'html.feurtok-profile-page [data-e2e="user-post-item-list"]',
            'html.feurtok-profile-page [data-e2e="user-liked-item-list"]',
            'html.feurtok-profile-page [data-e2e="favorites-item-list"]',
            'html.feurtok-profile-page [data-e2e="user-repost-item-list"]',
            'grid-template-columns: repeat(3, minmax(0, 1fr)) !important;',
            'flex-wrap: wrap !important;',
        ]:
            self.assertIn(selector, self.script_builder, f"Missing AC-03 rule: {selector}")

    # --- US-2: FYP Scroll-Lock Elimination (AC-04..AC-06, EC-02, EC-05) ---

    def test_ac04_render_shell_signature_diffing(self) -> None:
        for token in [
            "lastShellSignature",
            "if (!force && shell.childElementCount > 0 && state.lastShellSignature === sig)",
            "const prevScrollTop = shell.scrollTop || 0;",
        ]:
            self.assertIn(token, self.script_builder, f"Missing AC-04 diffing token: {token}")

    def test_ac05_scroll_restoration_and_scroll_css_and_webview_safety(self) -> None:
        for token in [
            "savedGridScrollTop",
            "overflow-y: auto !important;",
            "touch-action: pan-y !important;",
            "overscroll-behavior-y: contain !important;",
            "height: 100% !important;",
            "ensureShellScrollable",
            "requestAnimationFrame",
        ]:
            self.assertIn(token, self.script_builder, f"Missing AC-05 scroll token: {token}")

        # FeurWebView must only lock horizontal x/deltaX and preserve vertical y/deltaY
        self.assertIn("super.scrollTo(0, y)", self.feur_webview)
        self.assertIn("super.scrollBy(0, y)", self.feur_webview)
        self.assertIn("deltaY,", self.feur_webview)
        self.assertIn("scrollRangeY,", self.feur_webview)
        self.assertIn("isVerticalScrollBarEnabled = true", self.feur_webview)

    def test_ac06_ec02_watch_view_diffing_and_decoder_cleanup(self) -> None:
        for token in [
            "lastWatchSignature",
            "function releaseVideoElement(v)",
            "v.pause();",
            "v.removeAttribute('src');",
            "v.load();",
            "document.querySelectorAll('#feurtok-watch-shell')",
            "document.activeElement.blur()",
            "if (!state.watchVideo && ytShell)",
        ]:
            self.assertIn(token, self.script_builder, f"Missing AC-06/EC-02 token: {token}")

    def test_ec05_route_class_synchronization_unlocks_body_overflow(self) -> None:
        for token in [
            "root.classList.toggle('feurtok-shell-open', shellOpen);",
            "root.classList.toggle('feurtok-profile-page', isProfileRoute(location.pathname));",
            "root.classList.toggle('feurtok-search-page', isSearchRoute(location.pathname));",
            "root.style.removeProperty('overflow');",
            "document.body.style.removeProperty('overflow');",
        ]:
            self.assertIn(token, self.script_builder, f"Missing EC-05 sync token: {token}")

    # --- US-3: Apple Liquid Glass Dark Mode (AC-07..AC-09, EC-03, EC-04) ---

    def test_ac07_webview_liquid_glass_tokens_and_specificity_guard(self) -> None:
        for token in [
            "--ft-canvas: #080A0F;",
            "--ft-glass-bg:",
            "--ft-glass-bg-elevated:",
            "--ft-glass-border:",
            "--ft-glass-highlight:",
            "--ft-glass-shadow:",
            "backdrop-filter:",
            "-webkit-backdrop-filter:",
            "inset 0 1px 0",
            '@supports not ((backdrop-filter: blur(1px)) or (-webkit-backdrop-filter: blur(1px)))',
            ":focus-visible",
            ':not(#feurtok-yt-shell):not(#feurtok-watch-shell):not([class*="ft-glass"])',
        ]:
            self.assertIn(token, self.script_builder, f"Missing AC-07 Liquid Glass token: {token}")

    def test_ac08_native_android_liquid_glass_components(self) -> None:
        self.assertIn("fun glassSurface(", self.tokens)
        self.assertIn("fun glassCardBackground(", self.tokens)
        self.assertIn("fun glassChromeBarBackground(", self.tokens)
        self.assertIn("fun ambientCanvasBackground(", self.tokens)
        self.assertIn("fun applySoftShadow(", self.tokens)
        self.assertIn("fun applyWindowBlurIfSupported(", self.tokens)
        self.assertIn("ZeroPaddingLayerDrawable", self.tokens)

        self.assertIn("ambientCanvasBackground", self.main_activity)
        self.assertIn("glassChromeBarBackground", self.main_activity)
        self.assertIn("glassCardBackground", self.main_activity)

        self.assertIn("ambientCanvasBackground", self.settings_dialog)
        self.assertIn("applyWindowBlurIfSupported", self.settings_dialog)

        self.assertIn("GLASS_FLOAT", self.timer_pill)
        self.assertIn("glassCardBackground", self.timer_pill)

        self.assertIn("GLASS_SPECULAR_TOP", self.switch_view)
        self.assertIn("GLASS_BORDER_STRONG", self.switch_view)

        self.assertIn("#080A0F", self.themes)
        self.assertIn("#F2F5FA", self.themes)
        self.assertIn("#B2BAC8", self.themes)

    def test_ac09_wcag_aa_contrast_ratios(self) -> None:
        pairs = [
            ("#F2F5FA", "#080A0F", 4.5),  # Primary text on canvas
            ("#F2F5FA", "#161A24", 4.5),  # Primary text on glass base
            ("#F2F5FA", "#202634", 4.5),  # Primary text on glass elevated
            ("#F2F5FA", "#2C3446", 4.5),  # Primary text on glass float
            ("#B2BAC8", "#161A24", 4.5),  # Secondary text on glass base
            ("#B2BAC8", "#202634", 4.5),  # Secondary text on glass elevated
            ("#8A93A5", "#161A24", 4.5),  # Muted text on glass base
            ("#0B0E14", "#FFFFFF", 4.5),  # On-primary ink on primary white pill
        ]
        for fg, bg, min_ratio in pairs:
            ratio = contrast_ratio(fg, bg)
            self.assertGreaterEqual(
                ratio,
                min_ratio,
                f"Contrast ratio {fg} on {bg} is {ratio:.2f}:1 (< {min_ratio}:1)",
            )

    def test_ec03_api_level_guards_for_android_26_to_30(self) -> None:
        # API 28+ shadow tint calls must be guarded by Build.VERSION_CODES.P
        self.assertIn("Build.VERSION.SDK_INT >= Build.VERSION_CODES.P", self.tokens)
        # API 31+ blur calls must be guarded by Build.VERSION_CODES.S with try/catch
        self.assertIn("Build.VERSION.SDK_INT >= Build.VERSION_CODES.S", self.tokens)
        self.assertIn("catch (_: Throwable)", self.tokens)
        # Ensure no unguarded RenderEffect usage
        for src in [self.tokens, self.main_activity, self.settings_dialog, self.timer_pill, self.switch_view]:
            self.assertNotIn("RenderEffect", src)

    def test_anti_doomscroll_and_ci_integrity(self) -> None:
        self.assertIn("shouldBlockSubresource", self.request_filter)
        self.assertIn("evaluateNavigation", self.request_filter)
        self.assertIn("__feurtokShouldGateUrl", self.script_builder)
        self.assertIn("testDebugUnitTest", self.ci_workflow)
        self.assertIn("assembleDebug", self.ci_workflow)
        self.assertIn("profileSidebarRemovalCoversHashedContainersAndComputedStyles", self.unit_tests)
        self.assertIn("fypScrollLockFixIncludesSignatureDiffingScrollRestoreAndDecoderCleanup", self.unit_tests)
        self.assertIn("liquidGlassDarkThemeIncludesTokensBackdropBlurFallbackAndFocusRing", self.unit_tests)


if __name__ == "__main__":
    unittest.main()
