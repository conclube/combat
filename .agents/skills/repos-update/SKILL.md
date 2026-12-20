---
name: repos-update
description: >-
  Fetch and fast-forward remote updates for every local git repository under
  repos/. Manual-only; invoke explicitly via /repos-update.
disable-model-invocation: true
---

# Update Local Repositories (`repos/`)

Fetch remote updates and fast-forward every clean local git repository under
`repos/`. Only run this skill when the user explicitly invokes it (e.g.
`/repos-update`).

## Steps

1. **Run the update script** from the workspace root using [scripts/update_repos.py](./scripts/update_repos.py):

   ```powershell
   python .agents/skills/repos-update/scripts/update_repos.py
   ```

2. **Retry with network access if blocked**:
   - Try running the command normally first.
   - If it exits with code `2` (network/DNS error such as `Could not resolve host` or `unable to access`), re-run the exact same command with `BypassSandbox: true` (keeping the same `toolSummary`).

3. **Report results**:
   - Present the repository summary table showing each repo under `repos/`, its branch, status (`UPDATED`, `UP_TO_DATE`, `SKIPPED`, or `ERROR`), and details (short commit range, commit count, and latest subject for updated repos, or the reason skipped/failed).
   - Never force-reset, stash, discard local changes, or merge/rebase diverged branches automatically; leave those decisions to the user.

## Verification

- Confirm every git repository under `repos/` appears in the summary table.
- Call out any `SKIPPED` (dirty working tree, detached HEAD, missing upstream, or diverged history) or `ERROR` entries clearly at the end of the report.
