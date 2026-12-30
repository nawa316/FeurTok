"""Static contract tests for FeurTok GitHub Actions release pipeline."""

from __future__ import annotations

import importlib.util
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
RELEASE_WORKFLOW = ROOT / ".github" / "workflows" / "release.yml"
BUILD_WORKFLOW = ROOT / ".github" / "workflows" / "build.yml"
RELEASE_NOTES_CONFIG = ROOT / ".github" / "release.yml"
README_FILE = ROOT / "README.md"
GRADLE_FILE = ROOT / "app" / "build.gradle.kts"
RESOLVE_SCRIPT = ROOT / ".github" / "scripts" / "resolve_release.py"
CHANGELOG_SCRIPT = ROOT / ".github" / "scripts" / "generate_changelog.py"


def _load_module(name: str, path: Path):
    spec = importlib.util.spec_from_file_location(name, path)
    assert spec and spec.loader, f"Failed to load module from {path}"
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


class TestDevOpsReleaseContracts(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.release_yml = RELEASE_WORKFLOW.read_text(encoding="utf-8")
        cls.build_yml = BUILD_WORKFLOW.read_text(encoding="utf-8")
        cls.release_cfg = RELEASE_NOTES_CONFIG.read_text(encoding="utf-8")
        cls.readme = README_FILE.read_text(encoding="utf-8")
        cls.gradle = GRADLE_FILE.read_text(encoding="utf-8")
        cls.resolver = _load_module("resolve_release", RESOLVE_SCRIPT)
        cls.changelog = _load_module("generate_changelog", CHANGELOG_SCRIPT)

    def test_ac01_release_workflow_triggers_and_syntax(self) -> None:
        try:
            import yaml  # type: ignore

            parsed = yaml.safe_load(self.release_yml)
            on_block = parsed.get("on", parsed.get(True, {}))
            self.assertIn("push", on_block)
            self.assertIn("v*", on_block["push"]["tags"])
            self.assertEqual(set(on_block["push"]["branches"]), {"main", "master"})
            self.assertIn("workflow_dispatch", on_block)
        except ImportError:
            self.assertIn("tags:", self.release_yml)
            self.assertIn("'v*'", self.release_yml)
            self.assertIn("branches:", self.release_yml)
            self.assertIn("- main", self.release_yml)
            self.assertIn("- master", self.release_yml)
            self.assertIn("workflow_dispatch:", self.release_yml)

    def test_ac02_checkout_uses_full_history(self) -> None:
        checkout_count = self.release_yml.count("actions/checkout@v4")
        fetch_depth_count = self.release_yml.count("fetch-depth: 0")
        self.assertGreaterEqual(checkout_count, 2)
        self.assertEqual(checkout_count, fetch_depth_count)

    def test_ac03_release_categories_and_changelog_rendering(self) -> None:
        for expected in ("Features", "Bug Fixes", "CI/CD & Maintenance", "Other Changes"):
            self.assertIn(expected, self.release_cfg)

        md = self.changelog.render_changelog(
            tag="v0.1.6",
            previous_tag="v0.1.5",
            commits=[
                {"sha": "abc1234567", "subject": "feat: add PR release workflow", "author": "alice"},
                {"sha": "def7654321", "subject": "fix: handle empty keystore", "author": "bob"},
            ],
            repo="owner/FeurTok",
            apk_filename="FeurTok-v0.1.6.apk",
            sha256_value="deadbeef1234",
            signing_status="Signed with release keystore",
            pr_info={
                "number": "42",
                "title": "Add automated release workflow",
                "author": "alice",
                "url": "https://github.com/owner/FeurTok/pull/42",
            },
        )
        self.assertIn("🚀 Features", md)
        self.assertIn("🐛 Bug Fixes", md)
        self.assertIn("FeurTok-v0.1.6.apk", md)
        self.assertIn("FeurTok-v0.1.6.apk.sha256", md)
        self.assertIn("deadbeef1234", md)
        self.assertIn("#42", md)
        self.assertIn("compare/v0.1.5...v0.1.6", md)

    def test_ac04_semver_resolution_matches_update_checker(self) -> None:
        gradle_ver = self.resolver.parse_gradle_version(self.gradle)
        self.assertEqual(len(gradle_ver), 3)

        bumped = self.resolver.compute_next_tag((0, 1, 5), ["v0.1.4", "v0.1.5"])
        self.assertEqual(bumped, "v0.1.6")
        self.assertIsNotNone(self.resolver.SEMVER_TAG_RE.match(bumped))

        fresh_minor = self.resolver.compute_next_tag((0, 2, 0), ["v0.1.5"])
        self.assertEqual(fresh_minor, "v0.2.0")

    def test_ac05_build_test_tag_order_and_static_tests_integrated(self) -> None:
        self.assertIn("python3 -m unittest discover -s tests -v", self.build_yml)
        self.assertIn("python3 -m unittest discover -s tests -v", self.release_yml)

        idx_unit = self.release_yml.index("./gradlew testDebugUnitTest")
        idx_apk = self.release_yml.index("./gradlew assembleRelease")
        idx_changelog = self.release_yml.index("generate_changelog.py")
        idx_tag = self.release_yml.index("git tag -a")
        idx_pub = self.release_yml.index("softprops/action-gh-release@v2")
        self.assertTrue(idx_unit < idx_apk < idx_changelog < idx_tag < idx_pub)

    def test_ac06_permissions_concurrency_and_readme_docs(self) -> None:
        self.assertIn("contents: write", self.release_yml)
        self.assertIn("pull-requests: read", self.release_yml)
        self.assertIn("cancel-in-progress: false", self.release_yml)
        for token in ("FEURTOK_KEYSTORE_BASE64", "workflow_dispatch", "Pull Request"):
            self.assertIn(token, self.readme)

    def test_ec01_unmerged_pr_and_non_pr_push_blocked(self) -> None:
        unmerged_res = self.resolver.resolve_release_context(
            event_name="push",
            ref="refs/heads/main",
            gradle_version=(0, 1, 5),
            existing_tags=["v0.1.5"],
            pulls_payload=[{"number": 7, "merged": False, "merged_at": None, "base": {"ref": "main"}}],
        )
        self.assertFalse(unmerged_res["should_release"])

        direct_push = self.resolver.resolve_release_context(
            event_name="push",
            ref="refs/heads/main",
            gradle_version=(0, 1, 5),
            existing_tags=["v0.1.5"],
            pulls_payload=[],
        )
        self.assertFalse(direct_push["should_release"])

    def test_ec02_duplicate_tag_auto_bumps_patch(self) -> None:
        merged_res = self.resolver.resolve_release_context(
            event_name="push",
            ref="refs/heads/main",
            gradle_version=(0, 1, 5),
            existing_tags=["v0.1.4", "v0.1.5"],
            pulls_payload=[
                {
                    "number": 12,
                    "title": "Fix webview filter",
                    "merged_at": "2026-12-31T00:00:00Z",
                    "base": {"ref": "main"},
                    "user": {"login": "contributor"},
                    "html_url": "https://github.com/owner/FeurTok/pull/12",
                }
            ],
        )
        self.assertTrue(merged_res["should_release"])
        self.assertEqual(merged_res["tag"], "v0.1.6")
        self.assertEqual(merged_res["previous_tag"], "v0.1.5")
        self.assertTrue(merged_res["create_tag"])

    def test_ec03_first_release_without_previous_tag(self) -> None:
        first_tag = self.resolver.compute_next_tag((0, 1, 5), [])
        self.assertEqual(first_tag, "v0.1.5")

        md = self.changelog.render_changelog(
            tag="v0.1.5",
            previous_tag=None,
            commits=[{"sha": "111222333", "subject": "feat: initial release", "author": "dev"}],
            repo="owner/FeurTok",
            apk_filename="FeurTok-v0.1.5.apk",
            sha256_value="00ff11aa",
            signing_status="Debug-signed fallback (no release keystore configured)",
        )
        self.assertIn("# FeurTok v0.1.5", md)
        self.assertNotIn("/compare/", md)

    def test_ec04_optional_keystore_guard_without_leaking_secrets(self) -> None:
        self.assertIn('if [ -n "$FEURTOK_KEYSTORE_BASE64" ]; then', self.release_yml)
        self.assertIn("Debug-signed fallback", self.release_yml)
        self.assertIsNone(
            re.search(r"echo\s+.*FEURTOK_KEYSTORE_PASS", self.release_yml)
        )

    def test_ec05_no_double_release_and_no_pull_request_target(self) -> None:
        self.assertNotIn("pull_request_target", self.release_yml)
        already_tagged = self.resolver.resolve_release_context(
            event_name="push",
            ref="refs/heads/main",
            gradle_version=(0, 1, 5),
            existing_tags=["v0.1.5"],
            head_tags=["v0.1.5"],
            pulls_payload=[
                {
                    "number": 15,
                    "title": "Tagged PR",
                    "merged_at": "2026-12-31T00:00:00Z",
                    "base": {"ref": "main"},
                }
            ],
        )
        self.assertFalse(already_tagged["should_release"])


if __name__ == "__main__":
    unittest.main()
