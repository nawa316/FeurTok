"""Static contract tests for FeurTok GitHub Actions release pipeline."""

from __future__ import annotations

import importlib.util
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
WORKFLOWS_DIR = ROOT / ".github" / "workflows"
RELEASE_WORKFLOW = WORKFLOWS_DIR / "release.yml"
BUILD_WORKFLOW = WORKFLOWS_DIR / "build.yml"
RELEASE_NOTES_CONFIG = ROOT / ".github" / "release.yml"
README_FILE = ROOT / "README.md"
GRADLE_FILE = ROOT / "app" / "build.gradle.kts"
RESOLVE_SCRIPT = ROOT / ".github" / "scripts" / "resolve_release.py"
CHANGELOG_SCRIPT = ROOT / ".github" / "scripts" / "generate_changelog.py"


def _parse_workflow_jobs_and_needs(yml_text: str) -> dict[str, dict[str, object]]:
    """Extract job IDs, their `needs` list, and raw job text (PyYAML or stdlib fallback)."""
    lines = yml_text.splitlines()
    raw_blocks: dict[str, str] = {}
    in_jobs = False
    job_indent: int | None = None
    current_job: str | None = None
    current_lines: list[str] = []

    def _flush() -> None:
        if current_job is not None:
            raw_blocks[current_job] = "\n".join(current_lines)

    for line in lines:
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

    try:
        import yaml  # type: ignore

        parsed = yaml.safe_load(yml_text) or {}
        jobs_dict = parsed.get("jobs") or {}
        result: dict[str, dict[str, object]] = {}
        for job_id, job_def in jobs_dict.items():
            raw_needs = (job_def or {}).get("needs")
            if raw_needs is None:
                needs_list: list[str] = []
            elif isinstance(raw_needs, str):
                needs_list = [raw_needs]
            elif isinstance(raw_needs, list):
                needs_list = [str(item) for item in raw_needs]
            else:
                raise AssertionError(f"Unsupported needs type for job {job_id}: {raw_needs!r}")
            result[str(job_id)] = {
                "needs": needs_list,
                "raw": raw_blocks.get(str(job_id), ""),
                "parsed": job_def or {},
            }
        return result
    except ImportError:
        result = {}
        for job_id, block in raw_blocks.items():
            needs_list = []
            block_lines = block.splitlines()
            idx = 0
            while idx < len(block_lines):
                bl = block_lines[idx]
                m_inline = re.match(r"^(\s+)needs:\s*(.+?)\s*(#.*)?$", bl)
                m_block = re.match(r"^(\s+)needs:\s*(#.*)?$", bl)
                if m_inline:
                    val = m_inline.group(2).strip()
                    if val.startswith("[") and val.endswith("]"):
                        inner = val[1:-1].strip()
                        if inner:
                            needs_list.extend(
                                item.strip().strip("'\"") for item in inner.split(",") if item.strip()
                            )
                    else:
                        needs_list.append(val.strip("'\""))
                elif m_block:
                    base_indent = len(m_block.group(1))
                    idx += 1
                    while idx < len(block_lines):
                        sub = block_lines[idx]
                        if not sub.strip() or sub.strip().startswith("#"):
                            idx += 1
                            continue
                        sub_indent = len(sub) - len(sub.lstrip(" "))
                        if sub_indent <= base_indent:
                            idx -= 1
                            break
                        m_item = re.match(r"^\s*-\s*([^\s#]+)", sub)
                        if m_item:
                            needs_list.append(m_item.group(1).strip("'\""))
                        idx += 1
                idx += 1
            result[job_id] = {"needs": needs_list, "raw": block, "parsed": None}
        return result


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

    def test_workflow_needs_graph_valid_dag_for_all_workflows(self) -> None:
        workflow_files = sorted(
            list(WORKFLOWS_DIR.glob("*.yml")) + list(WORKFLOWS_DIR.glob("*.yaml"))
        )
        self.assertTrue(workflow_files, "Expected at least one GitHub Actions workflow file")

        for wf_path in workflow_files:
            text = wf_path.read_text(encoding="utf-8")
            self.assertNotIn("\t", text, f"{wf_path.name} must not contain tab indentation")
            jobs = _parse_workflow_jobs_and_needs(text)
            self.assertGreaterEqual(
                len(jobs), 1, f"{wf_path.name} must define at least one job"
            )

            for job_id, info in jobs.items():
                deps = list(info["needs"])  # type: ignore[arg-type]
                for dep in deps:
                    self.assertIn(
                        dep,
                        jobs,
                        f"{wf_path.name}: job '{job_id}' depends on undefined job '{dep}'",
                    )
                    self.assertNotEqual(
                        dep,
                        job_id,
                        f"{wf_path.name}: job '{job_id}' cannot depend on itself",
                    )

                raw_block = str(info["raw"])
                for ref_job in set(re.findall(r"\bneeds\.([A-Za-z_][A-Za-z0-9_-]*)\.", raw_block)):
                    self.assertIn(
                        ref_job,
                        deps,
                        f"{wf_path.name}: job '{job_id}' references needs.{ref_job}.* without declaring '{ref_job}' in needs",
                    )

            state: dict[str, int] = {}

            def _dfs(node: str) -> None:
                state[node] = 1
                for dep in jobs[node]["needs"]:  # type: ignore[union-attr]
                    dep_state = state.get(dep, 0)
                    self.assertNotEqual(
                        dep_state,
                        1,
                        f"{wf_path.name}: circular needs dependency involving '{node}' -> '{dep}'",
                    )
                    if dep_state == 0:
                        _dfs(dep)
                state[node] = 2

            for job_id in jobs:
                if state.get(job_id, 0) == 0:
                    _dfs(job_id)

    def test_release_workflow_2_job_structure_permissions_and_no_duplicate_static_tests(self) -> None:
        jobs = _parse_workflow_jobs_and_needs(self.release_yml)
        self.assertEqual(set(jobs.keys()), {"prepare", "release"})
        self.assertNotIn("verify-and-build", self.release_yml)
        self.assertNotIn("publish-release", self.release_yml)
        self.assertEqual(jobs["prepare"]["needs"], [])
        self.assertEqual(jobs["release"]["needs"], ["prepare"])

        prepare_raw = str(jobs["prepare"]["raw"])
        release_raw = str(jobs["release"]["raw"])

        self.assertEqual(
            self.release_yml.count("python3 -m unittest discover -s tests -v"),
            1,
            "Static contract tests must run once in prepare, not duplicated in release",
        )
        self.assertIn("python3 -m unittest discover -s tests -v", prepare_raw)
        self.assertNotIn("python3 -m unittest discover -s tests -v", release_raw)

        self.assertIn("needs.prepare.outputs.should_release == 'true'", release_raw)
        self.assertIn("contents: write", release_raw)
        self.assertIn("softprops/action-gh-release@v2", release_raw)
        self.assertIn("sha256sum -c", release_raw)

        parsed_release = jobs["release"]["parsed"]
        if isinstance(parsed_release, dict):
            self.assertEqual(
                (parsed_release.get("permissions") or {}).get("contents"),
                "write",
            )

    def test_build_workflow_has_cancel_in_progress_concurrency(self) -> None:
        self.assertIn("concurrency:", self.build_yml)
        self.assertIn("group: build-${{ github.workflow }}-${{ github.ref }}", self.build_yml)
        self.assertIn("cancel-in-progress: true", self.build_yml)
        try:
            import yaml  # type: ignore

            parsed = yaml.safe_load(self.build_yml)
            conc = parsed.get("concurrency") or {}
            self.assertEqual(
                conc.get("group"),
                "build-${{ github.workflow }}-${{ github.ref }}",
            )
            self.assertIs(conc.get("cancel-in-progress"), True)
        except ImportError:
            pass


if __name__ == "__main__":
    unittest.main()
