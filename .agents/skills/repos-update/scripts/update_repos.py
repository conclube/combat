#!/usr/bin/env python3
"""Fetch and fast-forward remote updates for all git repositories under repos/."""

from __future__ import annotations

import argparse
from collections import deque
from dataclasses import dataclass
import os
from pathlib import Path
import re
import subprocess
import sys

NETWORK_ERROR_RE = re.compile(
    r"Could not resolve host|unable to access|Failed to connect|"
    r"Connection timed out|Could not read from remote|"
    r"Temporary failure in name resolution|Name or service not known",
    re.IGNORECASE,
)

DIVERGED_RE = re.compile(
    r"Not possible to fast-forward|divergent branches|"
    r"Need to specify how to reconcile",
    re.IGNORECASE,
)


@dataclass
class RepoResult:
    repo: str
    branch: str
    status: str
    detail: str


def run_git(repo: Path, *args: str) -> subprocess.CompletedProcess[str]:
    env = os.environ.copy()
    env["GIT_TERMINAL_PROMPT"] = "0"
    return subprocess.run(
        ["git", "-C", str(repo), *args],
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        env=env,
        check=False,
    )


def discover_repos(repos_root: Path) -> list[Path]:
    found: list[Path] = []
    queue: deque[Path] = deque([repos_root])

    while queue:
        current = queue.popleft()
        if current != repos_root and (current / ".git").exists():
            found.append(current)
            continue

        try:
            entries = sorted(current.iterdir(), key=lambda p: p.name.lower())
        except OSError:
            continue

        for entry in entries:
            if entry.name == ".git" or entry.is_symlink():
                continue
            if entry.is_dir():
                queue.append(entry)

    return sorted(found, key=lambda p: p.relative_to(repos_root).as_posix().lower())


def update_repo(repo: Path, repos_root: Path) -> tuple[RepoResult, bool, bool]:
    display_repo = f"repos/{repo.relative_to(repos_root).as_posix()}"

    branch_proc = run_git(repo, "symbolic-ref", "--short", "HEAD")
    branch = branch_proc.stdout.strip()
    if branch_proc.returncode != 0 or not branch:
        return RepoResult(display_repo, "(detached)", "SKIPPED", "Detached HEAD"), False, False

    status_proc = run_git(repo, "status", "--porcelain")
    if status_proc.returncode != 0:
        return (
            RepoResult(display_repo, branch, "ERROR", "Failed to inspect working tree status"),
            False,
            True,
        )
    if status_proc.stdout.strip():
        return (
            RepoResult(display_repo, branch, "SKIPPED", "Dirty working tree (uncommitted changes)"),
            False,
            False,
        )

    upstream_proc = run_git(
        repo, "rev-parse", "--abbrev-ref", "--symbolic-full-name", "@{u}"
    )
    if upstream_proc.returncode != 0 or not upstream_proc.stdout.strip():
        return (
            RepoResult(display_repo, branch, "SKIPPED", "No upstream tracking branch configured"),
            False,
            False,
        )

    before = run_git(repo, "rev-parse", "--short", "HEAD").stdout.strip()
    pull_proc = run_git(repo, "pull", "--ff-only", "--prune")
    combined_output = " ".join(
        part.strip() for part in (pull_proc.stdout, pull_proc.stderr) if part.strip()
    )
    combined_output = re.sub(r"\s+", " ", combined_output)

    if pull_proc.returncode != 0:
        if NETWORK_ERROR_RE.search(combined_output):
            return (
                RepoResult(display_repo, branch, "NETWORK_ERROR", combined_output),
                True,
                True,
            )
        if DIVERGED_RE.search(combined_output):
            return (
                RepoResult(
                    display_repo,
                    branch,
                    "SKIPPED",
                    "Branch diverged from upstream (non-fast-forward)",
                ),
                False,
                False,
            )
        return (
            RepoResult(display_repo, branch, "ERROR", combined_output or "git pull failed"),
            False,
            True,
        )

    after = run_git(repo, "rev-parse", "--short", "HEAD").stdout.strip()
    if before == after:
        return RepoResult(display_repo, branch, "UP_TO_DATE", f"Already at {after}"), False, False

    count_proc = run_git(repo, "rev-list", "--count", f"{before}..{after}")
    count = count_proc.stdout.strip() if count_proc.returncode == 0 else ""
    subject_proc = run_git(repo, "log", "-1", "--pretty=%s")
    subject = subject_proc.stdout.strip() if subject_proc.returncode == 0 else ""

    count_label = f"+{count} commit(s)" if count else "updated"
    detail = f"{before} -> {after} ({count_label})"
    if subject:
        detail = f"{detail}: {subject}"
    return RepoResult(display_repo, branch, "UPDATED", detail), False, False


def escape_cell(value: str) -> str:
    return value.replace("|", "\\|").replace("\r", " ").replace("\n", " ")


def format_markdown_table(results: list[RepoResult]) -> str:
    lines = [
        "| Repo | Branch | Status | Detail |",
        "| :--- | :--- | :--- | :--- |",
    ]
    for r in results:
        lines.append(
            f"| {escape_cell(r.repo)} | {escape_cell(r.branch)} | "
            f"{escape_cell(r.status)} | {escape_cell(r.detail)} |"
        )
    return "\n".join(lines)


def main() -> int:
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")

    default_root = Path(__file__).resolve().parents[4] / "repos"
    parser = argparse.ArgumentParser(
        description="Fetch and fast-forward all local git repositories under repos/."
    )
    parser.add_argument(
        "--repos-root",
        type=Path,
        default=default_root,
        help="Path to the repos directory (default: <workspace>/repos).",
    )
    args = parser.parse_args()

    repos_root = args.repos_root.resolve()
    if not repos_root.is_dir():
        print(f"Directory not found: {repos_root}", file=sys.stderr)
        return 1

    repos = discover_repos(repos_root)
    if not repos:
        print(f"No git repositories found under {repos_root}.")
        return 0

    results: list[RepoResult] = []
    network_failed = False
    had_errors = False

    for repo in repos:
        result, is_net_err, is_err = update_repo(repo, repos_root)
        results.append(result)
        network_failed = network_failed or is_net_err
        had_errors = had_errors or is_err

    print(format_markdown_table(results))

    if network_failed:
        return 2
    if had_errors:
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
