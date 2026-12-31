"""Static contract tests for FeurTok v0.1.8 hardening.

Covers three regression classes reported from the field:
  1. Version parity  : app/build.gradle.kts defaults must equal (versionCode=9, versionName="0.1.8")
                       and must stay overridable through -Pfeurtok.versionCode / -Pfeurtok.versionName
                       (used by .github/workflows/release.yml).
  2. Verification    : the profile verification slider must notify native once, native must flush
                       cookies and must NOT trigger an unbounded reload (cooldown + already-on-url guard).
  3. Scroll isolation: closing Watch view / leaving the grid must restore page scrollability
                       (overflow cleanup in TikTokScriptBuilder.updateRouteClasses) so FYP and
                       Watch view never stay frozen.

Python 3 standard library only (deterministic, sandbox friendly).
"""

from __future__ import annotations

import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
GRADLE = ROOT / "app" / "build.gradle.kts"
MAIN_ACTIVITY = ROOT / "app" / "src" / "main" / "java" / "com" / "feurtok" / "app" / "MainActivity.kt"
FEUR_WEB_VIEW = ROOT / "app" / "src" / "main" / "java" / "com" / "feurtok" / "app" / "web" / "FeurWebView.kt"
SCRIPT_BUILDER = (
    ROOT / "app" / "src" / "main" / "java" / "com" / "feurtok" / "app" / "core" / "TikTokScriptBuilder.kt"
)
PROGUARD = ROOT / "app" / "proguard-rules.pro"


def _read(path: Path) -> str:
    assert path.exists(), f"Missing required source file: {path}"
    return path.read_text(encoding="utf-8")


class TestVersionParity(unittest.TestCase):
    """App version defaults must match the GitHub Release tag (0.1.8) and be CI-overridable."""

    @classmethod
    def setUpClass(cls) -> None:
        cls.gradle = _read(GRADLE)

    def test_version_code_and_name_defaults(self) -> None:
        self.assertRegex(self.gradle, r"versionCode\s*=\s*9\b")
        self.assertRegex(self.gradle, r"versionName\s*=\s*\"0\.1\.8\"")

    def test_gradle_property_overrides_are_supported(self) -> None:
        self.assertIn("feurtok.versionCode", self.gradle)
        self.assertIn("feurtok.versionName", self.gradle)
        # Overrides must be applied from project properties, not hardcoded.
        self.assertIn("findProperty(\"feurtok.versionCode\")", self.gradle)
        self.assertIn("findProperty(\"feurtok.versionName\")", self.gradle)

    def test_no_stale_version_0_1_5_reference_in_gradle(self) -> None:
        self.assertNotIn("0.1.5", self.gradle)
        self.assertNotIn("versionCode = 5", self.gradle)

    def test_manifest_and_gradle_application_id_consistent(self) -> None:
        manifest = _read(ROOT / "app" / "src" / "main" / "AndroidManifest.xml")
        self.assertIn("com.feurtok.app", self.gradle)
        self.assertIn("MainActivity", manifest)

    def test_release_workflow_passes_version_overrides_and_checks_apk_metadata_parity(self) -> None:
        release_yml = _read(ROOT / ".github" / "workflows" / "release.yml")
        self.assertIn('-Pfeurtok.versionName="$VERSION_NAME"', release_yml)
        self.assertIn('-Pfeurtok.versionCode="$VERSION_CODE"', release_yml)
        self.assertIn("output-metadata.json", release_yml)
        self.assertIn("Version parity error", release_yml)


class TestVerificationBridgeAndAntiReload(unittest.TestCase):
    """Verification completion must flush cookies and never loop reloads."""

    @classmethod
    def setUpClass(cls) -> None:
        cls.activity = _read(MAIN_ACTIVITY)
        cls.webview = _read(FEUR_WEB_VIEW)
        cls.script = _read(SCRIPT_BUILDER)

    def test_bridge_exposes_on_verification_completed(self) -> None:
        self.assertIn("onVerificationCompleted", self.webview)
        self.assertIn("JavascriptInterface", self.webview)

    def test_native_callback_flushes_cookies(self) -> None:
        idx = self.activity.find("onVerificationCompletedCallback")
        self.assertGreaterEqual(idx, 0, "MainActivity must wire onVerificationCompletedCallback")
        block = self.activity[idx : idx + 1600]
        self.assertIn("flushWebViewCookies()", block)

    def test_reload_is_bounded_by_cooldown_and_current_url_guard(self) -> None:
        self.assertRegex(
            self.activity,
            r"VERIFICATION_RELOAD_COOLDOWN_MS\s*=\s*[\d_]+L",
            "A cooldown constant must bound verification-triggered reloads",
        )
        idx = self.activity.find("onVerificationCompletedCallback")
        block = self.activity[idx : idx + 1600]
        self.assertIn("lastVerificationCompletedAtMs", block)
        self.assertGreaterEqual(
            block.find("isAlreadyOnProfileUrl"),
            0,
            "Reload must be skipped when already on the profile URL",
        )

    def test_js_only_notifies_once_per_verification_transition(self) -> None:
        self.assertIn("__feurtokProfileVerificationDone", self.script)
        self.assertIn("wasVerifyPresent", self.script)
        self.assertIn("notifyBridgeVerificationCompleted", self.script)

    def test_profile_tab_never_stacks_overlay_over_webview(self) -> None:
        idx = self.activity.find("private fun openProfileTab()")
        self.assertGreaterEqual(idx, 0)
        block = self.activity[idx : idx + 1800]
        self.assertIn("hideAllOverlays()", block)


class TestScrollIsolation(unittest.TestCase):
    """Leaving Watch view or the FYP grid must always restore scrollability."""

    @classmethod
    def setUpClass(cls) -> None:
        cls.script = _read(SCRIPT_BUILDER)
        cls.activity = _read(MAIN_ACTIVITY)

    def test_shell_open_flag_tracks_grid_and_watch_state(self) -> None:
        self.assertIn("feurtok-shell-open", self.script)
        self.assertIn("isYtGridActive()", self.script)
        self.assertIn("state.watchVideo", self.script)

    def test_overflow_locked_classes_are_released(self) -> None:
        self.assertIn("removeProperty('overflow')", self.script)
        self.assertIn("feurtok-dark", self.script)

    def test_no_permanent_overflow_hidden_rule_for_body(self) -> None:
        # A global unconditional `body { overflow: hidden }` would freeze FYP permanently.
        self.assertNotRegex(
            self.script,
            r"body\s*\{[^}]*overflow\s*:\s*hidden\s*;[^}]*\}(?!\s*\n\s*/*\s*feurtok)",
            "Body must not be permanently overflow:hidden",
        )

    def test_back_handler_can_close_watch_view_before_webview_goback(self) -> None:
        self.assertIn("__feurtokHandleBack", self.activity)
        self.assertIn("webView.goBack()", self.activity)

    def test_proguard_keeps_bridge_methods(self) -> None:
        proguard = _read(PROGUARD)
        self.assertIn("com.feurtok.app.web.FeurTokJsBridge", proguard)
        self.assertIn("@android.webkit.JavascriptInterface", proguard)

    def test_verify_modal_isolated_module_and_iframe_guard(self) -> None:
        self.assertIn("installScrollIsolation", self.script)
        self.assertIn("#captcha_container", self.script)
        self.assertIn('[data-testid="verify"]', self.script)
        self.assertIn('[class*="verify-"]', self.script)
        self.assertIn("isolated-module", self.script)
        self.assertIn(":not(.isolated-module)", self.script)
        self.assertIn("window.self !== window.top", self.script)

    def test_on_page_finished_resets_scroll_isolation(self) -> None:
        self.assertIn("window.__feurtokResetScrollIsolation", self.script)
        self.assertIn("private fun resetScrollIsolation()", self.activity)
        idx = self.activity.find("override fun onPageFinished(")
        self.assertGreaterEqual(idx, 0)
        block = self.activity[idx : idx + 350]
        self.assertIn("resetScrollIsolation()", block)


if __name__ == "__main__":
    unittest.main()
