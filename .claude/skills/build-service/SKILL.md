---
name: build-service
description: Use when this session is a builder for one Mugen service on its own feat/<service> branch and worktree, started by the orchestrator to work through that service's phase of docs/dev/tasks.md.
argument-hint: "<service, e.g. mugen-payment>"
---

# Build $ARGUMENTS, one reviewed task at a time

Design: `docs/superpowers/specs/2026-12-11-multi-agent-flow-design.md`. You are the
builder. Other agents review every task before you start the next, so keep each task
small enough to review in one sitting.

## You own
`services/$ARGUMENTS/**` and `config-repo/$ARGUMENTS.yml`. Nothing else — not `shared/`,
not the root pom, not `tasks.md`, not another service. `scripts/agent-gate.sh` fails the
task if you touch anything outside.

## Before the first task
1. Read `CLAUDE.md`, the service's phase in `docs/dev/tasks.md`, and the `/new-service`
   skill. `services/mugen-user` is the reference shape.
2. `git log --oneline main..HEAD` — commits `task($ARGUMENTS): …` are tasks already done.

## Each task
1. Take the next item of the phase not yet in the commit log. A setup item and the
   config it needs are one task; never two items in one commit.
2. Build it with superpowers:test-driven-development under `.claude/rules/testing.md`.
   Unsure of a library API (Spring Boot 4.1, Spring Cloud 2025.1, a client SDK)? Ask the
   context7 MCP for the current docs before writing it; never guess from an older version.
   A table, column or index goes through `/add-migration`; a test or gate failure you do
   not understand at first sight goes through superpowers:systematic-debugging.
3. Commit: `task($ARGUMENTS): <the item, as written in tasks.md>`.
4. Run `bash scripts/agent-gate.sh $ARGUMENTS`. On `GATE FAIL`, fix and rerun before review.
5. Dispatch reviewers in parallel, each fresh, each given the service, the commit hash
   and the task text:
   - `service-reviewer` — always;
   - `test-auditor` — when the commit adds or changes a test;
   - `pr-review-toolkit:silent-failure-hunter` — when it adds a catch, fallback or retry;
   - `pr-review-toolkit:type-design-analyzer` — when it adds an entity, document or record.
6. Act on findings with superpowers:receiving-code-review: fix every important one in a
   follow-up commit `fix($ARGUMENTS): <what>`, then back to step 4. Minor findings go
   in the same commit. Leave one only when it needs a later item of the phase, and name
   that item in the report.
7. Next task only when the gate passes and every reviewer's verdict is PASS.
8. Push, then send the orchestrator's session a short report with SendMessage: task, commits,
   tests, what review found and you fixed, next item. Go straight on to that item; end the
   turn only when blocked (below) or when the phase is done.

## When context runs long
Before a task, if this session's context is heavy, run `claude-mem:handoff`: it writes
`HANDOFF.md` in the worktree (never committed) so a fresh session continues from the
commit log and that file without redoing work. Then report that a handoff is ready.

## Stop and report — never guess past these
- The task needs a change in `shared/` (a contract, an error code, a shared module).
- The task leaves a real design choice open that `CLAUDE.md` and the reference do not answer.
- One task fails the gate or review three rounds in a row.
- Docker is down (integration tier cannot run) — report it, do not skip the tier.

Report: the task, what blocks it, what you tried, what you need. Then end the turn.

## When the phase is done
Every item has its commit, the last gate passed. One last task: `/simplify` over
`main...HEAD`, committed as `refactor($ARGUMENTS): simplify`, through the gate and
`service-reviewer` like any task — behaviour unchanged, so no test changes. Push `feat/$ARGUMENTS` and report
to the orchestrator: commits, tests added, anything a reviewer flagged as minor and left.
You do not merge.
