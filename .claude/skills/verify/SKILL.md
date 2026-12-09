---
name: verify
description: Build and run Mugen's test tiers with the wrapper and report a per-module summary. Use after a batch of changes, before committing, or when asked whether the build or tests pass.
argument-hint: "[module path, e.g. services/mugen-user] [--unit]"
---

# Verify

Run the build the way CI would, then report what actually ran.

1. **Docker** is needed for the integration tier. Check `docker info --format '{{.ServerVersion}}'`.
   If it is down, start Docker Desktop (Windows: `Start-Process "C:\Program Files\Docker\Docker\Docker Desktop.exe"`)
   and wait for `docker info` to answer — or pass `--unit` to skip the integration tier and say so.
2. **Command** (Git Bash; JAVA_HOME comes from `.claude/settings.local.json`, set it explicitly if `java -version` is not 21):
   - everything: `./mvnw -o verify`
   - one module: `./mvnw -o -pl <module> -am verify`
   - unit + slice only: replace `verify` with `install -DskipITs` (install, so dependent modules see fresh shared jars)
   Drop `-o` if a dependency is missing from the local repository.
   Redirect the output to a file in the scratchpad; it is thousands of lines.
3. **Summarise** with
   `grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|SUCCESS \[|FAILURE \[|BUILD|<<< (FAIL|ERR)' <log>`.
   ERROR lines printed by `GlobalExceptionHandler` tests are expected output, not failures.
4. **Report** per module: tests run per tier, failures, and the build result. On a failure,
   read the surefire/failsafe report under `<module>/target/{surefire,failsafe}-reports/`
   and find the cause before changing anything — never weaken an assertion to go green.

Never claim "tests pass" for a tier that did not run.
