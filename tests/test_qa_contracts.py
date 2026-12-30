"""QA Static Contract Test Suite for FeurTok GitHub Actions Release Workflow.

Verifies Acceptance Criteria AC-01..AC-06 and Edge Cases EC-01..EC-05 defined in
PRD.md and ARCHITECTURE.md using Python 3 standard library only (zero external
pip dependencies, with optional PyYAML syntax verification when installed).
"""

from __future__ import annotations

import importlib.util
import re
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
RELEASE_WORKFLOW = ROOT / ".github" / "workflows" / "release.yml"
BUILD_WORKFLOW = ROOT / ".github" / "workflows" / "build.yml"
RELEASE_NOTES_CONFIG = ROOT / ".github" / "release.yml"
RESOLVE_SCRIPT = ROOT / ".github" / "scripts" / "resolve_release.py"
CHANGELOG_SCRIPT = ROOT / ".github" / "scripts" / "generate_changelog.py"
GRADLE_FILE = ROOT / "app" / "build.gradle.kts"
UPDATE_CHECKER_FILE = (
    ROOT / "app" / "src" / "main" / "java" / "com" / "feurtok" / "app" / "update" / "UpdateChecker.kt"
)
README_FILE = ROOT / "README.md"


def _load_module(name: str, path: Path):
    spec = importlib.util.spec_from_file_location(name, path)
    assert spec and spec.loader, f"Unable to load module {name} from {path}"
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def _update_checker_parse_semver(raw: str) -> list[int]:
    """Mirror of UpdateChecker.kt parseSemver() for compatibility verification."""
    clean = raw.strip()
    if clean.startswith(("v", "V")):
        clean = clean[1:]
    clean = clean.split("-", 1)[0]
    parts: list[int] = []
    for token in clean.split("."):
        try:
            parts.append(int(token))
        except ValueError:
            parts.append(0)
    return parts


def _update_checker_is_newer(remote_tag: str, local_version: str) -> bool:
    """Mirror of UpdateChecker.kt isNewerVersion()."""
    remote_parts = _update_checker_parse_semver(remote_tag)
    local_parts = _update_checker_parse_semver(local_version)
    length = max(len(remote_parts), len(local_parts))
    for idx in range(length):
        r = remote_parts[idx] if idx < len(remote_parts) else 0
        l = local_parts[idx] if idx < len(local_parts) else 0
        if r != l:
            return r > l
    return False


class TestQAReleaseWorkflowContracts(unittest.TestCase):
    """Comprehensive QA verification for AC-01..AC-06 and EC-01..EC-05."""

    @classmethod
    def setUpClass(cls) -> None:
        cls.release_yml = RELEASE_WORKFLOW.read_text(encoding="utf-8")
        cls.build_yml = BUILD_WORKFLOW.read_text(encoding="utf-8")
        cls.release_cfg = RELEASE_NOTES_CONFIG.read_text(encoding="utf-8")
        cls.gradle = GRADLE_FILE.read_text(encoding="utf-8")
        cls.update_checker = UPDATE_CHECKER_FILE.read_text(encoding="utf-8")
        cls.readme = README_FILE.read_text(encoding="utf-8")
        cls.resolver = _load_module("qa_resolve_release", RESOLVE_SCRIPT)
        cls.changelog = _load_module("qa_generate_changelog", CHANGELOG_SCRIPT)

    # ------------------------------------------------------------------
    # AC-01: Workflow YAML validity, triggers, and 2-job architecture
    # ------------------------------------------------------------------
    def test_ac01_workflow_syntax_triggers_and_jobs(self) -> None:
        self.assertNotIn("\t", self.release_yml, "YAML must not contain tab indentation")
        self.assertNotIn("\t", self.build_yml, "YAML must not contain tab indentation")
        self.assertNotIn("\t", self.release_cfg, "YAML must not contain tab indentation")

        try:
            import yaml  # type: ignore

            parsed = yaml.safe_load(self.release_yml)
            self.assertIsInstance(parsed, dict)
            on_block = parsed.get("on", parsed.get(True, {}))
            self.assertIn("push", on_block)
            self.assertIn("v*", on_block["push"]["tags"])
            self.assertEqual(set(on_block["push"]["branches"]), {"main", "master"})
            self.assertIn("workflow_dispatch", on_block)
            dispatch_inputs = on_block["workflow_dispatch"].get("inputs", {})
            self.assertIn("tag", dispatch_inputs)
            self.assertIn("prerelease", dispatch_inputs)
            self.assertFalse(dispatch_inputs["tag"].get("required", True))
            self.assertFalse(dispatch_inputs["prerelease"].get("required", True))

            jobs = parsed.get("jobs", {})
            self.assertIn("prepare", jobs)
            self.assertIn("release", jobs)
            self.assertEqual(jobs["release"].get("needs"), "prepare")
            self.assertIn("should_release == 'true'", str(jobs["release"].get("if", "")))
        except ImportError:
            self.assertIn("tags:", self.release_yml)
            self.assertIn("'v*'", self.release_yml)
            self.assertIn("branches:", self.release_yml)
            self.assertIn("- main", self.release_yml)
            self.assertIn("- master", self.release_yml)
            self.assertIn("workflow_dispatch:", self.release_yml)
            self.assertIn("needs: prepare", self.release_yml)
            self.assertIn("needs.prepare.outputs.should_release == 'true'", self.release_yml)

    # ------------------------------------------------------------------
    # AC-02: Full git history checkout (fetch-depth: 0) in every job
    # ------------------------------------------------------------------
    def test_ac02_every_checkout_uses_fetch_depth_zero(self) -> None:
        try:
            import yaml  # type: ignore

            parsed = yaml.safe_load(self.release_yml)
            checkout_steps = [
                step
                for job in parsed.get("jobs", {}).values()
                for step in job.get("steps", [])
                if str(step.get("uses", "")).startswith("actions/checkout@")
            ]
            self.assertGreaterEqual(
                len(checkout_steps), 2, "Expected checkout in both prepare and release jobs"
            )
            for step in checkout_steps:
                self.assertEqual(
                    (step.get("with") or {}).get("fetch-depth"),
                    0,
                    f"Checkout step must set fetch-depth: 0, got: {step}",
                )
        except ImportError:
            lines = self.release_yml.splitlines()
            checkout_indices = [
                idx for idx, line in enumerate(lines) if "actions/checkout@" in line
            ]
            self.assertGreaterEqual(
                len(checkout_indices), 2, "Expected checkout in both prepare and release jobs"
            )
            for idx in checkout_indices:
                window = "\n".join(lines[idx : idx + 4])
                self.assertIn("with:", window)
                self.assertIn("fetch-depth: 0", window)

    # ------------------------------------------------------------------
    # AC-03: .github/release.yml categories & changelog rendering + UX
    # ------------------------------------------------------------------
    def test_ac03_release_config_categories_and_exclusions(self) -> None:
        for expected in (
            "ignore-for-release",
            "dependabot",
            "renovate",
            "🚀 Features",
            "🐛 Bug Fixes",
            "🔧 CI/CD & Maintenance",
            "📚 Documentation",
            "✨ Other Changes",
            '"*"',
        ):
            self.assertIn(expected, self.release_cfg)

    def test_ac03_changelog_categorization_and_update_checker_400_char_window(self) -> None:
        commits = [
            {"sha": "1111111aaaa", "subject": "feat(ci): add PR merge release trigger", "author": "alice"},
            {"sha": "2222222bbbb", "subject": "fix!: prevent duplicate tag failure", "author": "bob"},
            {"sha": "3333333cccc", "subject": "ci: integrate unittest in build.yml", "author": "carol"},
            {"sha": "4444444dddd", "subject": "chore: bump action version", "author": "dave"},
            {"sha": "5555555eeee", "subject": "docs: document keystore secrets", "author": "erin"},
            {"sha": "6666666ffff", "subject": "Update gradle wrapper properties", "author": "frank"},
        ]
        grouped = self.changelog.categorize_commits(commits)
        self.assertEqual(len(grouped["Features"]), 1)
        self.assertEqual(len(grouped["Bug Fixes"]), 1)
        self.assertEqual(len(grouped["CI/CD & Maintenance"]), 2)
        self.assertEqual(len(grouped["Documentation"]), 1)
        self.assertEqual(len(grouped["Other Changes"]), 1)

        md = self.changelog.render_changelog(
            tag="v0.1.6",
            previous_tag="v0.1.5",
            commits=commits,
            repo="owner/FeurTok",
            apk_filename="FeurTok-v0.1.6.apk",
            sha256_value="a" * 64,
            signing_status="Signed with release keystore",
            pr_info={
                "number": "88",
                "title": "Add automated APK release on PR merge",
                "author": "alice",
                "url": "https://github.com/owner/FeurTok/pull/88",
            },
        )
        # UpdateChecker.kt displays release.notes.trim().take(400)
        self.assertIn(".take(400)", self.update_checker)
        preview_400 = md.strip()[:400]
        self.assertIn("# FeurTok v0.1.6", preview_400)
        self.assertIn("#88", preview_400)
        self.assertIn("Add automated APK release on PR merge", preview_400)

        # Full changelog sections & artifact integrity metadata
        self.assertIn("## 🚀 Features", md)
        self.assertIn("## 🐛 Bug Fixes", md)
        self.assertIn("## 🔧 CI/CD & Maintenance", md)
        self.assertIn("## 📚 Documentation", md)
        self.assertIn("## ✨ Other Changes", md)
        self.assertIn("`FeurTok-v0.1.6.apk`", md)
        self.assertIn("`FeurTok-v0.1.6.apk.sha256`", md)
        self.assertIn("a" * 64, md)
        self.assertIn("Signed with release keystore", md)
        self.assertIn("https://github.com/owner/FeurTok/compare/v0.1.5...v0.1.6", md)

    def test_ac03_read_sha256_digest_and_end_to_end_temp_file_render(self) -> None:
        with tempfile.TemporaryDirectory() as tmpdir:
            tmp = Path(tmpdir)
            sha_file = tmp / "FeurTok-v0.1.6.apk.sha256"
            digest = "0123456789abcdef" * 4
            sha_file.write_text(f"{digest}  FeurTok-v0.1.6.apk\n", encoding="utf-8")
            self.assertEqual(self.changelog.read_sha256_digest(str(sha_file)), digest)

            empty_sha = tmp / "empty.sha256"
            empty_sha.write_text("   \n", encoding="utf-8")
            self.assertEqual(self.changelog.read_sha256_digest(str(empty_sha)), "unavailable")

    # ------------------------------------------------------------------
    # AC-04: SemVer resolution, UpdateChecker.kt compatibility, dispatch
    # ------------------------------------------------------------------
    def test_ac04_semver_resolution_and_update_checker_compatibility(self) -> None:
        gradle_ver = self.resolver.parse_gradle_version(self.gradle)
        self.assertEqual(gradle_ver, (0, 1, 5))
        local_version = ".".join(str(x) for x in gradle_ver)

        # When v0.1.5 already exists, auto-bumped tag must be strictly newer for UpdateChecker.kt
        next_tag = self.resolver.compute_next_tag(gradle_ver, ["v0.1.4", "v0.1.5"])
        self.assertEqual(next_tag, "v0.1.6")
        self.assertIsNotNone(self.resolver.SEMVER_TAG_RE.match(next_tag))
        self.assertTrue(_update_checker_is_newer(next_tag, local_version))

        # When maintainer bumps versionName in PR to 0.2.0, resolver honors 0.2.0
        minor_tag = self.resolver.compute_next_tag((0, 2, 0), ["v0.1.5"])
        self.assertEqual(minor_tag, "v0.2.0")
        self.assertTrue(_update_checker_is_newer(minor_tag, local_version))

        # Invalid gradle content raises ValueError
        with self.assertRaises(ValueError):
            self.resolver.parse_gradle_version('defaultConfig { versionCode = 1 }')

    def test_ac04_tag_push_and_workflow_dispatch_resolution(self) -> None:
        # Tag push stable
        tag_stable = self.resolver.resolve_release_context(
            event_name="push",
            ref="refs/tags/v0.2.0",
            gradle_version=(0, 2, 0),
            existing_tags=["v0.1.5", "v0.2.0"],
        )
        self.assertTrue(tag_stable["should_release"])
        self.assertEqual(tag_stable["tag"], "v0.2.0")
        self.assertFalse(tag_stable["create_tag"])
        self.assertEqual(tag_stable["previous_tag"], "v0.1.5")
        self.assertFalse(tag_stable["is_prerelease"])

        # Tag push prerelease
        tag_rc = self.resolver.resolve_release_context(
            event_name="push",
            ref="refs/tags/v0.2.0-rc.1",
            gradle_version=(0, 2, 0),
            existing_tags=["v0.1.5", "v0.2.0-rc.1"],
        )
        self.assertTrue(tag_rc["should_release"])
        self.assertTrue(tag_rc["is_prerelease"])
        self.assertFalse(tag_rc["create_tag"])

        # Invalid tag push rejected
        with self.assertRaises(ValueError):
            self.resolver.resolve_release_context(
                event_name="push",
                ref="refs/tags/release-2026-12-31",
                gradle_version=(0, 1, 5),
                existing_tags=[],
            )

        # Manual workflow_dispatch with explicit new prerelease tag
        manual_rc = self.resolver.resolve_release_context(
            event_name="workflow_dispatch",
            ref="refs/heads/main",
            gradle_version=(0, 1, 5),
            existing_tags=["v0.1.5"],
            input_tag="v0.2.0-beta.1",
            input_prerelease=False,
        )
        self.assertTrue(manual_rc["should_release"])
        self.assertEqual(manual_rc["tag"], "v0.2.0-beta.1")
        self.assertTrue(manual_rc["create_tag"])
        self.assertTrue(manual_rc["is_prerelease"])

        # Manual workflow_dispatch with blank tag auto-resolves next patch
        manual_auto = self.resolver.resolve_release_context(
            event_name="workflow_dispatch",
            ref="refs/heads/main",
            gradle_version=(0, 1, 5),
            existing_tags=["v0.1.5"],
            input_tag="",
            input_prerelease=True,
        )
        self.assertTrue(manual_auto["should_release"])
        self.assertEqual(manual_auto["tag"], "v0.1.6")
        self.assertTrue(manual_auto["create_tag"])
        self.assertTrue(manual_auto["is_prerelease"])

        # Manual workflow_dispatch with invalid tag raises ValueError
        with self.assertRaises(ValueError):
            self.resolver.resolve_release_context(
                event_name="workflow_dispatch",
                ref="refs/heads/main",
                gradle_version=(0, 1, 5),
                existing_tags=[],
                input_tag="invalid-tag",
            )

    def test_ac04_github_output_writer_sanitization(self) -> None:
        with tempfile.TemporaryDirectory() as tmpdir:
            out_path = Path(tmpdir) / "github_output.txt"
            self.resolver.write_github_outputs(
                {
                    "should_release": True,
                    "create_tag": False,
                    "pr_title": "Fix line1\nline2\rline3",
                },
                str(out_path),
            )
            content = out_path.read_text(encoding="utf-8")
            self.assertIn("should_release=true\n", content)
            self.assertIn("create_tag=false\n", content)
            self.assertIn("pr_title=Fix line1 line2 line3\n", content)

    # ------------------------------------------------------------------
    # AC-05: Pipeline gate order, static tests in build & release, artifacts
    # ------------------------------------------------------------------
    def test_ac05_ci_and_release_step_ordering_and_artifacts(self) -> None:
        # build.yml runs static contract tests before Android unit tests
        idx_build_static = self.build_yml.index("python3 -m unittest discover -s tests -v")
        idx_build_unit = self.build_yml.index("./gradlew testDebugUnitTest")
        idx_build_apk = self.build_yml.index("./gradlew assembleDebug")
        self.assertTrue(idx_build_static < idx_build_unit < idx_build_apk)

        # release.yml runs static tests, unit tests, keystore, assembleRelease, sha256, changelog, tag, publish
        idx_rel_static = self.release_yml.index("python3 -m unittest discover -s tests -v")
        idx_rel_unit = self.release_yml.index("./gradlew testDebugUnitTest --stacktrace")
        idx_rel_keystore = self.release_yml.index("Decode release keystore (optional)")
        idx_rel_assemble = self.release_yml.index(
            "./gradlew assembleRelease -Pfeurtok.repo=${{ github.repository }} --stacktrace"
        )
        idx_rel_sha = self.release_yml.index('sha256sum "FeurTok-${TAG}.apk" > "FeurTok-${TAG}.apk.sha256"')
        idx_rel_changelog = self.release_yml.index("python3 .github/scripts/generate_changelog.py")
        idx_rel_tag = self.release_yml.index('git tag -a "$TAG"')
        idx_rel_push_tag = self.release_yml.index('git push origin "refs/tags/$TAG"')
        idx_rel_publish = self.release_yml.index("uses: softprops/action-gh-release@v2")

        self.assertTrue(
            idx_rel_static
            < idx_rel_unit
            < idx_rel_keystore
            < idx_rel_assemble
            < idx_rel_sha
            < idx_rel_changelog
            < idx_rel_tag
            < idx_rel_push_tag
            < idx_rel_publish
        )
        self.assertIn("body_path: release-notes.md", self.release_yml)
        self.assertIn("FeurTok-${{ needs.prepare.outputs.tag }}.apk", self.release_yml)
        self.assertIn("FeurTok-${{ needs.prepare.outputs.tag }}.apk.sha256", self.release_yml)
        self.assertIn("if: needs.prepare.outputs.create_tag == 'true'", self.release_yml)

    # ------------------------------------------------------------------
    # AC-06: Least-privilege permissions, concurrency, README documentation
    # ------------------------------------------------------------------
    def test_ac06_permissions_concurrency_and_readme_documentation(self) -> None:
        self.assertIn("permissions:", self.release_yml)
        self.assertIn("contents: write", self.release_yml)
        self.assertIn("pull-requests: read", self.release_yml)
        self.assertIn("concurrency:", self.release_yml)
        self.assertIn("group: release-feurtok", self.release_yml)
        self.assertIn("cancel-in-progress: false", self.release_yml)

        for doc_token in (
            ".github/workflows/release.yml",
            "git tag -a",
            "Pull Request",
            "workflow_dispatch",
            "FEURTOK_KEYSTORE_BASE64",
            "FEURTOK_KEYSTORE_PASS",
            "FEURTOK_KEY_ALIAS",
            "FEURTOK_KEY_PASS",
            "debug signing",
        ):
            self.assertIn(doc_token, self.readme, f"README.md missing documentation token: {doc_token}")

    # ------------------------------------------------------------------
    # EC-01: Unmerged PR, wrong target branch, direct push, unsupported event
    # ------------------------------------------------------------------
    def test_ec01_unmerged_pr_wrong_branch_and_direct_push_blocked(self) -> None:
        # Unmerged closed PR
        unmerged = self.resolver.resolve_release_context(
            event_name="push",
            ref="refs/heads/main",
            gradle_version=(0, 1, 5),
            existing_tags=["v0.1.5"],
            pulls_payload=[
                {"number": 10, "title": "Closed PR", "merged": False, "merged_at": None, "base": {"ref": "main"}}
            ],
        )
        self.assertFalse(unmerged["should_release"])

        # PR merged into a different branch (not main)
        wrong_branch = self.resolver.resolve_release_context(
            event_name="push",
            ref="refs/heads/main",
            gradle_version=(0, 1, 5),
            existing_tags=["v0.1.5"],
            pulls_payload=[
                {
                    "number": 11,
                    "title": "Merged to develop",
                    "merged": True,
                    "merged_at": "2026-12-31T00:00:00Z",
                    "base": {"ref": "develop"},
                }
            ],
        )
        self.assertFalse(wrong_branch["should_release"])

        # Direct commit push without PR
        direct = self.resolver.resolve_release_context(
            event_name="push",
            ref="refs/heads/master",
            gradle_version=(0, 1, 5),
            existing_tags=["v0.1.5"],
            pulls_payload=[],
        )
        self.assertFalse(direct["should_release"])

        # Unsupported event
        unsupported = self.resolver.resolve_release_context(
            event_name="pull_request",
            ref="refs/pull/12/merge",
            gradle_version=(0, 1, 5),
            existing_tags=[],
        )
        self.assertFalse(unsupported["should_release"])

    # ------------------------------------------------------------------
    # EC-02: Duplicate tag auto-bumps patch deterministically
    # ------------------------------------------------------------------
    def test_ec02_duplicate_tag_and_ahead_tags_auto_increment_patch(self) -> None:
        # Exact duplicate of gradle versionName
        res = self.resolver.resolve_release_context(
            event_name="push",
            ref="refs/heads/main",
            gradle_version=(0, 1, 5),
            existing_tags=["v0.1.4", "v0.1.5", "v0.2.0-rc.1", "non-semver-tag"],
            pulls_payload=[
                {
                    "number": 21,
                    "title": "Fix scroll guard",
                    "merged_at": "2026-12-31T01:00:00Z",
                    "base": {"ref": "main"},
                    "user": {"login": "fork-dev"},
                    "html_url": "https://github.com/owner/FeurTok/pull/21",
                }
            ],
        )
        self.assertTrue(res["should_release"])
        self.assertEqual(res["tag"], "v0.1.6")
        self.assertEqual(res["previous_tag"], "v0.1.5")
        self.assertTrue(res["create_tag"])
        self.assertEqual(res["pr_number"], "21")
        self.assertEqual(res["pr_author"], "fork-dev")

        # Existing tags already ahead of gradle versionName (e.g. multiple PR merges without versionName bump)
        ahead_tag = self.resolver.compute_next_tag((0, 1, 5), ["v0.1.5", "v0.1.9"])
        self.assertEqual(ahead_tag, "v0.1.10")

    # ------------------------------------------------------------------
    # EC-03: First release without previous tag & empty commit fallback
    # ------------------------------------------------------------------
    def test_ec03_first_release_and_empty_commits_handled_safely(self) -> None:
        first_tag = self.resolver.compute_next_tag((0, 1, 5), [])
        self.assertEqual(first_tag, "v0.1.5")
        self.assertIsNone(self.resolver.find_previous_tag([], current_tag="v0.1.5"))

        md_first = self.changelog.render_changelog(
            tag="v0.1.5",
            previous_tag=None,
            commits=[],
            repo="owner/FeurTok",
            apk_filename="FeurTok-v0.1.5.apk",
            sha256_value="deadbeef",
            signing_status="Debug-signed fallback (no release keystore configured)",
        )
        self.assertIn("# FeurTok v0.1.5", md_first)
        self.assertIn("Maintenance and build release.", md_first)
        self.assertNotIn("/compare/", md_first)

    # ------------------------------------------------------------------
    # EC-04: Optional keystore fallback & zero secret leakage
    # ------------------------------------------------------------------
    def test_ec04_keystore_fallback_and_no_secret_leakage(self) -> None:
        self.assertIn('if [ -n "$FEURTOK_KEYSTORE_BASE64" ]; then', self.release_yml)
        self.assertIn(
            "SIGNING_STATUS=Debug-signed fallback (no release keystore configured)",
            self.release_yml,
        )
        self.assertIn("SIGNING_STATUS=Signed with release keystore", self.release_yml)

        # Ensure secrets are never printed to stdout/GITHUB_ENV
        self.assertIsNone(re.search(r"echo\s+.*FEURTOK_KEYSTORE_PASS", self.release_yml))
        self.assertIsNone(re.search(r"echo\s+.*FEURTOK_KEY_PASS", self.release_yml))
        self.assertIsNone(re.search(r"echo\s+.*FEURTOK_KEY_ALIAS", self.release_yml))

    # ------------------------------------------------------------------
    # EC-05: No double-release, no infinite loop, safe fork PR handling
    # ------------------------------------------------------------------
    def test_ec05_no_double_release_and_fork_pr_security(self) -> None:
        # No pull_request_target anywhere in workflows
        self.assertNotIn("pull_request_target", self.release_yml)
        self.assertNotIn("pull_request_target", self.build_yml)

        # Uses GITHUB_TOKEN (not a custom PAT) so pushing tag does not re-trigger on.push.tags
        self.assertIn("secrets.GITHUB_TOKEN", self.release_yml)
        self.assertNotIn("PAT_TOKEN", self.release_yml)

        # Commit already tagged on HEAD skips release
        already_tagged = self.resolver.resolve_release_context(
            event_name="push",
            ref="refs/heads/main",
            gradle_version=(0, 1, 5),
            existing_tags=["v0.1.5"],
            head_tags=["v0.1.5"],
            pulls_payload=[
                {
                    "number": 30,
                    "title": "Already tagged commit",
                    "merged_at": "2026-12-31T02:00:00Z",
                    "base": {"ref": "main"},
                }
            ],
        )
        self.assertFalse(already_tagged["should_release"])
        self.assertIn("already tagged", already_tagged["reason"].lower())


if __name__ == "__main__":
    unittest.main()
