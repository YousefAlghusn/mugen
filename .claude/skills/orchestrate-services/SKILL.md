---
name: orchestrate-services
description: Use when starting, steering or merging the parallel builds of Mugen services — starting a builder for a service, a builder reports done or blocked, or a finished feat/<service> branch is ready to merge.
argument-hint: "[start <service> | merge <service>]"
---

# Orchestrate the service builds

Design: `docs/superpowers/specs/2026-12-11-multi-agent-flow-design.md`. You never write
service code. You prepare, start, unblock and merge.

## Before starting a builder for a service
1. `main` has every contract the service consumes or produces (`Topics`, the event
   records) and the service's empty module is scaffolded there. Missing → add it on its
   own branch, full `./mvnw verify`, merge to `main` first.
2. The service's phase in `docs/dev/tasks.md` matches what `shared/` provides today (no item
   asking to build what `mugen-outbox`, `mugen-storage` or `mugen-web` already do). Fix it
   on `main`.
3. At most 3 builders run at once (Docker memory). Count the running ones first.

## Starting one
A new session in its own worktree, branch `feat/<service>` from `main`, with the brief:
"Run the build-service skill for <service>." Name the session after the service.

## When a builder reports
- **Blocked on `shared/`** → make the contract change yourself as in step 1, merge it, then
  tell the builder to merge `main` into its branch and continue.
- **Blocked on a design choice** → decide from `CLAUDE.md` and `context.md`; if they do not
  answer it, ask the user. Record the answer in `context.md`.
- **Done** → merge below.

## Merging a finished service
1. Whole-branch review over `main...feat/<service>`, these in parallel, each fresh:
   - `pr-review-toolkit:code-reviewer` — bugs and CLAUDE.md rules across tasks;
   - `pr-review-toolkit:type-design-analyzer` — the service's entities, records and events;
   - `pr-review-toolkit:comment-analyzer` — comments that no longer match the code;
   - `test-auditor` — the service's whole suite, which no per-task review saw at once;
   - `/security-review` — the branch's endpoints, tokens and input handling.
   Important findings go back to the builder.
2. `archify-pr` on the branch: a diagram of what the service adds, for the user to read
   before the merge. Output stays in `.archify/`, never committed.
3. `git checkout main && git merge --no-ff feat/<service>`; full `./mvnw verify` on `main`.
4. Push `main`. Tick the phase in `tasks.md`, add a `context.md` status entry, commit, push.

## Pilot rule
Until the pilot service has been merged **and** independently audited (`test-auditor` plus
`/code-review` at high effort) with no important finding escaping the per-task gates, run
one builder only. Record the audit result in `context.md`; it decides whether the flow
goes non-stop.
