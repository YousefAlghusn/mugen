---
name: verify
description: Use when about to say Mugen's build or tests pass — after a batch of changes, before a commit, or when asked whether something works.
argument-hint: "[module path, e.g. services/mugen-user] [--unit]"
---

# Verify

The project's form of superpowers:verification-before-completion: no "it passes"
without this run's output in front of you.

1. **Docker** is needed for the integration tier. Check `docker info --format '{{.ServerVersion}}'`.
   If it is down, start Docker Desktop (Windows: `Start-Process "C:\Program Files\Docker\Docker\Docker Desktop.exe"`)
   and wait for `docker info` to answer — or pass `--unit` to skip the integration tier and say so.
2. **Command** (Git Bash; JAVA_HOME comes from `.claude/settings.local.json`, set it explicitly if `java -version` is not 21):
   - everything: `./mvnw -o verify`
   - one module: `./mvnw -o -pl <module> -am verify`
   - unit + slice only: `./mvnw -o install -DskipITs` (install, so dependent modules see fresh shared jars)
   Drop `-o` if a dependency is missing from the local repository.
   Redirect the output to a file in the scratchpad; it is thousands of lines.
3. **Summarise** with
   `grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|SUCCESS \[|FAILURE \[|BUILD|<<< (FAIL|ERR)' <log>`.
   ERROR lines printed by `GlobalExceptionHandler` tests are expected output, not failures.
4. **Report** per module: tests run per tier, failures, the build result. On a failure,
   read `<module>/target/{surefire,failsafe}-reports/` and use
   superpowers:systematic-debugging before changing anything — never weaken an
   assertion to go green.

A tier that did not run is reported as not run, never as passing.
