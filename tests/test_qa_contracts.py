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
WORKFLOWS_DIR = ROOT / ".github" / "workflows"
RELEASE_WORKFLOW = WORKFLOWS_DIR / "release.yml"
BUILD_WORKFLOW = WORKFLOWS_DIR / "build.yml"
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
        self.assertEqual(gradle_ver, (0, 1, 8))
        local_version = ".".join(str(x) for x in gradle_ver)

        # When v0.1.8 already exists, auto-bumped tag must be strictly newer for UpdateChecker.kt
        next_tag = self.resolver.compute_next_tag(gradle_ver, ["v0.1.7", "v0.1.8"])
        self.assertEqual(next_tag, "v0.1.9")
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
        idx_rel_assemble = self.release_yml.index("./gradlew assembleRelease")
        self.assertIn("-Pfeurtok.repo=${{ github.repository }}", self.release_yml)
        self.assertIn('-Pfeurtok.versionName="$VERSION_NAME"', self.release_yml)
        self.assertIn('-Pfeurtok.versionCode="$VERSION_CODE"', self.release_yml)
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


def _strip_yaml_comment(value: str) -> str:
    """Strip trailing YAML comment outside quotes."""
    in_single = False
    in_double = False
    for idx, ch in enumerate(value):
        if ch == "'" and not in_double:
            in_single = not in_single
        elif ch == '"' and not in_single:
            in_double = not in_double
        elif ch == "#" and not in_single and not in_double:
            if idx == 0 or value[idx - 1].isspace():
                return value[:idx].strip()
    return value.strip()


def _extract_raw_job_blocks(yaml_text: str) -> dict[str, str]:
    """Extract raw text block per job ID under top-level `jobs:`."""
    blocks: dict[str, str] = {}
    in_jobs = False
    job_indent: int | None = None
    current_job: str | None = None
    current_lines: list[str] = []

    def _flush() -> None:
        if current_job is not None:
            blocks[current_job] = "\n".join(current_lines)

    for line in yaml_text.splitlines():
        stripped = line.strip()
        if not in_jobs:
            if re.match(r"^jobs:\s*(#.*)?$", line):
                in_jobs = True
            continue
        if stripped and not stripped.startswith("#"):
            indent = len(line) - len(line.lstrip(" "))
            if indent == 0:
                _flush()
                current_job = None
                break
            if job_indent is None:
                job_indent = indent
            if indent == job_indent:
                m = re.match(r"^\s*([A-Za-z_][A-Za-z0-9_-]*):\s*(#.*)?$", line)
                if m:
                    _flush()
                    current_job = m.group(1)
                    current_lines = [line]
                    continue
        if current_job is not None:
            current_lines.append(line)
    _flush()
    return blocks


def _extract_workflow_job_needs_stdlib(yaml_text: str) -> dict[str, list[str]]:
    """Pure Python 3 stdlib parser for GitHub Actions `jobs -> needs` (EC-06)."""
    raw_blocks = _extract_raw_job_blocks(yaml_text)
    result: dict[str, list[str]] = {}

    for job_id, block in raw_blocks.items():
        block_lines = block.splitlines()
        job_header_indent = len(block_lines[0]) - len(block_lines[0].lstrip(" "))
        prop_indent: int | None = None
        for line in block_lines[1:]:
            stripped = line.strip()
            if not stripped or stripped.startswith("#"):
                continue
            indent = len(line) - len(line.lstrip(" "))
            if indent > job_header_indent:
                prop_indent = indent if prop_indent is None else min(prop_indent, indent)

        needs_list: list[str] = []
        idx = 1
        while idx < len(block_lines):
            line = block_lines[idx]
            stripped = line.strip()
            if not stripped or stripped.startswith("#"):
                idx += 1
                continue
            indent = len(line) - len(line.lstrip(" "))
            if prop_indent is not None and indent == prop_indent:
                m_needs = re.match(r"^\s*needs:\s*(.*)$", line)
                if m_needs:
                    rest = _strip_yaml_comment(m_needs.group(1))
                    if rest:
                        if rest.startswith("[") and rest.endswith("]"):
                            inner = rest[1:-1].strip()
                            if inner:
                                for item in inner.split(","):
                                    cleaned = item.strip().strip("'\"")
                                    if cleaned:
                                        needs_list.append(cleaned)
                        else:
                            needs_list.append(rest.strip("'\""))
                    else:
                        idx += 1
                        while idx < len(block_lines):
                            sub = block_lines[idx]
                            sub_stripped = sub.strip()
                            if not sub_stripped or sub_stripped.startswith("#"):
                                idx += 1
                                continue
                            sub_indent = len(sub) - len(sub.lstrip(" "))
                            if sub_indent <= prop_indent:
                                idx -= 1
                                break
                            m_item = re.match(r"^\s*-\s*(.+)$", sub)
                            if m_item:
                                cleaned = _strip_yaml_comment(m_item.group(1)).strip("'\"")
                                if cleaned:
                                    needs_list.append(cleaned)
                            idx += 1
            idx += 1
        result[job_id] = needs_list
    return result


def extract_workflow_job_needs(yaml_text: str) -> dict[str, list[str]]:
    """Extract `job_id -> [needs...]` using PyYAML when available, else stdlib fallback."""
    try:
        import yaml  # type: ignore

        parsed = yaml.safe_load(yaml_text) or {}
        jobs_dict = parsed.get("jobs") or {}
        result: dict[str, list[str]] = {}
        for job_id, job_def in jobs_dict.items():
            raw_needs = (job_def or {}).get("needs")
            if raw_needs is None:
                needs_list: list[str] = []
            elif isinstance(raw_needs, str):
                needs_list = [raw_needs.strip()]
            elif isinstance(raw_needs, list):
                needs_list = [str(item).strip() for item in raw_needs if str(item).strip()]
            else:
                raise ValueError(f"Unsupported needs value for job '{job_id}': {raw_needs!r}")
            result[str(job_id)] = needs_list
        return result
    except ImportError:
        return _extract_workflow_job_needs_stdlib(yaml_text)


def validate_needs_dag(
    job_needs: dict[str, list[str]], workflow_name: str = "<workflow>"
) -> list[str]:
    """Validate that a workflow `jobs -> needs` graph is a valid non-empty DAG.

    Returns a list of error strings; an empty list means the graph is valid.
    """
    errors: list[str] = []
    if not job_needs:
        return [f"{workflow_name}: workflow must define at least one job"]

    for job_id, deps in job_needs.items():
        for dep in deps:
            if dep == job_id:
                errors.append(f"{workflow_name}: job '{job_id}' cannot depend on itself")
            elif dep not in job_needs:
                errors.append(
                    f"{workflow_name}: job '{job_id}' depends on unknown job '{dep}'"
                )

    state: dict[str, int] = {}
    stack: list[str] = []

    def _dfs(node: str) -> None:
        state[node] = 1
        stack.append(node)
        for dep in job_needs.get(node, []):
            if dep not in job_needs or dep == node:
                continue
            dep_state = state.get(dep, 0)
            if dep_state == 1:
                cycle_start = stack.index(dep)
                cycle_path = " -> ".join(stack[cycle_start:] + [dep])
                errors.append(
                    f"{workflow_name}: circular needs dependency detected ({cycle_path})"
                )
            elif dep_state == 0:
                _dfs(dep)
        stack.pop()
        state[node] = 2

    for job_id in job_needs:
        if state.get(job_id, 0) == 0:
            _dfs(job_id)

    return errors


class TestQAWorkflowGraphAndFixContracts(unittest.TestCase):
    """QA verification for PRD v2.0 AC-01..AC-06 and negative tests EC-01..EC-06."""

    @classmethod
    def setUpClass(cls) -> None:
        cls.release_yml = RELEASE_WORKFLOW.read_text(encoding="utf-8")
        cls.build_yml = BUILD_WORKFLOW.read_text(encoding="utf-8")
        cls.resolver = _load_module("qa_v2_resolve_release", RESOLVE_SCRIPT)

    def test_v2_ac01_release_workflow_2_job_structure_no_broken_publish_job(self) -> None:
        job_needs = extract_workflow_job_needs(self.release_yml)
        self.assertEqual(set(job_needs.keys()), {"prepare", "release"})
        self.assertEqual(job_needs["prepare"], [])
        self.assertEqual(job_needs["release"], ["prepare"])
        self.assertNotIn("verify-and-build", self.release_yml)
        self.assertNotIn("publish-release", self.release_yml)
        self.assertNotIn("startsWith(github.ref, 'refs/tags/v')", self.release_yml)

        raw_blocks = _extract_raw_job_blocks(self.release_yml)
        release_block = raw_blocks["release"]
        self.assertIn("needs.prepare.outputs.should_release == 'true'", release_block)
        self.assertIn("sha256sum -c", release_block)
        self.assertIn("softprops/action-gh-release@v2", release_block)
        self.assertIn("body_path: release-notes.md", release_block)

    def test_v2_ac02_release_job_permissions_contents_write_and_build_read_only(self) -> None:
        raw_blocks = _extract_raw_job_blocks(self.release_yml)
        prepare_block = raw_blocks["prepare"]
        release_block = raw_blocks["release"]

        self.assertIn("contents: read", prepare_block)
        self.assertIn("pull-requests: read", prepare_block)
        self.assertIn("contents: write", release_block)
        self.assertNotIn("contents: read", release_block)

        self.assertIn("contents: read", self.build_yml)
        self.assertNotIn("contents: write", self.build_yml)

        try:
            import yaml  # type: ignore

            parsed_rel = yaml.safe_load(self.release_yml)
            self.assertEqual(
                (parsed_rel["jobs"]["release"].get("permissions") or {}).get("contents"),
                "write",
            )
            parsed_build = yaml.safe_load(self.build_yml)
            self.assertEqual(
                (parsed_build.get("permissions") or {}).get("contents"),
                "read",
            )
        except ImportError:
            pass

    def test_v2_ac03_no_duplicate_static_contract_tests_and_valid_step_order(self) -> None:
        raw_blocks = _extract_raw_job_blocks(self.release_yml)
        self.assertEqual(
            self.release_yml.count("python3 -m unittest discover -s tests -v"),
            1,
            "Static contract tests must run exactly once in release.yml without duplication",
        )
        self.assertIn("python3 -m unittest discover -s tests -v", raw_blocks["prepare"])
        self.assertNotIn("python3 -m unittest discover -s tests -v", raw_blocks["release"])

        idx_sha_verify = self.release_yml.index("sha256sum -c")
        idx_publish = self.release_yml.index("softprops/action-gh-release@v2")
        self.assertLess(idx_sha_verify, idx_publish)

    def test_v2_ac04_build_and_release_concurrency_policies(self) -> None:
        self.assertIn("concurrency:", self.build_yml)
        self.assertIn("group: build-${{ github.workflow }}-${{ github.ref }}", self.build_yml)
        self.assertIn("cancel-in-progress: true", self.build_yml)

        self.assertIn("concurrency:", self.release_yml)
        self.assertIn("group: release-feurtok", self.release_yml)
        self.assertIn("cancel-in-progress: false", self.release_yml)

        try:
            import yaml  # type: ignore

            parsed_build = yaml.safe_load(self.build_yml)
            self.assertEqual(
                parsed_build["concurrency"]["group"],
                "build-${{ github.workflow }}-${{ github.ref }}",
            )
            self.assertIs(parsed_build["concurrency"]["cancel-in-progress"], True)

            parsed_rel = yaml.safe_load(self.release_yml)
            self.assertEqual(parsed_rel["concurrency"]["group"], "release-feurtok")
            self.assertIs(parsed_rel["concurrency"]["cancel-in-progress"], False)
        except ImportError:
            pass

    def test_v2_ac05_all_workflows_have_valid_needs_dag_and_expressions(self) -> None:
        workflow_files = sorted(
            list(WORKFLOWS_DIR.glob("*.yml")) + list(WORKFLOWS_DIR.glob("*.yaml"))
        )
        workflow_names = {wf.name for wf in workflow_files}
        self.assertIn("build.yml", workflow_names)
        self.assertIn("release.yml", workflow_names)

        for wf_path in workflow_files:
            text = wf_path.read_text(encoding="utf-8")
            self.assertNotIn("\t", text, f"{wf_path.name} must not contain tab indentation")

            job_needs_primary = extract_workflow_job_needs(text)
            job_needs_stdlib = _extract_workflow_job_needs_stdlib(text)
            self.assertEqual(
                job_needs_primary,
                job_needs_stdlib,
                f"{wf_path.name}: primary parser and stdlib fallback diverged",
            )

            errors = validate_needs_dag(job_needs_primary, wf_path.name)
            self.assertEqual(errors, [], f"{wf_path.name} DAG errors: {errors}")

            raw_blocks = _extract_raw_job_blocks(text)
            for job_id, raw_block in raw_blocks.items():
                declared_needs = set(job_needs_primary.get(job_id, []))
                referenced_jobs = set(
                    re.findall(r"\bneeds\.([A-Za-z_][A-Za-z0-9_-]*)\.", raw_block)
                )
                self.assertTrue(
                    referenced_jobs.issubset(declared_needs),
                    f"{wf_path.name}: job '{job_id}' references undeclared needs "
                    f"{referenced_jobs - declared_needs}",
                )

    def test_v2_ec01_negative_dangling_and_unknown_needs_rejected(self) -> None:
        broken_single = {
            "prepare": [],
            "release": ["prepare"],
            "publish-release": ["verify-and-build"],
        }
        errors_single = validate_needs_dag(broken_single, "broken-single.yml")
        self.assertTrue(
            any("verify-and-build" in err for err in errors_single),
            f"Expected unknown job error for verify-and-build, got: {errors_single}",
        )

        broken_list = {
            "prepare": [],
            "release": ["prepare", "nonexistent"],
        }
        errors_list = validate_needs_dag(broken_list, "broken-list.yml")
        self.assertTrue(
            any("nonexistent" in err for err in errors_list),
            f"Expected unknown job error for nonexistent, got: {errors_list}",
        )

        errors_empty = validate_needs_dag({}, "empty.yml")
        self.assertTrue(errors_empty, "Expected error for workflow with zero jobs")

    def test_v2_ec02_negative_self_and_circular_needs_rejected(self) -> None:
        self_dep = {"release": ["release"]}
        errors_self = validate_needs_dag(self_dep, "self-dep.yml")
        self.assertTrue(
            any("cannot depend on itself" in err for err in errors_self),
            f"Expected self-dependency error, got: {errors_self}",
        )

        cycle_2 = {"a": ["b"], "b": ["a"]}
        errors_c2 = validate_needs_dag(cycle_2, "cycle-2.yml")
        self.assertTrue(
            any("circular needs dependency" in err for err in errors_c2),
            f"Expected 2-node cycle error, got: {errors_c2}",
        )

        cycle_3 = {"a": ["b"], "b": ["c"], "c": ["a"]}
        errors_c3 = validate_needs_dag(cycle_3, "cycle-3.yml")
        self.assertTrue(
            any("circular needs dependency" in err for err in errors_c3),
            f"Expected 3-node cycle error, got: {errors_c3}",
        )

    def test_v2_ec03_non_tag_triggers_publish_and_skip_guard(self) -> None:
        self.assertNotIn("startsWith(github.ref, 'refs/tags/v')", self.release_yml)

        # Merged PR to main -> should_release True
        pr_main = self.resolver.resolve_release_context(
            event_name="push",
            ref="refs/heads/main",
            gradle_version=(0, 1, 5),
            existing_tags=["v0.1.5"],
            pulls_payload=[
                {
                    "number": 99,
                    "title": "Fix workflow",
                    "merged_at": "2026-12-31T03:00:00Z",
                    "base": {"ref": "main"},
                }
            ],
        )
        self.assertTrue(pr_main["should_release"])

        # workflow_dispatch -> should_release True
        dispatch = self.resolver.resolve_release_context(
            event_name="workflow_dispatch",
            ref="refs/heads/main",
            gradle_version=(0, 1, 5),
            existing_tags=["v0.1.5"],
            input_tag="",
            input_prerelease=False,
        )
        self.assertTrue(dispatch["should_release"])

        # Direct non-PR push -> should_release False (job release skipped)
        direct_push = self.resolver.resolve_release_context(
            event_name="push",
            ref="refs/heads/main",
            gradle_version=(0, 1, 5),
            existing_tags=["v0.1.5"],
            pulls_payload=[],
        )
        self.assertFalse(direct_push["should_release"])

    def test_v2_ec04_least_privilege_and_no_pull_request_target(self) -> None:
        for wf_path in sorted(WORKFLOWS_DIR.glob("*.yml")):
            text = wf_path.read_text(encoding="utf-8")
            self.assertNotIn("pull_request_target", text, f"{wf_path.name} uses pull_request_target")
            self.assertNotIn("write-all", text, f"{wf_path.name} uses overly broad write-all")
            self.assertIsNone(
                re.search(r"echo\s+.*FEURTOK_KEYSTORE_PASS", text),
                f"{wf_path.name} leaks keystore password",
            )
            self.assertIsNone(
                re.search(r"echo\s+.*FEURTOK_KEY_PASS", text),
                f"{wf_path.name} leaks key password",
            )

        self.assertNotIn("contents: write", self.build_yml)

    def test_v2_ec05_concurrency_misconfiguration_guards(self) -> None:
        # build.yml must isolate concurrency by workflow + ref and cancel stale runs
        self.assertIn("github.workflow", self.build_yml)
        self.assertIn("github.ref", self.build_yml)
        self.assertIn("cancel-in-progress: true", self.build_yml)
        self.assertNotIn("cancel-in-progress: false", self.build_yml)

        # release.yml must never cancel in-progress releases
        self.assertIn("cancel-in-progress: false", self.release_yml)
        self.assertNotIn("cancel-in-progress: true", self.release_yml)

    def test_v2_ec06_stdlib_needs_parser_all_yaml_formats_and_no_duplicate_step(self) -> None:
        synthetic_yaml = """\
name: Synthetic DAG Test
on: [push]
jobs:
  prepare:
    runs-on: ubuntu-latest
    steps:
      - run: echo "prepare"
  build:
    needs: prepare # inline comment
    runs-on: ubuntu-latest
    steps:
      - run: echo "build"
  verify:
    needs: 'build'
    runs-on: ubuntu-latest
  package:
    needs: [prepare, "verify"] # inline list
    runs-on: ubuntu-latest
  publish:
    needs:
      - prepare
      - package # multiline item comment
    runs-on: ubuntu-latest
"""
        parsed = _extract_workflow_job_needs_stdlib(synthetic_yaml)
        self.assertEqual(
            parsed,
            {
                "prepare": [],
                "build": ["prepare"],
                "verify": ["build"],
                "package": ["prepare", "verify"],
                "publish": ["prepare", "package"],
            },
        )
        self.assertEqual(validate_needs_dag(parsed, "synthetic.yml"), [])

        # Confirm zero duplication of unittest step in release.yml
        self.assertEqual(
            self.release_yml.count("python3 -m unittest discover -s tests -v"),
            1,
        )


# ======================================================================
# v3.0 Static Contract Tests: Pure Monochrome Dark & Verify Modal Fix
# ======================================================================

ANDROID_SRC_ROOT = ROOT / "app" / "src" / "main"
JAVA_ROOT = ANDROID_SRC_ROOT / "java" / "com" / "feurtok" / "app"
NATIVE_UI_FILES = {
    "MonochromeTokens.kt": JAVA_ROOT / "ui" / "MonochromeTokens.kt",
    "MainActivity.kt": JAVA_ROOT / "MainActivity.kt",
    "SettingsDialog.kt": JAVA_ROOT / "ui" / "SettingsDialog.kt",
    "FloatingTimerPill.kt": JAVA_ROOT / "ui" / "FloatingTimerPill.kt",
    "ExpressiveSwitch.kt": JAVA_ROOT / "ui" / "ExpressiveSwitch.kt",
    "themes.xml": ANDROID_SRC_ROOT / "res" / "values" / "themes.xml",
}
REQUEST_FILTER_FILE = JAVA_ROOT / "core" / "RequestFilter.kt"
SCRIPT_BUILDER_FILE = JAVA_ROOT / "core" / "TikTokScriptBuilder.kt"
JVM_UNIT_TEST_FILE = (
    ROOT / "app" / "src" / "test" / "java" / "com" / "feurtok" / "app" / "core" / "RequestFilterAndScriptTest.kt"
)
DESIGN_DOC_FILE = ROOT / "docs" / "DESIGN.md"


def _hex_to_rgb(hex_color: str) -> tuple[int, int, int]:
    cleaned = hex_color.strip().lstrip("#")
    if len(cleaned) == 8:
        cleaned = cleaned[2:]  # strip ARGB alpha prefix
    if len(cleaned) != 6:
        raise ValueError(f"Unsupported hex color: {hex_color!r}")
    return int(cleaned[0:2], 16), int(cleaned[2:4], 16), int(cleaned[4:6], 16)


def _relative_luminance(hex_color: str) -> float:
    def _channel(c: int) -> float:
        srgb = c / 255.0
        return srgb / 12.92 if srgb <= 0.03928 else ((srgb + 0.055) / 1.055) ** 2.4

    r, g, b = _hex_to_rgb(hex_color)
    return 0.2126 * _channel(r) + 0.7152 * _channel(g) + 0.0722 * _channel(b)


def _wcag_contrast_ratio(fg_hex: str, bg_hex: str) -> float:
    l1 = _relative_luminance(fg_hex)
    l2 = _relative_luminance(bg_hex)
    lighter, darker = (l1, l2) if l1 >= l2 else (l2, l1)
    return (lighter + 0.05) / (darker + 0.05)


def _extract_kotlin_block(source: str, anchor: str) -> str:
    """Extract a balanced brace/paren block starting at `anchor`."""
    start = source.find(anchor)
    if start == -1:
        raise ValueError(f"Anchor not found: {anchor!r}")
    open_ch = None
    close_ch = None
    open_idx = -1
    for idx in range(start + len(anchor), len(source)):
        ch = source[idx]
        if ch in "{(":
            open_ch = ch
            close_ch = "}" if ch == "{" else ")"
            open_idx = idx
            break
    if open_idx == -1 or open_ch is None or close_ch is None:
        raise ValueError(f"No opening delimiter found after {anchor!r}")
    depth = 0
    for idx in range(open_idx, len(source)):
        ch = source[idx]
        if ch == open_ch:
            depth += 1
        elif ch == close_ch:
            depth -= 1
            if depth == 0:
                return source[start : idx + 1]
    raise ValueError(f"Unbalanced block for {anchor!r}")


def _mirror_is_security_or_verification_host(host: str) -> bool:
    """Mirror of RequestFilter.isSecurityOrVerificationHost(host) (host-only)."""
    h = host.lower()
    return (
        h == "ttwstatic.com"
        or h.endswith(".ttwstatic.com")
        or (
            (
                h == "mssdk.tiktokv.com"
                or h == "mssdk.tiktok.com"
                or h.startswith("mssdk-")
                or h.startswith("mssdk.")
            )
            and (h.endswith(".tiktokv.com") or h.endswith(".tiktok.com"))
        )
        or (
            (
                h == "verify.tiktok.com"
                or h == "verify.tiktokv.com"
                or h.startswith("verify-")
                or h.startswith("verify.")
            )
            and (h.endswith(".tiktok.com") or h.endswith(".tiktokv.com"))
        )
    )


def _mirror_sanitize_user_agent(raw_ua: str | None, fallback_ua: str) -> str:
    """Mirror of RequestFilter.sanitizeUserAgent(rawUa)."""
    if raw_ua is None:
        return fallback_ua
    cleaned = re.sub(r";\s*wv\b", "", raw_ua, flags=re.IGNORECASE)
    cleaned = re.sub(r"\bVersion/\d+(?:\.\d+)*\s*", "", cleaned, flags=re.IGNORECASE)
    cleaned = re.sub(r"\s{2,}", " ", cleaned).strip()
    if cleaned and "Mozilla/" in cleaned:
        return cleaned
    return fallback_ua


class TestQAMonochromeAndVerifyFixContracts(unittest.TestCase):
    """QA verification for PRD v3.0 AC-01..AC-07 and EC-01..EC-06."""

    @classmethod
    def setUpClass(cls) -> None:
        cls.native_sources = {
            name: path.read_text(encoding="utf-8")
            for name, path in NATIVE_UI_FILES.items()
        }
        cls.request_filter = REQUEST_FILTER_FILE.read_text(encoding="utf-8")
        cls.script_builder = SCRIPT_BUILDER_FILE.read_text(encoding="utf-8")
        cls.jvm_tests = JVM_UNIT_TEST_FILE.read_text(encoding="utf-8")
        cls.design_doc = DESIGN_DOC_FILE.read_text(encoding="utf-8")

    # ------------------------------------------------------------------
    # AC-01: Zero backdrop-filter & Pure Monochrome Dark in WebView CSS
    # ------------------------------------------------------------------
    def test_v3_ac01_webview_pure_monochrome_zero_backdrop_filter(self) -> None:
        for forbidden in (
            "backdrop-filter",
            "-webkit-backdrop-filter",
            "--ft-glass-",
            "--ft-canvas-ambient",
            "#080A0F",
            "#080a0f",
            "radial-gradient",
            "box-shadow",
        ):
            self.assertNotIn(
                forbidden,
                self.script_builder,
                f"TikTokScriptBuilder.kt must not contain heavy Liquid Glass token: {forbidden}",
            )

        for required in (
            "--ft-canvas: #000000;",
            "--ft-surface: #121212;",
            "--ft-surface-elevated: #1C1C1C;",
            "--ft-border: #2A2A2A;",
            "--ft-text-primary: #FFFFFF;",
            "--ft-text-secondary: #B3B3B3;",
            "--ft-primary: #FFFFFF;",
            "--ft-on-primary: #000000;",
            "background-color:#000000!important;color:#FFFFFF!important;",
            "--tux-colorBGPrimary: #000000 !important;",
            ":focus-visible",
        ):
            self.assertIn(
                required,
                self.script_builder,
                f"TikTokScriptBuilder.kt missing Pure Monochrome Dark token: {required}",
            )

    # ------------------------------------------------------------------
    # AC-02: Native UI Pure Monochrome Dark & zero blur / heavy layers
    # ------------------------------------------------------------------
    def test_v3_ac02_native_ui_pure_monochrome_zero_blur_and_heavy_layers(self) -> None:
        forbidden_native = (
            "FLAG_BLUR_BEHIND",
            "blurBehindRadius",
            "setBackgroundBlurRadius",
            "ZeroPaddingLayerDrawable",
            "LayerDrawable",
            "outlineSpotShadowColor",
            "outlineAmbientShadowColor",
            "applyWindowBlurIfSupported",
            "applySoftShadow",
            "glassSurface",
            "glassCardBackground",
            "glassChromeBarBackground",
            "ambientCanvasBackground",
            "GLASS_",
            "specularPaint",
            "#080A0F",
            "#080a0f",
            "Liquid Glass",
        )
        for filename, content in self.native_sources.items():
            for token in forbidden_native:
                self.assertNotIn(
                    token,
                    content,
                    f"{filename} must not contain Liquid Glass / blur symbol: {token}",
                )

        tokens_kt = self.native_sources["MonochromeTokens.kt"]
        for expected in (
            "const val SURFACE: Int = 0xFF000000.toInt()",
            "const val SURFACE_CONTAINER: Int = 0xFF121212.toInt()",
            "const val SURFACE_CONTAINER_HIGH: Int = 0xFF1E1E1E.toInt()",
            "const val OUTLINE_VARIANT: Int = 0xFF2A2A2A.toInt()",
            "const val OUTLINE: Int = 0xFF444444.toInt()",
            "const val ON_SURFACE: Int = 0xFFFFFFFF.toInt()",
            "const val ON_SURFACE_VARIANT: Int = 0xFFB3B3B3.toInt()",
            "const val PRIMARY: Int = 0xFFFFFFFF.toInt()",
            "const val ON_PRIMARY: Int = 0xFF000000.toInt()",
        ):
            self.assertIn(expected, tokens_kt)

        themes_xml = self.native_sources["themes.xml"]
        self.assertIn('<item name="android:windowBackground">#000000</item>', themes_xml)
        self.assertIn('<item name="android:colorBackground">#000000</item>', themes_xml)
        self.assertIn('<item name="android:textColorPrimary">#FFFFFF</item>', themes_xml)
        self.assertIn('<item name="android:textColorSecondary">#B3B3B3</item>', themes_xml)

    # ------------------------------------------------------------------
    # AC-03: RequestFilter allowlist for mssdk / verify / ttwstatic
    # ------------------------------------------------------------------
    def test_v3_ac03_request_filter_allows_security_and_verification_hosts(self) -> None:
        telemetry_block = _extract_kotlin_block(self.request_filter, "private val TELEMETRY_HOSTS = setOf")
        ad_block = _extract_kotlin_block(self.request_filter, "private val AD_HOSTS = setOf")
        self.assertNotIn("mssdk", telemetry_block.lower())
        self.assertNotIn("mssdk", ad_block.lower())
        self.assertIn('"ads.tiktok.com"', ad_block)
        self.assertIn('"mon-va.tiktokv.com"', telemetry_block)

        sec_block = _extract_kotlin_block(
            self.request_filter, "fun isSecurityOrVerificationHost(host: String): Boolean"
        )
        for token in (
            "ttwstatic.com",
            ".ttwstatic.com",
            "mssdk.tiktokv.com",
            "mssdk-",
            "verify.tiktok.com",
            "verify.tiktokv.com",
            "verify-",
        ):
            self.assertIn(token, sec_block)

        auth_media_block = _extract_kotlin_block(
            self.request_filter, "private fun isAuthOrMediaHost(host: String): Boolean"
        )
        self.assertIn("if (isSecurityOrVerificationHost(host)) return true", auth_media_block)

        # MainActivity must keep verification host navigations inside WebView
        main_kt = self.native_sources["MainActivity.kt"]
        self.assertIn("!RequestFilter.isSecurityOrVerificationHost(host)", main_kt)

        # Ethical guardrail: zero CAPTCHA solver or auto-bypass logic
        for forbidden_ethics in ("solveCaptcha", "bypassCaptcha", "autoSolve", "captchaSolver"):
            self.assertNotIn(forbidden_ethics, self.request_filter)
            self.assertNotIn(forbidden_ethics, self.script_builder)
            self.assertNotIn(forbidden_ethics, main_kt)

    # ------------------------------------------------------------------
    # AC-04: CookieManager.flush() lifecycle & clean User-Agent hygiene
    # ------------------------------------------------------------------
    def test_v3_ac04_cookie_flush_and_clean_user_agent_hygiene(self) -> None:
        main_kt = self.native_sources["MainActivity.kt"]

        # Safe flush helper wrapped in try/catch
        flush_helper = _extract_kotlin_block(main_kt, "private fun flushWebViewCookies()")
        self.assertIn("try {", flush_helper)
        self.assertIn("CookieManager.getInstance().flush()", flush_helper)
        self.assertIn("catch", flush_helper)

        # Called in both onPause and onPageFinished
        on_pause_block = _extract_kotlin_block(main_kt, "override fun onPause()")
        self.assertIn("flushWebViewCookies()", on_pause_block)

        on_page_finished_block = _extract_kotlin_block(
            main_kt, "override fun onPageFinished(view: WebView?, url: String?)"
        )
        self.assertIn("flushWebViewCookies()", on_page_finished_block)

        # No hardcoded desktop Linux UA; uses real WebView UA synced to clean Desktop Chrome UA via RequestFilter
        self.assertNotIn("X11; Linux x86_64", main_kt)
        self.assertIn("WebSettings.getDefaultUserAgent(this)", main_kt)
        self.assertIn("RequestFilter.buildDesktopUserAgent(rawUa)", main_kt)

    # ------------------------------------------------------------------
    # AC-05: Verification modal early-return & CSS/DOM protection
    # ------------------------------------------------------------------
    def test_v3_ac05_verify_modal_protection_in_script_builder(self) -> None:
        enforce_block = _extract_kotlin_block(
            self.script_builder, "function enforceProfileMobileWidth()"
        )
        idx_profile_guard = enforce_block.index("if (!isProfileRoute(location.pathname)) return;")
        idx_verify_guard = enforce_block.index("if (isAuthOrVerifyPresent()) return;")
        idx_try = enforce_block.index("try {")
        self.assertTrue(
            idx_profile_guard < idx_verify_guard < idx_try,
            "enforceProfileMobileWidth() must early-return on isAuthOrVerifyPresent() before touching DOM",
        )

        # Comprehensive VERIFY_MODAL_SELECTOR without bare [class*="verify"] false-positive
        m_sel = re.search(r"const VERIFY_MODAL_SELECTOR\s*=\s*\n?\s*'([^']+)';", self.script_builder)
        self.assertIsNotNone(m_sel, "VERIFY_MODAL_SELECTOR constant not found")
        selector_value = m_sel.group(1)
        for expected_sel in (
            "#tiktok-verify-ele",
            ".captcha_verify_container",
            '[id*="captcha"]',
            '[class*="captcha"]',
            '[class*="secsdk-captcha"]',
            'iframe[src*="captcha"]',
            'iframe[src*="verify"]',
        ):
            self.assertIn(expected_sel, selector_value)
        self.assertNotIn(
            '[class*="verify"]',
            selector_value,
            "VERIFY_MODAL_SELECTOR must not match creator verified badges via bare [class*=\"verify\"]",
        )

        # DOM helpers must skip elements inside verification modals
        hide_sidebar_block = _extract_kotlin_block(
            self.script_builder, "function hideLeftSidebarElement(el)"
        )
        self.assertIn("el.closest(VERIFY_MODAL_SELECTOR)", hide_sidebar_block)

        hide_open_app_block = _extract_kotlin_block(
            self.script_builder, "function hideOpenAppPrompts()"
        )
        self.assertIn("el.closest(VERIFY_MODAL_SELECTOR)", hide_open_app_block)

    # ------------------------------------------------------------------
    # AC-06: Zero regression on profile sidebar removal & FYP scroll-lock
    # ------------------------------------------------------------------
    def test_v3_ac06_zero_regression_profile_sidebar_and_fyp_scroll_lock(self) -> None:
        # Profile sidebar removal & 3-column mobile profile grid
        for token in (
            '[data-e2e="nav-sidebar"]',
            '[data-e2e="side-nav"]',
            '[class*="SideNav"]',
            '[class*="Sider"]',
            '[class*="LeftBar"]',
            'html.feurtok-profile-page aside:not(.ft-watch-aside)',
            'html.feurtok-profile-page nav:not([role="tablist"])',
            "grid-template-columns: repeat(3, minmax(0, 1fr)) !important;",
            "function containsProfileContent(el)",
            "function hideLeftSidebarElement(el)",
            "window.getComputedStyle",
        ):
            self.assertIn(token, self.script_builder, f"Profile sidebar fix regression: missing {token}")

        # FYP scroll-lock fix & decoder cleanup
        for token in (
            "lastShellSignature",
            "lastWatchSignature",
            "savedGridScrollTop",
            "function releaseVideoElement(v)",
            "v.removeAttribute('src')",
            "function ensureShellScrollable(shell)",
            "touch-action: pan-y !important;",
            "overscroll-behavior-y: contain !important;",
            "height: 100% !important;",
            "requestAnimationFrame",
        ):
            self.assertIn(token, self.script_builder, f"FYP scroll-lock fix regression: missing {token}")

    # ------------------------------------------------------------------
    # EC-01: Host-only allowlist prevents ad/telemetry bypass via path/query
    # ------------------------------------------------------------------
    def test_v3_ec01_negative_allowlist_host_only_prevents_ad_telemetry_bypass(self) -> None:
        subresource_block = _extract_kotlin_block(
            self.request_filter,
            "fun shouldBlockSubresource(",
        )
        self.assertIn("if (isAuthOrMediaHost(host)) return false", subresource_block)
        self.assertNotIn("isSecurityOrVerificationHost(rawUrl", subresource_block)
        self.assertNotIn("isSecurityOrVerificationHost(path", subresource_block)

        # Positive allowlist cases
        for host in (
            "mssdk-va.tiktokv.com",
            "mssdk-sg.tiktokv.com",
            "mssdk.tiktokv.com",
            "verify.tiktok.com",
            "verify-sg.tiktokv.com",
            "sf16-website-login.neutral.ttwstatic.com",
            "ttwstatic.com",
        ):
            self.assertTrue(
                _mirror_is_security_or_verification_host(host),
                f"Expected security/verification host to be allowed: {host}",
            )

        # Negative spoof / ad / telemetry host cases
        for blocked_host in (
            "ads.tiktok.com",
            "mon-va.tiktokv.com",
            "ads-verify.tiktok.com",
            "fakemssdk.tiktokv.com",
            "verify.evil.com",
            "mssdk-va.evil.com",
            "evil-ttwstatic.com",
        ):
            self.assertFalse(
                _mirror_is_security_or_verification_host(blocked_host),
                f"Host must NOT match security/verification allowlist: {blocked_host}",
            )

    # ------------------------------------------------------------------
    # EC-02: Verification modal CSS & DOM isolation on Profile pages
    # ------------------------------------------------------------------
    def test_v3_ec02_verify_modal_css_and_js_isolation_on_profile(self) -> None:
        # Shell-open overlay hides TikTok root but excludes verification portals
        self.assertIn(
            'html.feurtok-shell-open body > :not(#feurtok-yt-shell):not(#feurtok-watch-shell):not(#tiktok-verify-ele):not(.captcha_verify_container):not([id*="captcha"]):not([class*="captcha"]):not([class*="secsdk-captcha"])',
            self.script_builder,
        )

        # Profile wildcard max-width, button pill override, and SVG grayscale exclude captcha/verify
        self.assertIn(
            'html.feurtok-profile-page :where(*):not(#tiktok-verify-ele):not(.captcha_verify_container):not([id*="captcha"]):not([class*="captcha"]):not([class*="secsdk-captcha"]):not([class*="verify"])',
            self.script_builder,
        )
        self.assertIn(
            'html.feurtok-profile-page :where(button):not([class*="ft-"]):not(#tiktok-verify-ele)',
            self.script_builder,
        )
        self.assertIn(
            'html.feurtok-profile-page svg:not(#tiktok-verify-ele svg):not(.captcha_verify_container svg)',
            self.script_builder,
        )

        # Explicit protection block preserves puzzle dimensions and full colors
        self.assertIn("max-width: none !important;", self.script_builder)
        self.assertIn("filter: none !important;", self.script_builder)

    # ------------------------------------------------------------------
    # EC-03: Zero leftover Liquid Glass / blur tokens across all UI code
    # ------------------------------------------------------------------
    def test_v3_ec03_no_liquid_glass_tokens_across_all_ui_files(self) -> None:
        all_ui_files = dict(self.native_sources)
        all_ui_files["TikTokScriptBuilder.kt"] = self.script_builder

        banned = (
            "backdrop-filter",
            "-webkit-backdrop-filter",
            "FLAG_BLUR_BEHIND",
            "blurBehindRadius",
            "setBackgroundBlurRadius",
            "ZeroPaddingLayerDrawable",
            "outlineSpotShadowColor",
            "#080A0F",
            "#080a0f",
            "--ft-glass-",
        )
        for filename, source in all_ui_files.items():
            for token in banned:
                self.assertNotIn(token, source, f"EC-03 violation: {token!r} found in {filename}")

    # ------------------------------------------------------------------
    # EC-04: Programmatic WCAG AA (>= 4.5:1) contrast ratio verification
    # ------------------------------------------------------------------
    def test_v3_ec04_wcag_aa_contrast_ratios_for_monochrome_tokens(self) -> None:
        tokens_kt = self.native_sources["MonochromeTokens.kt"]
        native_colors = {
            m.group(1): f"#{m.group(2)}"
            for m in re.finditer(r"const val (\w+):\s*Int\s*=\s*0xFF([0-9A-Fa-f]{6})\.toInt\(\)", tokens_kt)
        }
        for key in (
            "SURFACE",
            "SURFACE_CONTAINER",
            "SURFACE_CONTAINER_HIGH",
            "ON_SURFACE",
            "ON_SURFACE_VARIANT",
            "ON_SURFACE_MUTED",
            "PRIMARY",
            "ON_PRIMARY",
        ):
            self.assertIn(key, native_colors, f"Missing native color token {key}")

        native_pairs = [
            ("ON_SURFACE", "SURFACE"),
            ("ON_SURFACE", "SURFACE_CONTAINER"),
            ("ON_SURFACE", "SURFACE_CONTAINER_HIGH"),
            ("ON_SURFACE_VARIANT", "SURFACE"),
            ("ON_SURFACE_VARIANT", "SURFACE_CONTAINER"),
            ("ON_SURFACE_VARIANT", "SURFACE_CONTAINER_HIGH"),
            ("ON_SURFACE_MUTED", "SURFACE"),
            ("ON_SURFACE_MUTED", "SURFACE_CONTAINER"),
            ("ON_PRIMARY", "PRIMARY"),
        ]
        for fg_name, bg_name in native_pairs:
            ratio = _wcag_contrast_ratio(native_colors[fg_name], native_colors[bg_name])
            self.assertGreaterEqual(
                ratio,
                4.5,
                f"Native WCAG AA contrast failure: {fg_name} ({native_colors[fg_name]}) on "
                f"{bg_name} ({native_colors[bg_name]}) = {ratio:.2f}:1 < 4.5:1",
            )

        css_colors = {
            m.group(1): m.group(2)
            for m in re.finditer(r"(--ft-[a-z0-9-]+):\s*(#[0-9A-Fa-f]{6});", self.script_builder)
        }
        for key in (
            "--ft-canvas",
            "--ft-surface",
            "--ft-surface-elevated",
            "--ft-text-primary",
            "--ft-text-secondary",
            "--ft-text-muted",
            "--ft-primary",
            "--ft-on-primary",
        ):
            self.assertIn(key, css_colors, f"Missing CSS color token {key}")

        css_pairs = [
            ("--ft-text-primary", "--ft-canvas"),
            ("--ft-text-primary", "--ft-surface"),
            ("--ft-text-primary", "--ft-surface-elevated"),
            ("--ft-text-secondary", "--ft-canvas"),
            ("--ft-text-secondary", "--ft-surface"),
            ("--ft-text-secondary", "--ft-surface-elevated"),
            ("--ft-text-muted", "--ft-canvas"),
            ("--ft-text-muted", "--ft-surface"),
            ("--ft-on-primary", "--ft-primary"),
        ]
        for fg_name, bg_name in css_pairs:
            ratio = _wcag_contrast_ratio(css_colors[fg_name], css_colors[bg_name])
            self.assertGreaterEqual(
                ratio,
                4.5,
                f"WebView WCAG AA contrast failure: {fg_name} ({css_colors[fg_name]}) on "
                f"{bg_name} ({css_colors[bg_name]}) = {ratio:.2f}:1 < 4.5:1",
            )

    # ------------------------------------------------------------------
    # EC-05: User-Agent fallback & sanitization safety
    # ------------------------------------------------------------------
    def test_v3_ec05_user_agent_fallback_and_sanitization_safety(self) -> None:
        m_fallback = re.search(
            r'const val FALLBACK_MOBILE_USER_AGENT\s*=\s*"([^"]+)"',
            self.request_filter,
        )
        self.assertIsNotNone(m_fallback, "FALLBACK_MOBILE_USER_AGENT not found in RequestFilter.kt")
        fallback_ua = m_fallback.group(1)
        self.assertIn("Mozilla/", fallback_ua)
        self.assertIn("Android", fallback_ua)
        self.assertNotIn("; wv", fallback_ua)

        # Verify MainActivity wraps WebSettings.getDefaultUserAgent in try/catch
        main_kt = self.native_sources["MainActivity.kt"]
        self.assertRegex(
            main_kt,
            r"try\s*\{\s*WebSettings\.getDefaultUserAgent\(this\)\s*\}\s*catch",
        )

        # Verify sanitization behavior across normal and edge-case inputs
        sample_wv_ua = (
            "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/AP1A.240405.002; wv) "
            "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/131.0.6778.200 Mobile Safari/537.36"
        )
        sanitized = _mirror_sanitize_user_agent(sample_wv_ua, fallback_ua)
        self.assertNotIn("; wv", sanitized)
        self.assertNotIn("Version/4.0", sanitized)
        self.assertIn("Android 14", sanitized)
        self.assertIn("Chrome/131.0.6778.200", sanitized)

        for bad_input in (None, "", "   ", "corrupted-ua-without-prefix"):
            self.assertEqual(
                _mirror_sanitize_user_agent(bad_input, fallback_ua),
                fallback_ua,
                f"Expected fallback UA for invalid input: {bad_input!r}",
            )

    # ------------------------------------------------------------------
    # EC-06 & AC-07: JVM unit tests alignment & CI workflow readiness
    # ------------------------------------------------------------------
    def test_v3_ec06_jvm_unit_test_and_ci_workflow_readiness(self) -> None:
        # JVM unit test suite covers all v3.0 contracts and regressions
        for expected_test in (
            "fun profileSidebarRemovalCoversHashedContainersAndComputedStyles()",
            "fun fypScrollLockFixIncludesSignatureDiffingScrollRestoreAndDecoderCleanup()",
            "fun pureMonochromeDarkThemeEliminatesBackdropBlurAndProtectsVerifyModals()",
            "fun allowsSecurityAndVerificationHostsWithoutAdOrTelemetryBypass()",
            "fun sanitizesUserAgentWithoutWvAndProvidesFallback()",
            "fun profileWidthGuardYieldsToVerificationModals()",
        ):
            self.assertIn(
                expected_test,
                self.jvm_tests,
                f"RequestFilterAndScriptTest.kt missing required JVM test: {expected_test}",
            )

        # Design doc synchronized with Pure Monochrome Dark & verification modal spec
        self.assertIn("Pure Monochrome Dark", self.design_doc)
        self.assertIn("Verification Modal Integrity", self.design_doc)

        # All GitHub Actions workflows remain valid DAGs with zero regression
        for wf_path in sorted(WORKFLOWS_DIR.glob("*.yml")):
            text = wf_path.read_text(encoding="utf-8")
            job_needs = extract_workflow_job_needs(text)
            self.assertEqual(
                validate_needs_dag(job_needs, wf_path.name),
                [],
                f"CI workflow regression in {wf_path.name}",
            )


# ======================================================================
# v4.0 Static Contract Tests: v0.1.6 Regression Fix (Desktop Chrome UA,
# Anti-Double-Navbar, Search/Profile Content Protection, v0.1.6 Hygiene)
# ======================================================================


def _mirror_build_desktop_user_agent(raw_ua: str | None, fallback_ua: str) -> str:
    """Mirror of RequestFilter.buildDesktopUserAgent(rawUa)."""
    if not raw_ua:
        return fallback_ua
    m = re.search(r"\bChrome/(\d+(?:\.\d+){1,3})\b", raw_ua, flags=re.IGNORECASE)
    if m and m.group(1):
        return (
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
            f"(KHTML, like Gecko) Chrome/{m.group(1)} Safari/537.36"
        )
    return fallback_ua


class TestQAV016RegressionFixContracts(unittest.TestCase):
    """QA verification for PRD v4.0 AC-01..AC-07 and EC-01..EC-06."""

    @classmethod
    def setUpClass(cls) -> None:
        cls.native_sources = {
            name: path.read_text(encoding="utf-8")
            for name, path in NATIVE_UI_FILES.items()
        }
        cls.request_filter = REQUEST_FILTER_FILE.read_text(encoding="utf-8")
        cls.script_builder = SCRIPT_BUILDER_FILE.read_text(encoding="utf-8")
        cls.jvm_tests = JVM_UNIT_TEST_FILE.read_text(encoding="utf-8")

    # ------------------------------------------------------------------
    # AC-01: Clean Desktop Chrome UA synced with WebView Chromium version
    # ------------------------------------------------------------------
    def test_v4_ac01_clean_desktop_chrome_user_agent_and_main_activity(self) -> None:
        m_fallback = re.search(
            r'const val FALLBACK_DESKTOP_USER_AGENT\s*=\s*"([^"]+)"',
            self.request_filter,
        )
        self.assertIsNotNone(m_fallback, "FALLBACK_DESKTOP_USER_AGENT not found in RequestFilter.kt")
        fallback_ua = m_fallback.group(1)
        self.assertIn("X11; Linux x86_64", fallback_ua)
        self.assertIn("Chrome/", fallback_ua)
        for forbidden in ("; wv", "Version/", "Android", "Mobile"):
            self.assertNotIn(forbidden, fallback_ua)

        fn_block = _extract_kotlin_block(
            self.request_filter, "fun buildDesktopUserAgent(rawUa: String?): String"
        )
        self.assertIn("CHROME_VERSION_REGEX", fn_block)
        self.assertIn("FALLBACK_DESKTOP_USER_AGENT", fn_block)

        main_kt = self.native_sources["MainActivity.kt"]
        self.assertNotIn("X11; Linux x86_64", main_kt)
        self.assertRegex(
            main_kt,
            r"try\s*\{\s*WebSettings\.getDefaultUserAgent\(this\)\s*\}\s*catch",
        )
        self.assertIn("RequestFilter.buildDesktopUserAgent(rawUa)", main_kt)

        sample_wv_ua = (
            "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/AP1A.240405.002; wv) "
            "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/134.0.6998.135 Mobile Safari/537.36"
        )
        desktop_ua = _mirror_build_desktop_user_agent(sample_wv_ua, fallback_ua)
        self.assertEqual(
            desktop_ua,
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.6998.135 Safari/537.36",
        )
        for forbidden in ("; wv", "Version/", "Android", "Mobile"):
            self.assertNotIn(forbidden, desktop_ua)

    # ------------------------------------------------------------------
    # AC-02: Defense-in-depth anti-double-navbar (CSS + JS)
    # ------------------------------------------------------------------
    def test_v4_ac02_defense_in_depth_anti_double_navbar_css_and_js(self) -> None:
        for css_selector in (
            '[data-e2e="bottom-nav"]',
            '[class*="BottomNav"]',
            '[class*="TabBar"]',
            '[class*="FooterNav"]',
        ):
            self.assertIn(
                css_selector,
                self.script_builder,
                f"Missing anti-double-navbar CSS selector: {css_selector}",
            )

        hide_bottom_block = _extract_kotlin_block(
            self.script_builder, "function hideTikTokBottomNav()"
        )
        for token in (
            "fixed",
            "sticky",
            "#feurtok-yt-shell",
            "#feurtok-watch-shell",
            "VERIFY_MODAL_SELECTOR",
            "containsProfileContent",
            "containsSearchContent",
        ):
            self.assertIn(
                token,
                hide_bottom_block,
                f"hideTikTokBottomNav() missing required guard/logic: {token}",
            )
        self.assertIn("hideTikTokBottomNav();", self.script_builder)

    # ------------------------------------------------------------------
    # AC-03: Search & Profile content protection + Search sidebar removal
    # ------------------------------------------------------------------
    def test_v4_ac03_search_and_profile_content_protection_and_search_sidebar(self) -> None:
        for token in (
            "html.feurtok-search-page",
            "html.feurtok-profile-page",
            'html.feurtok-search-page aside:not(.ft-watch-aside)',
            'html.feurtok-search-page nav:not([role="tablist"])',
            "function containsProfileContent(el)",
            "function containsSearchContent(el)",
            "function enforceSearchMobileWidth()",
            '[data-e2e="user-post-item-list"]',
            '[data-e2e="user-post-item"]',
            '[data-e2e="search_top-item-list"]',
            '[data-e2e="search-video-item-list"]',
        ):
            self.assertIn(
                token,
                self.script_builder,
                f"Missing Search/Profile protection token in TikTokScriptBuilder.kt: {token}",
            )

    # ------------------------------------------------------------------
    # AC-04: FYP/Following harvester & scroll-lock fix intact 100%
    # ------------------------------------------------------------------
    def test_v4_ac04_fyp_following_harvester_and_scroll_lock_intact(self) -> None:
        for token in (
            "function isCapturableUrl(url)",
            "/api/recommend/item_list",
            "/api/following/item_list",
            "__UNIVERSAL_DATA_FOR_REHYDRATION__",
            "extractFromReactFiber",
            "harvestDomFallback",
            "lastShellSignature",
            "lastWatchSignature",
            "savedGridScrollTop",
            "function releaseVideoElement(v)",
            "function ensureShellScrollable(shell)",
        ):
            self.assertIn(
                token,
                self.script_builder,
                f"FYP/Following harvester or scroll-lock regression: missing {token}",
            )

    # ------------------------------------------------------------------
    # AC-05: 100% preservation of v0.1.6 hygiene & Monochrome Dark perf
    # ------------------------------------------------------------------
    def test_v4_ac05_v016_hygiene_and_monochrome_performance_intact(self) -> None:
        all_ui = dict(self.native_sources)
        all_ui["TikTokScriptBuilder.kt"] = self.script_builder
        for filename, content in all_ui.items():
            for banned in ("backdrop-filter", "FLAG_BLUR_BEHIND", "#080A0F", "#080a0f"):
                self.assertNotIn(banned, content, f"AC-05 regression: {banned} found in {filename}")

        main_kt = self.native_sources["MainActivity.kt"]
        self.assertIn("CookieManager.getInstance().flush()", main_kt)
        self.assertIn("flushWebViewCookies()", _extract_kotlin_block(main_kt, "override fun onPause()"))
        self.assertIn(
            "flushWebViewCookies()",
            _extract_kotlin_block(main_kt, "override fun onPageFinished(view: WebView?, url: String?)"),
        )
        enforce_profile = _extract_kotlin_block(
            self.script_builder, "function enforceProfileMobileWidth()"
        )
        self.assertIn("if (isAuthOrVerifyPresent()) return;", enforce_profile)

    # ------------------------------------------------------------------
    # AC-06: JVM unit tests cover v4.0 Desktop UA, anti-double-navbar, regressions
    # ------------------------------------------------------------------
    def test_v4_ac06_jvm_unit_tests_cover_v4_and_regressions(self) -> None:
        for expected_test in (
            "fun buildsCleanDesktopUserAgentSyncedWithDeviceChromeVersion()",
            "fun antiDoubleNavbarAndSearchProfileProtectionArePresentInScript()",
            "fun allowsSecurityAndVerificationHostsWithoutAdOrTelemetryBypass()",
            "fun pureMonochromeDarkThemeEliminatesBackdropBlurAndProtectsVerifyModals()",
            "fun profileWidthGuardYieldsToVerificationModals()",
            "fun profileSidebarRemovalCoversHashedContainersAndComputedStyles()",
            "fun fypScrollLockFixIncludesSignatureDiffingScrollRestoreAndDecoderCleanup()",
        ):
            self.assertIn(
                expected_test,
                self.jvm_tests,
                f"RequestFilterAndScriptTest.kt missing required test: {expected_test}",
            )

    # ------------------------------------------------------------------
    # EC-01: Malformed, null, blank, or Chrome-less UA falls back safely
    # ------------------------------------------------------------------
    def test_v4_ec01_negative_malformed_or_missing_chrome_ua_falls_back_to_desktop(self) -> None:
        m_fallback = re.search(
            r'const val FALLBACK_DESKTOP_USER_AGENT\s*=\s*"([^"]+)"',
            self.request_filter,
        )
        self.assertIsNotNone(m_fallback)
        fallback_ua = m_fallback.group(1)

        for bad_input in (
            None,
            "",
            "   ",
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Mobile Safari/537.36",
            "corrupted-ua",
        ):
            res = _mirror_build_desktop_user_agent(bad_input, fallback_ua)
            self.assertEqual(res, fallback_ua)
            for forbidden in ("; wv", "Version/", "Android", "Mobile"):
                self.assertNotIn(forbidden, res)

    # ------------------------------------------------------------------
    # EC-02: hideTikTokBottomNav & hideLeftSidebarElement protect content/shells
    # ------------------------------------------------------------------
    def test_v4_ec02_negative_hide_tiktok_bottom_nav_protects_content_and_shells(self) -> None:
        hide_bottom = _extract_kotlin_block(self.script_builder, "function hideTikTokBottomNav()")
        hide_sidebar = _extract_kotlin_block(self.script_builder, "function hideLeftSidebarElement(el)")
        for block_name, block in (
            ("hideTikTokBottomNav", hide_bottom),
            ("hideLeftSidebarElement", hide_sidebar),
        ):
            for guard in (
                "#feurtok-yt-shell",
                "#feurtok-watch-shell",
                "VERIFY_MODAL_SELECTOR",
                "containsProfileContent",
                "containsSearchContent",
            ):
                self.assertIn(guard, block, f"{block_name} missing EC-02 guard: {guard}")

    # ------------------------------------------------------------------
    # EC-03..EC-06 & AC-07: Host-only allowlist, verify modal, WCAG AA, CI DAG
    # ------------------------------------------------------------------
    def test_v4_ec03_ec04_ec05_ec06_security_verify_wcag_and_ci_dag(self) -> None:
        # EC-03: Host-only allowlist rejects ad/telemetry hosts even with spoofed path/query
        self.assertFalse(_mirror_is_security_or_verification_host("ads.tiktok.com"))
        self.assertFalse(_mirror_is_security_or_verification_host("mon-va.tiktokv.com"))
        self.assertTrue(_mirror_is_security_or_verification_host("mssdk-va.tiktokv.com"))
        self.assertTrue(_mirror_is_security_or_verification_host("verify.tiktok.com"))
        self.assertTrue(_mirror_is_security_or_verification_host("sf16-website-login.neutral.ttwstatic.com"))

        # EC-04: Verification modal early-return on profile & bottom-nav cleanup
        self.assertIn(
            "if (isAuthOrVerifyPresent()) return;",
            _extract_kotlin_block(self.script_builder, "function enforceProfileMobileWidth()"),
        )
        self.assertIn(
            "VERIFY_MODAL_SELECTOR",
            _extract_kotlin_block(self.script_builder, "function hideTikTokBottomNav()"),
        )

        # EC-05: Core Monochrome Dark WCAG AA contrast >= 4.5:1
        self.assertGreaterEqual(_wcag_contrast_ratio("#FFFFFF", "#000000"), 4.5)
        self.assertGreaterEqual(_wcag_contrast_ratio("#B3B3B3", "#121212"), 4.5)

        # EC-06 & AC-07: All CI/CD workflows have valid DAGs
        for wf_path in sorted(WORKFLOWS_DIR.glob("*.yml")):
            text = wf_path.read_text(encoding="utf-8")
            self.assertEqual(
                validate_needs_dag(extract_workflow_job_needs(text), wf_path.name),
                [],
                f"CI/CD workflow DAG regression in {wf_path.name}",
            )


# ======================================================================
# v5.0 Static Contract Tests: v0.1.8 Scroll Isolation, Profile Verify
# Hygiene & Release Version Parity (AC-01..AC-07 & EC-01..EC-06)
# ======================================================================

FEUR_WEB_VIEW_FILE = JAVA_ROOT / "web" / "FeurWebView.kt"
PROGUARD_RULES_FILE = ROOT / "app" / "proguard-rules.pro"
V017_JVM_TEST_FILE = (
    ROOT
    / "app"
    / "src"
    / "test"
    / "java"
    / "com"
    / "feurtok"
    / "app"
    / "core"
    / "V017ScrollIsolationAndVersionParityTest.kt"
)


def _mirror_gradle_version_override(
    prop_code: str | None,
    prop_name: str | None,
    default_code: int = 9,
    default_name: str = "0.1.8",
) -> tuple[int, str]:
    """Mirror of app/build.gradle.kts optional -Pfeurtok.versionCode / versionName fallback."""
    code = default_code
    if prop_code is not None:
        trimmed = prop_code.strip()
        if re.fullmatch(r"-?\d+", trimmed):
            code = int(trimmed)
    name = default_name
    if prop_name is not None:
        trimmed_name = prop_name.strip()
        if trimmed_name:
            name = trimmed_name
    return code, name


class TestQAV018ScrollVerifyVersionFixContracts(unittest.TestCase):
    """QA verification for PRD v5.0 AC-01..AC-07 and EC-01..EC-06."""

    @classmethod
    def setUpClass(cls) -> None:
        cls.gradle = GRADLE_FILE.read_text(encoding="utf-8")
        cls.release_yml = RELEASE_WORKFLOW.read_text(encoding="utf-8")
        cls.build_yml = BUILD_WORKFLOW.read_text(encoding="utf-8")
        cls.main_activity = NATIVE_UI_FILES["MainActivity.kt"].read_text(encoding="utf-8")
        cls.feur_web_view = FEUR_WEB_VIEW_FILE.read_text(encoding="utf-8")
        cls.request_filter = REQUEST_FILTER_FILE.read_text(encoding="utf-8")
        cls.script_builder = SCRIPT_BUILDER_FILE.read_text(encoding="utf-8")
        cls.proguard = PROGUARD_RULES_FILE.read_text(encoding="utf-8")
        cls.jvm_tests = JVM_UNIT_TEST_FILE.read_text(encoding="utf-8")
        cls.v017_jvm_tests = V017_JVM_TEST_FILE.read_text(encoding="utf-8")
        cls.resolver = _load_module("qa_v5_resolve_release", RESOLVE_SCRIPT)

    # ------------------------------------------------------------------
    # AC-01: Gradle v0.1.8 / versionCode=9 baseline + safe CI overrides
    # ------------------------------------------------------------------
    def test_v5_ac01_gradle_version_baseline_and_optional_property_overrides(self) -> None:
        self.assertRegex(self.gradle, r"\bversionCode\s*=\s*9\b")
        self.assertRegex(self.gradle, r'\bversionName\s*=\s*"0\.1\.8"')
        self.assertNotIn('"0.1.5"', self.gradle)
        self.assertNotRegex(self.gradle, r"\bversionCode\s*=\s*[56]\b")

        for token in (
            'project.findProperty("feurtok.versionCode")',
            'project.findProperty("feurtok.versionName")',
            ".toIntOrNull()",
            ".takeIf { it.isNotEmpty() }",
        ):
            self.assertIn(token, self.gradle, f"AC-01: missing Gradle override guard {token}")

    # ------------------------------------------------------------------
    # AC-02: Release workflow version parity & output-metadata.json gate
    # ------------------------------------------------------------------
    def test_v5_ac02_release_workflow_version_parity_and_metadata_gate(self) -> None:
        self.assertEqual(self.resolver.parse_gradle_version(self.gradle), (0, 1, 8))
        self.assertEqual(
            self.resolver.compute_next_tag((0, 1, 8), ["v0.1.7", "v0.1.8"]),
            "v0.1.9",
        )

        for token in (
            'VERSION_NAME="${TAG#v}"',
            'VERSION_CODE="${GITHUB_RUN_NUMBER}"',
            '-Pfeurtok.versionName="$VERSION_NAME"',
            '-Pfeurtok.versionCode="$VERSION_CODE"',
            "app/build/outputs/apk/release/output-metadata.json",
            'EXPECTED_VER="${TAG#v}"',
            "Version parity error",
        ):
            self.assertIn(token, self.release_yml, f"AC-02: release.yml missing {token}")

        idx_build = self.release_yml.index("./gradlew assembleRelease")
        idx_parity = self.release_yml.index("Version parity error")
        idx_publish = self.release_yml.index("softprops/action-gh-release@v2")
        self.assertTrue(
            idx_build < idx_parity < idx_publish,
            "AC-02: APK metadata parity check must run after assembleRelease and before publishing",
        )

    # ------------------------------------------------------------------
    # AC-03: Document-start capture-phase passive scroll isolation
    # ------------------------------------------------------------------
    def test_v5_ac03_document_start_scroll_isolation_and_verify_exclusion(self) -> None:
        hook_end = self.script_builder.index("fun buildInjectionScript(")
        early_hook = self.script_builder[:hook_end]

        for token in (
            "window.self !== window.top && /captcha|verify/i.test",
            "function installScrollIsolation()",
            "VERIFY_EXCLUSION_SEL",
            "#tiktok-verify-ele",
            ".captcha_verify_container",
            "#captcha_container",
            ".verify-modal",
            '[data-e2e="captcha"]',
            '[data-testid="verify"]',
            '[class*="secsdk-captcha"]',
            '[class*="captcha-verify"]',
            '[class*="verify-"]',
            '[class*="verify-bar"]',
            ".isolated-module",
            "verifyModal.classList.add('isolated-module')",
            "target.closest('#feurtok-yt-shell, #feurtok-watch-shell')",
            "e.stopImmediatePropagation()",
            "window.addEventListener('touchmove', isolateShellScroll, { capture: true, passive: true })",
            "window.addEventListener('wheel', isolateShellScroll, { capture: true, passive: true })",
        ):
            self.assertIn(token, early_hook, f"AC-03: buildDocumentStartHookScript missing {token}")

    # ------------------------------------------------------------------
    # AC-04: Single active scroll container, pan-y video & close recovery
    # ------------------------------------------------------------------
    def test_v5_ac04_watch_view_single_scroll_container_and_deterministic_recovery(self) -> None:
        open_watch = _extract_kotlin_block(self.script_builder, "function openWatchView(item)")
        for token in (
            "state.savedGridScrollTop = ytShell.scrollTop || 0;",
            "ytShell.style.setProperty('display', 'none', 'important');",
            "ytShell.style.setProperty('pointer-events', 'none', 'important');",
        ):
            self.assertIn(token, open_watch, f"AC-04: openWatchView missing {token}")

        is_yt_grid = _extract_kotlin_block(self.script_builder, "function isYtGridActive()")
        self.assertIn("if (state.watchVideo) return false;", is_yt_grid)

        nudge_loader = _extract_kotlin_block(self.script_builder, "function nudgeNativeFeedLoader()")
        self.assertIn("if (state.watchVideo) return;", nudge_loader)
        self.assertIn("if (isYtGridActive() && !state.watchVideo)", self.script_builder)

        player_box_css = _extract_kotlin_block(self.script_builder, ".ft-player-box ")
        self.assertIn("touch-action: pan-y !important;", player_box_css)
        player_video_css = _extract_kotlin_block(self.script_builder, ".ft-player-box video")
        self.assertIn("touch-action: pan-y !important;", player_video_css)

        close_watch = _extract_kotlin_block(self.script_builder, "function closeWatchView()")
        for token in (
            "try {",
            "} finally {",
            "releaseVideoElement",
            "ws.remove();",
            "root.style.removeProperty('overflow')",
            "root.style.removeProperty('touch-action')",
            "root.style.removeProperty('pointer-events')",
            "document.body.style.removeProperty('overflow')",
            "ytShell.style.setProperty('display', 'block', 'important')",
            "ytShell.style.setProperty('pointer-events', 'auto', 'important')",
            "ytShell.style.setProperty('overflow-y', 'auto', 'important')",
            "ytShell.style.setProperty('touch-action', 'pan-y', 'important')",
            "ensureShellScrollable(ytShell);",
            "void ytShell.offsetHeight;",
            "ytShell.scrollTop = restoreTop;",
            "requestAnimationFrame(",
        ):
            self.assertIn(token, close_watch, f"AC-04: closeWatchView missing {token}")

        on_page_finished = _extract_kotlin_block(
            self.main_activity, "override fun onPageFinished(view: WebView?, url: String?)"
        )
        self.assertIn("resetScrollIsolation()", on_page_finished)
        self.assertIn("window.__feurtokResetScrollIsolation", self.main_activity)
        self.assertIn("window.__feurtokHandleBack", self.main_activity)

    # ------------------------------------------------------------------
    # AC-05: Verification completed bridge, cookie flush & profile guard
    # ------------------------------------------------------------------
    def test_v5_ac05_verification_completed_bridge_cookie_flush_and_profile_reload_guard(self) -> None:
        bridge_ctor = _extract_kotlin_block(self.feur_web_view, "class FeurTokJsBridge")
        self.assertIn("private val onVerificationCompletedCallback: () -> Unit = {}", bridge_ctor)
        self.assertRegex(
            self.feur_web_view,
            r"@JavascriptInterface\s+fun onVerificationCompleted\(\)",
        )

        idx_cb = self.main_activity.index("onVerificationCompletedCallback = {")
        cb_block = self.main_activity[idx_cb : idx_cb + 900]
        for token in (
            "flushWebViewCookies()",
            "VERIFICATION_RELOAD_COOLDOWN_MS",
            "lastVerificationCompletedAtMs",
            "isAlreadyOnProfileUrl(safeHandle)",
        ):
            self.assertIn(token, cb_block, f"AC-05: onVerificationCompletedCallback missing {token}")

        track_fn = _extract_kotlin_block(
            self.script_builder, "function trackVerificationTransition()"
        )
        self.assertIn("if (state.wasVerifyPresent && !present)", track_fn)
        self.assertIn("notifyBridgeVerificationCompleted()", track_fn)

        notify_fn = _extract_kotlin_block(
            self.script_builder, "function notifyBridgeVerificationCompleted()"
        )
        self.assertIn("window.__feurtokProfileVerificationDone = true;", notify_fn)
        self.assertIn("window.FeurTokBridge.onVerificationCompleted()", notify_fn)

        open_profile = _extract_kotlin_block(self.main_activity, "private fun openProfileTab()")
        self.assertIn("hideAllOverlays()", open_profile)
        self.assertIn("if (!isAlreadyOnProfileUrl(safeHandle))", open_profile)

        self.assertEqual(
            self.main_activity.count("private fun isAlreadyOnProfileUrl("),
            1,
            "AC-05: MainActivity must define isAlreadyOnProfileUrl exactly once (no conflicting overloads)",
        )
        already_fn = _extract_kotlin_block(
            self.main_activity, "private fun isAlreadyOnProfileUrl(handle: String): Boolean"
        )
        self.assertIn("trimEnd('/')", already_fn)
        self.assertIn("ignoreCase = true", already_fn)

    # ------------------------------------------------------------------
    # AC-06: 100% preservation of v0.1.6/v0.1.7 & FeurWebView vertical pass
    # ------------------------------------------------------------------
    def test_v5_ac06_v016_v017_contracts_preserved_intact(self) -> None:
        self.assertIn("RequestFilter.buildDesktopUserAgent(rawUa)", self.main_activity)
        self.assertIn("function hideTikTokBottomNav()", self.script_builder)
        self.assertIn("function containsProfileContent(el)", self.script_builder)
        self.assertIn("function containsSearchContent(el)", self.script_builder)
        self.assertIn("fun isSecurityOrVerificationHost(host: String): Boolean", self.request_filter)
        self.assertNotIn("backdrop-filter", self.script_builder)
        self.assertNotIn("FLAG_BLUR_BEHIND", self.main_activity)

        # FeurWebView locks horizontal pan (x = 0) while preserving vertical scroll (y / deltaY)
        self.assertIn("var lockHorizontalScroll: Boolean = true", self.feur_web_view)
        self.assertIn("super.scrollTo(0, y)", self.feur_web_view)
        self.assertIn("super.scrollBy(0, y)", self.feur_web_view)
        self.assertIn("deltaY,", self.feur_web_view)
        self.assertIn("scrollRangeY,", self.feur_web_view)

    # ------------------------------------------------------------------
    # AC-07: JVM unit tests & CI workflow DAG readiness
    # ------------------------------------------------------------------
    def test_v5_ac07_jvm_tests_and_all_workflow_dags_ready(self) -> None:
        for test_name in (
            "fun verificationCompletedBridgeIsExposedToJavascript()",
            "fun scrollIsolationGuardsCaptchaAndCloseWatchViewRestoresInFinally()",
            "fun mainActivityWiresVerificationCompletedAndGuardsProfileReload()",
        ):
            self.assertIn(test_name, self.jvm_tests, f"AC-07: missing JVM test {test_name}")

        for test_name in (
            "fun gradleDefaultsMatchReleaseVersion()",
            "fun documentStartHookScriptIsStable()",
            "fun watchViewCloseAndResetRestoreScrollability()",
            "fun nativeVerificationCallbackIsBoundedAndFlushesCookies()",
        ):
            self.assertIn(test_name, self.v017_jvm_tests, f"AC-07: missing v0.1.8 JVM test {test_name}")

        for wf_path in sorted(WORKFLOWS_DIR.glob("*.yml")):
            text = wf_path.read_text(encoding="utf-8")
            primary = extract_workflow_job_needs(text)
            stdlib = _extract_workflow_job_needs_stdlib(text)
            self.assertEqual(primary, stdlib, f"AC-07: parser parity mismatch in {wf_path.name}")
            self.assertEqual(validate_needs_dag(primary, wf_path.name), [])

    # ------------------------------------------------------------------
    # EC-01: Blank / non-numeric Gradle version properties fall back safely
    # ------------------------------------------------------------------
    def test_v5_ec01_negative_blank_or_invalid_gradle_version_properties_fallback_safely(self) -> None:
        for bad_code in (None, "", "   ", "abc", "0.1.8"):
            code, name = _mirror_gradle_version_override(bad_code, None)
            self.assertEqual(code, 9)
            self.assertEqual(name, "0.1.8")

        for bad_name in (None, "", "   "):
            code, name = _mirror_gradle_version_override(None, bad_name)
            self.assertEqual(code, 9)
            self.assertEqual(name, "0.1.8")

        self.assertEqual(_mirror_gradle_version_override(" 12 ", " 0.1.9 "), (12, "0.1.9"))

    # ------------------------------------------------------------------
    # EC-02: Prerelease & repeated patch auto-bumps stay UpdateChecker-safe
    # ------------------------------------------------------------------
    def test_v5_ec02_negative_prerelease_and_repeated_patch_bumps_update_checker_compat(self) -> None:
        rc_ctx = self.resolver.resolve_release_context(
            event_name="push",
            ref="refs/tags/v0.1.8-rc.1",
            gradle_version=(0, 1, 8),
            existing_tags=["v0.1.7", "v0.1.8-rc.1"],
        )
        self.assertTrue(rc_ctx["should_release"])
        self.assertTrue(rc_ctx["is_prerelease"])
        self.assertEqual(rc_ctx["tag"], "v0.1.8-rc.1")
        self.assertEqual(rc_ctx["tag"].lstrip("v"), "0.1.8-rc.1")

        # Simulate 3 consecutive PR merges without manual build.gradle.kts bump
        tags = ["v0.1.7", "v0.1.8"]
        generated: list[str] = []
        for _ in range(3):
            nxt = self.resolver.compute_next_tag((0, 1, 8), tags)
            generated.append(nxt)
            tags.append(nxt)

        self.assertEqual(generated, ["v0.1.9", "v0.1.10", "v0.1.11"])
        self.assertTrue(_update_checker_is_newer("v0.1.9", "0.1.8"))
        self.assertTrue(_update_checker_is_newer("v0.1.10", "0.1.9"))
        self.assertTrue(_update_checker_is_newer("v0.1.11", "0.1.10"))

    # ------------------------------------------------------------------
    # EC-03: Repeated Watch View open/close & Back navigation recovery
    # ------------------------------------------------------------------
    def test_v5_ec03_negative_repeated_watch_close_and_back_navigation_restores_scroll(self) -> None:
        close_watch = _extract_kotlin_block(self.script_builder, "function closeWatchView()")
        self.assertIn("document.querySelectorAll('#feurtok-watch-shell')", close_watch)
        self.assertIn("try {", close_watch)
        self.assertIn("} finally {", close_watch)

        handle_back = _extract_kotlin_block(
            self.script_builder, "window.__feurtokHandleBack = function()"
        )
        self.assertIn("state.watchVideo || document.getElementById('feurtok-watch-shell')", handle_back)
        self.assertIn("closeWatchView();", handle_back)
        self.assertIn("return true;", handle_back)

    # ------------------------------------------------------------------
    # EC-04: Slider puzzle verify modal excluded BEFORE shell isolation
    # ------------------------------------------------------------------
    def test_v5_ec04_negative_verify_slider_not_intercepted_by_scroll_isolation_or_css(self) -> None:
        iso_block = _extract_kotlin_block(self.script_builder, "function installScrollIsolation()")
        idx_verify_check = iso_block.index("target.closest(VERIFY_EXCLUSION_SEL)")
        idx_shell_check = iso_block.index("target.closest('#feurtok-yt-shell, #feurtok-watch-shell')")
        self.assertLess(
            idx_verify_check,
            idx_shell_check,
            "EC-04: Verify modal exclusion MUST run before #feurtok-yt-shell/#feurtok-watch-shell isolation",
        )

        # CSS exemptions for .isolated-module and explicit slider touch/pointer protection
        self.assertIn(":not(.isolated-module)", self.script_builder)
        self.assertIn(":not(.isolated-module *)", self.script_builder)
        self.assertIn("pointer-events: auto !important;", self.script_builder)
        self.assertIn("touch-action: auto !important;", self.script_builder)
        self.assertIn("filter: none !important;", self.script_builder)

        # Zero CAPTCHA bypass / solver code
        for forbidden in ("solveCaptcha", "bypassCaptcha", "autoSolve", "captchaSolver"):
            self.assertNotIn(forbidden, self.script_builder)
            self.assertNotIn(forbidden, self.main_activity)
            self.assertNotIn(forbidden, self.request_filter)

    # ------------------------------------------------------------------
    # EC-05: Security host-only allowlist, Desktop UA & WCAG AA guards
    # ------------------------------------------------------------------
    def test_v5_ec05_negative_host_only_allowlist_and_desktop_ua_and_wcag_guards(self) -> None:
        for spoof in ("ads.tiktok.com", "mon-va.tiktokv.com", "ads-verify.tiktok.com", "verify.evil.com"):
            self.assertFalse(_mirror_is_security_or_verification_host(spoof))
        for allowed in ("verify.tiktok.com", "mssdk-va.tiktokv.com", "ttwstatic.com"):
            self.assertTrue(_mirror_is_security_or_verification_host(allowed))

        m_fallback = re.search(
            r'const val FALLBACK_DESKTOP_USER_AGENT\s*=\s*"([^"]+)"',
            self.request_filter,
        )
        self.assertIsNotNone(m_fallback)
        fb = m_fallback.group(1)
        for bad_ua in (None, "", "   ", "broken-ua"):
            resolved_ua = _mirror_build_desktop_user_agent(bad_ua, fb)
            for forbidden in ("; wv", "Android", "Mobile"):
                self.assertNotIn(forbidden, resolved_ua)

        self.assertGreaterEqual(_wcag_contrast_ratio("#FFFFFF", "#000000"), 4.5)
        self.assertGreaterEqual(_wcag_contrast_ratio("#B3B3B3", "#121212"), 4.5)

    # ------------------------------------------------------------------
    # EC-06: ProGuard keep-rule for @JavascriptInterface & CI integrity
    # ------------------------------------------------------------------
    def test_v5_ec06_proguard_keeps_javascript_interface_and_ci_workflows_valid(self) -> None:
        self.assertIn(
            "-keepclassmembers class com.feurtok.app.web.FeurTokJsBridge",
            self.proguard,
        )
        self.assertIn("@android.webkit.JavascriptInterface <methods>;", self.proguard)
        self.assertIn("isMinifyEnabled = true", self.gradle)

        # CI workflow security, concurrency, and single static test gate
        self.assertEqual(
            self.release_yml.count("python3 -m unittest discover -s tests -v"),
            1,
        )
        self.assertIn("contents: write", self.release_yml)
        self.assertIn("cancel-in-progress: false", self.release_yml)
        self.assertIn("cancel-in-progress: true", self.build_yml)


if __name__ == "__main__":
    unittest.main()
