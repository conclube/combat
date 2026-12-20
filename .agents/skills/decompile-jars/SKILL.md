---
name: decompile-jars
description: >-
  Decompile JAR files in jars/ into decompiled/<file>/ using the decompileJars
  Gradle task (Vineflower), skipping any JAR whose output directory already
  exists. Manual-only; invoke explicitly via /decompile-jars.
disable-model-invocation: true
---

# Decompile JARs (`jars/` -> `decompiled/`)

Decompile every `.jar` file in `jars/` into `decompiled/<file>/` using the
`decompileJars` Gradle task (powered by Vineflower). Any JAR whose matching
`decompiled/<file>/` directory already exists is skipped untouched. Only run
this skill when the user explicitly invokes it (e.g. `/decompile-jars`).

## Steps

1. **Run the Gradle task** from the workspace root:

   ```powershell
   .\gradlew.bat decompileJars
   ```

   *(On macOS/Linux, run `./gradlew decompileJars`. To override Vineflower's default `8g` heap or worker thread count for very large JARs, pass `-PdecompileMaxHeap=16g` and/or `-PdecompileThreads=8`, or set `decompileMaxHeap` / `decompileThreads` in `gradle.properties`.)*

2. **Retry outside the sandbox if Gradle is blocked**:
   - Run the Gradle command normally in the sandbox first.
   - If Gradle fails due to sandbox filesystem or network restrictions (for example, `Access is denied` on `.gradle/wrapper/...` lock files, `UnknownHostException`, `Could not resolve`, or `Could not GET`), re-run the exact same command with `BypassSandbox: true` (keeping the same `toolSummary`).

3. **Report results**:
   - Present a concise summary table listing each `.jar` file in `jars/`, its target folder `decompiled/<file>/`, status (`DECOMPILED`, `SKIPPED`, or `FAILED`), and details (such as `already exists` or failure output).
   - If `jars/` contains no `.jar` files, report that clearly.
   - Never delete, overwrite, or re-decompile an existing `decompiled/<file>/` directory unless the user explicitly asks to.

## Verification

- Confirm every `.jar` file in `jars/` appears in the summary table.
- For any newly `DECOMPILED` JAR, confirm `decompiled/<file>/` exists and contains decompiled output.
- Call out any `FAILED` JARs clearly at the end of the report along with the Gradle/Vineflower error details.
