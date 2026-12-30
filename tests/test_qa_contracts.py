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


if __name__ == "__main__":
    unittest.main()
