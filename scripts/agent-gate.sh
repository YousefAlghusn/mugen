#!/usr/bin/env bash
# The hard gate a builder's task must pass before review. Exit 0 = pass.
# Usage: bash scripts/agent-gate.sh <service>        e.g. mugen-payment
# Checks the branch against main: scope, no disabled tests, the module's three tiers green.
set -uo pipefail

service="${1:?usage: agent-gate.sh <service>}"
root="$(git rev-parse --show-toplevel)"
cd "$root"
base="$(git merge-base HEAD main)"
fail=0

say() { printf '%s\n' "$*"; }

# Tracked changes against main, committed or not, so running the gate before committing
# hides nothing. A new file counts once added; the builder commits before the gate.
# 1. Scope: a builder owns its service directory and its central config file, nothing else.
outside="$(git diff --name-only "$base" -- . \
  | grep -v -E "^services/${service}/|^config-repo/${service}\.yml$" || true)"
if [ -n "$outside" ]; then
  say "FAIL scope: files outside services/${service}/ changed:"
  say "$outside"
  fail=1
else
  say "pass scope"
fi

# 2. No test silenced: a disabled test passes the build while proving nothing.
# A Dockerfile packages a build the gate already tested, so its -DskipTests is allowed.
silenced="$(git diff "$base" -- "services/${service}" ':(exclude,glob)**/Dockerfile*' \
  | grep -E '^\+' | grep -E '@([A-Za-z_]+\.)*(Disabled[A-Za-z]*|Ignore)\b|skipTests|maven\.test\.skip|skipITs' || true)"
if [ -n "$silenced" ]; then
  say "FAIL silenced tests:"
  say "$silenced"
  fail=1
else
  say "pass no disabled tests"
fi

# 3. Unit, slice and integration tiers of this module, with what it depends on.
log="$(mktemp)"
if ./mvnw -q -pl "services/${service}" -am verify >"$log" 2>&1; then
  say "pass verify (unit, slice, integration)"
else
  say "FAIL verify — last lines:"
  grep -E '^\[ERROR\]' "$log" | head -20
  fail=1
fi
rm -f "$log"

[ "$fail" -eq 0 ] && say "GATE PASS" || say "GATE FAIL"
exit "$fail"
