#!/usr/bin/env python3
"""Deterministic release context and SemVer tag resolver for FeurTok."""

from __future__ import annotations

import argparse
import json
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any

SEMVER_TAG_RE = re.compile(
    r"^v(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(?:-[0-9A-Za-z.-]+)?$"
)
STRICT_SEMVER_TAG_RE = re.compile(
    r"^v(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$"
)
GRADLE_VERSION_RE = re.compile(r'versionName\s*=\s*"(\d+)\.(\d+)\.(\d+)"')


def parse_gradle_version(gradle_content: str) -> tuple[int, int, int]:
    """Extract (major, minor, patch) from app/build.gradle.kts versionName."""
    match = GRADLE_VERSION_RE.search(gradle_content)
    if not match:
        raise ValueError("Could not find SemVer versionName in app/build.gradle.kts")
    return (int(match.group(1)), int(match.group(2)), int(match.group(3)))


def parse_semver_tag(tag: str) -> tuple[int, int, int] | None:
    """Parse a vX.Y.Z (or vX.Y.Z-prerelease) tag into (major, minor, patch)."""
    match = SEMVER_TAG_RE.match(tag.strip())
    if not match:
        return None
    return (int(match.group(1)), int(match.group(2)), int(match.group(3)))


def compute_next_tag(
    gradle_version: tuple[int, int, int],
    existing_tags: list[str],
) -> str:
    """Compute the next deterministic vX.Y.Z tag compatible with UpdateChecker.kt."""
    strict_versions: list[tuple[int, int, int]] = []
    for raw_tag in existing_tags:
        match = STRICT_SEMVER_TAG_RE.match(raw_tag.strip())
        if match:
            strict_versions.append(
                (int(match.group(1)), int(match.group(2)), int(match.group(3)))
            )

    if not strict_versions:
        target = gradle_version
    else:
        max_tag = max(strict_versions)
        if gradle_version > max_tag:
            target = gradle_version
        else:
            target = (max_tag[0], max_tag[1], max_tag[2] + 1)

    return f"v{target[0]}.{target[1]}.{target[2]}"


def find_previous_tag(
    existing_tags: list[str],
    current_tag: str | None = None,
) -> str | None:
    """Return the highest SemVer tag older than (or distinct from) current_tag."""
    current_parsed = parse_semver_tag(current_tag) if current_tag else None
    candidates: list[tuple[tuple[int, int, int], int, str]] = []

    for raw_tag in existing_tags:
        tag = raw_tag.strip()
        if current_tag and tag == current_tag:
            continue
        parsed = parse_semver_tag(tag)
        if parsed is None:
            continue
        if current_parsed is not None and parsed > current_parsed:
            continue
        is_stable = 1 if "-" not in tag else 0
        candidates.append((parsed, is_stable, tag))

    if not candidates:
        return None
    candidates.sort(key=lambda item: (item[0], item[1], item[2]))
    return candidates[-1][2]


def extract_merged_pr(
    pulls_payload: list[dict[str, Any]],
    target_branch: str,
) -> dict[str, Any] | None:
    """Return the first merged PR targeting target_branch, or None."""
    for pr in pulls_payload:
        if not isinstance(pr, dict):
            continue
        merged_at = pr.get("merged_at")
        merged_flag = pr.get("merged")
        is_merged = bool(merged_at) or (merged_flag is True)
        base_ref = (pr.get("base") or {}).get("ref")
        if is_merged and base_ref == target_branch:
            return pr
    return None


def _empty_result(reason: str) -> dict[str, Any]:
    return {
        "should_release": False,
        "reason": reason,
        "tag": "",
        "create_tag": False,
        "previous_tag": "",
        "is_prerelease": False,
        "pr_number": "",
        "pr_title": "",
        "pr_author": "",
        "pr_url": "",
    }


def resolve_release_context(
    event_name: str,
    ref: str,
    gradle_version: tuple[int, int, int],
    existing_tags: list[str],
    head_tags: list[str] | None = None,
    pulls_payload: list[dict[str, Any]] | None = None,
    input_tag: str = "",
    input_prerelease: bool = False,
) -> dict[str, Any]:
    """Resolve whether a release should run and determine its tag & metadata."""
    head_tags = head_tags or []
    pulls_payload = pulls_payload or []

    if event_name == "push" and ref.startswith("refs/tags/"):
        tag = ref[len("refs/tags/") :].strip()
        if not SEMVER_TAG_RE.match(tag):
            raise ValueError(f"Tag '{tag}' does not match required SemVer format vX.Y.Z")
        previous_tag = find_previous_tag(existing_tags, current_tag=tag) or ""
        return {
            "should_release": True,
            "reason": f"Tag push {tag}",
            "tag": tag,
            "create_tag": False,
            "previous_tag": previous_tag,
            "is_prerelease": "-" in tag,
            "pr_number": "",
            "pr_title": "",
            "pr_author": "",
            "pr_url": "",
        }

    if event_name == "push" and ref in ("refs/heads/main", "refs/heads/master"):
        branch = ref.rsplit("/", 1)[-1]
        for existing_head_tag in head_tags:
            if SEMVER_TAG_RE.match(existing_head_tag.strip()):
                return _empty_result(
                    f"HEAD commit already tagged with {existing_head_tag.strip()}; skipping duplicate release"
                )

        merged_pr = extract_merged_pr(pulls_payload, branch)
        if merged_pr is None:
            return _empty_result(
                f"Push to {branch} is not associated with a merged pull request"
            )

        tag = compute_next_tag(gradle_version, existing_tags)
        previous_tag = find_previous_tag(existing_tags, current_tag=tag) or ""
        user_obj = merged_pr.get("user") or {}
        return {
            "should_release": True,
            "reason": f"Merged PR #{merged_pr.get('number', '')} into {branch}",
            "tag": tag,
            "create_tag": True,
            "previous_tag": previous_tag,
            "is_prerelease": False,
            "pr_number": str(merged_pr.get("number", "")),
            "pr_title": str(merged_pr.get("title", "")).replace("\r", " ").replace("\n", " ").strip(),
            "pr_author": str(user_obj.get("login", "")),
            "pr_url": str(merged_pr.get("html_url", "")),
        }

    if event_name == "workflow_dispatch":
        cleaned_input = input_tag.strip()
        if cleaned_input:
            if not SEMVER_TAG_RE.match(cleaned_input):
                raise ValueError(
                    f"Manual input tag '{cleaned_input}' does not match SemVer format vX.Y.Z"
                )
            tag = cleaned_input
            create_tag = tag not in {t.strip() for t in existing_tags}
        else:
            tag = compute_next_tag(gradle_version, existing_tags)
            create_tag = True

        previous_tag = find_previous_tag(existing_tags, current_tag=tag) or ""
        return {
            "should_release": True,
            "reason": f"Manual workflow_dispatch release {tag}",
            "tag": tag,
            "create_tag": create_tag,
            "previous_tag": previous_tag,
            "is_prerelease": bool(input_prerelease) or ("-" in tag),
            "pr_number": "",
            "pr_title": "",
            "pr_author": "",
            "pr_url": "",
        }

    return _empty_result(f"Unsupported event '{event_name}' on ref '{ref}'")


def _git_lines(args: list[str]) -> list[str]:
    result = subprocess.run(
        ["git", *args],
        check=True,
        capture_output=True,
        text=True,
    )
    return [line.strip() for line in result.stdout.splitlines() if line.strip()]


def fetch_commit_pulls(
    repo: str,
    sha: str,
    token: str,
    retries: int = 3,
    delay_seconds: float = 2.0,
) -> list[dict[str, Any]]:
    """Query GitHub REST API for PRs associated with a commit SHA."""
    if not repo or not sha or not token:
        return []

    url = f"https://api.github.com/repos/{repo}/commits/{sha}/pulls"
    headers = {
        "Accept": "application/vnd.github+json",
        "Authorization": f"Bearer {token}",
        "X-GitHub-Api-Version": "2022-11-28",
        "User-Agent": "FeurTok-Release-Workflow",
    }

    for attempt in range(retries):
        req = urllib.request.Request(url, headers=headers)
        try:
            with urllib.request.urlopen(req, timeout=15) as resp:
                data = json.loads(resp.read().decode("utf-8"))
                if isinstance(data, list) and data:
                    return data
        except (urllib.error.URLError, TimeoutError, json.JSONDecodeError) as exc:
            print(f"[resolve_release] API attempt {attempt + 1} failed: {exc}", file=sys.stderr)
        if attempt + 1 < retries:
            time.sleep(delay_seconds)
    return []


def write_github_outputs(outputs: dict[str, Any], output_path: str | None) -> None:
    """Write key=value outputs to $GITHUB_OUTPUT or stdout."""
    lines: list[str] = []
    for key, value in outputs.items():
        if isinstance(value, bool):
            formatted = "true" if value else "false"
        else:
            formatted = str(value).replace("\r", " ").replace("\n", " ")
        lines.append(f"{key}={formatted}")

    payload = "\n".join(lines) + "\n"
    if output_path:
        with open(output_path, "a", encoding="utf-8") as fh:
            fh.write(payload)
    else:
        sys.stdout.write(payload)


def main() -> int:
    parser = argparse.ArgumentParser(description="Resolve FeurTok release context.")
    parser.add_argument("--gradle-file", default="app/build.gradle.kts")
    parser.add_argument("--event-name", default=os.environ.get("GITHUB_EVENT_NAME", ""))
    parser.add_argument("--ref", default=os.environ.get("GITHUB_REF", ""))
    parser.add_argument("--sha", default=os.environ.get("GITHUB_SHA", ""))
    parser.add_argument("--repo", default=os.environ.get("GITHUB_REPOSITORY", ""))
    parser.add_argument("--input-tag", default=os.environ.get("INPUT_TAG", ""))
    parser.add_argument(
        "--input-prerelease",
        default=os.environ.get("INPUT_PRERELEASE", "false"),
    )
    args = parser.parse_args()

    gradle_content = Path(args.gradle_file).read_text(encoding="utf-8")
    gradle_version = parse_gradle_version(gradle_content)
    existing_tags = _git_lines(["tag", "--list"])
    head_tags = _git_lines(["tag", "--points-at", "HEAD"])

    pulls_payload: list[dict[str, Any]] = []
    if args.event_name == "push" and args.ref in ("refs/heads/main", "refs/heads/master"):
        token = os.environ.get("GITHUB_TOKEN", "")
        pulls_payload = fetch_commit_pulls(args.repo, args.sha, token)

    result = resolve_release_context(
        event_name=args.event_name,
        ref=args.ref,
        gradle_version=gradle_version,
        existing_tags=existing_tags,
        head_tags=head_tags,
        pulls_payload=pulls_payload,
        input_tag=args.input_tag,
        input_prerelease=str(args.input_prerelease).strip().lower() == "true",
    )

    write_github_outputs(result, os.environ.get("GITHUB_OUTPUT"))
    print(f"[resolve_release] {result['reason']} (should_release={result['should_release']}, tag={result['tag']})", file=sys.stderr)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
