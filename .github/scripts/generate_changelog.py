#!/usr/bin/env python3
"""Deterministic Markdown changelog generator for FeurTok GitHub Releases."""

from __future__ import annotations

import argparse
import re
import subprocess
from pathlib import Path
from typing import Any

CATEGORY_ORDER = [
    ("Features", "🚀 Features"),
    ("Bug Fixes", "🐛 Bug Fixes"),
    ("CI/CD & Maintenance", "🔧 CI/CD & Maintenance"),
    ("Documentation", "📚 Documentation"),
    ("Other Changes", "✨ Other Changes"),
]

CONVENTIONAL_RE = re.compile(r"^([a-zA-Z]+)(?:\([^)]+\))?!?:\s*(.+)$")


def categorize_commits(commits: list[dict[str, str]]) -> dict[str, list[dict[str, str]]]:
    """Group commits into structured changelog categories."""
    grouped: dict[str, list[dict[str, str]]] = {name: [] for name, _ in CATEGORY_ORDER}

    for commit in commits:
        subject = (commit.get("subject") or "").strip()
        if not subject:
            continue
        match = CONVENTIONAL_RE.match(subject)
        if match:
            prefix = match.group(1).lower()
            if prefix == "feat":
                grouped["Features"].append(commit)
            elif prefix == "fix":
                grouped["Bug Fixes"].append(commit)
            elif prefix in ("ci", "chore", "build", "refactor", "perf", "test", "style"):
                grouped["CI/CD & Maintenance"].append(commit)
            elif prefix == "docs":
                grouped["Documentation"].append(commit)
            else:
                grouped["Other Changes"].append(commit)
        else:
            grouped["Other Changes"].append(commit)

    return grouped


def render_changelog(
    tag: str,
    previous_tag: str | None,
    commits: list[dict[str, str]],
    repo: str,
    apk_filename: str,
    sha256_value: str,
    signing_status: str,
    pr_info: dict[str, Any] | None = None,
) -> str:
    """Render structured Markdown release notes optimized for GitHub & UpdateChecker.kt."""
    lines: list[str] = [f"# FeurTok {tag}", ""]

    if pr_info and pr_info.get("number") and pr_info.get("title"):
        pr_num = str(pr_info["number"]).strip()
        pr_title = str(pr_info["title"]).strip()
        pr_author = str(pr_info.get("author") or "").strip()
        pr_url = str(pr_info.get("url") or "").strip()
        pr_ref = f"[#{pr_num}]({pr_url})" if pr_url else f"#{pr_num}"
        author_suffix = f" by @{pr_author}" if pr_author else ""
        lines.append(f"**Merged Pull Request:** {pr_ref} — {pr_title}{author_suffix}")
        lines.append("")

    grouped = categorize_commits(commits)
    has_any_commit = any(grouped[name] for name, _ in CATEGORY_ORDER)

    if has_any_commit:
        for name, heading in CATEGORY_ORDER:
            entries = grouped[name]
            if not entries:
                continue
            lines.append(f"## {heading}")
            for entry in entries:
                short_sha = (entry.get("sha") or "")[:7]
                subject = (entry.get("subject") or "").strip()
                author = (entry.get("author") or "").strip()
                meta_parts = []
                if short_sha:
                    meta_parts.append(f"`{short_sha}`")
                if author:
                    meta_parts.append(f"by {author}")
                meta = f" ({' '.join(meta_parts)})" if meta_parts else ""
                lines.append(f"- {subject}{meta}")
            lines.append("")
    else:
        lines.append("## ✨ Changes")
        lines.append("- Maintenance and build release.")
        lines.append("")

    lines.append("## 📦 Artifacts & Verification")
    lines.append(f"- **APK:** `{apk_filename}`")
    lines.append(f"- **Checksum File:** `{apk_filename}.sha256`")
    lines.append(f"- **SHA-256:** `{sha256_value.strip()}`")
    lines.append(f"- **Signing Status:** {signing_status.strip()}")
    lines.append("")

    prev = (previous_tag or "").strip()
    if prev and repo.strip():
        lines.append(
            f"**Full Changelog**: https://github.com/{repo.strip()}/compare/{prev}...{tag}"
        )
        lines.append("")

    return "\n".join(lines).rstrip() + "\n"


def collect_git_commits(previous_tag: str | None) -> list[dict[str, str]]:
    """Collect commit history since previous_tag, or all commits on first release."""
    rev_range = f"{previous_tag}..HEAD" if previous_tag else "HEAD"
    result = subprocess.run(
        ["git", "log", rev_range, "--pretty=format:%H%x1f%s%x1f%an"],
        check=True,
        capture_output=True,
        text=True,
    )
    commits: list[dict[str, str]] = []
    for line in result.stdout.splitlines():
        parts = line.split("\x1f")
        if len(parts) == 3:
            commits.append({"sha": parts[0], "subject": parts[1], "author": parts[2]})
    return commits


def read_sha256_digest(sha256_file: str) -> str:
    """Extract the hex digest from a sha256sum output file."""
    content = Path(sha256_file).read_text(encoding="utf-8").strip()
    if not content:
        return "unavailable"
    return content.split()[0]


def main() -> int:
    parser = argparse.ArgumentParser(description="Generate FeurTok release changelog.")
    parser.add_argument("--tag", required=True)
    parser.add_argument("--previous-tag", default="")
    parser.add_argument("--repo", default="")
    parser.add_argument("--apk-file", required=True)
    parser.add_argument("--sha256-file", required=True)
    parser.add_argument("--signing-status", required=True)
    parser.add_argument("--pr-number", default="")
    parser.add_argument("--pr-title", default="")
    parser.add_argument("--pr-author", default="")
    parser.add_argument("--pr-url", default="")
    parser.add_argument("--output", required=True)
    args = parser.parse_args()

    previous_tag = args.previous_tag.strip() or None
    commits = collect_git_commits(previous_tag)
    sha256_value = read_sha256_digest(args.sha256_file)

    pr_info = None
    if args.pr_number.strip() and args.pr_title.strip():
        pr_info = {
            "number": args.pr_number.strip(),
            "title": args.pr_title.strip(),
            "author": args.pr_author.strip(),
            "url": args.pr_url.strip(),
        }

    markdown = render_changelog(
        tag=args.tag.strip(),
        previous_tag=previous_tag,
        commits=commits,
        repo=args.repo.strip(),
        apk_filename=Path(args.apk_file).name,
        sha256_value=sha256_value,
        signing_status=args.signing_status.strip(),
        pr_info=pr_info,
    )
    Path(args.output).write_text(markdown, encoding="utf-8")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
